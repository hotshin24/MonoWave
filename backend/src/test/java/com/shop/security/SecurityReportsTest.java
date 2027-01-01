package com.shop.security;

import com.shop.TestcontainersConfiguration;
import com.shop.admin.query.AdminAuditService;
import com.shop.ai.agent.SecurityRules;
import com.shop.security.SecurityReports.Area;
import com.shop.security.SecurityReports.Line;
import com.shop.security.SecurityReports.Report;
import com.shop.security.SecurityReports.Unchecked;
import com.shop.security.SecurityReports.Why;
import com.shop.security.SecuritySignals.Verdict;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

/** 모으는 서비스를 실제 DB로. 2026-11-25(수) 12:00으로 고정하고 11-23(월)부터 행을 넣는다. 바깥 트랜잭션이 있는 채로 부르고 모두 되돌린다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, SecurityReportsTest.FixedClock.class})
@Transactional
class SecurityReportsTest {

    static final LocalDate MON = LocalDate.of(2026, 11, 23), WED = LocalDate.of(2026, 11, 25);
    static final List<String> ALL = List.of("SYS_PII_ACCESS_LOG:READ", "PAY_PAYMENT:READ", "SYS_AI:READ");

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            ZoneId kst = ZoneId.of("Asia/Seoul");
            return Clock.fixed(WED.atTime(12, 0).atZone(kst).toInstant(), kst);
        }
    }

    @Autowired SecurityReports reports;
    @Autowired AdminAuditService audit;
    @Autowired JdbcTemplate jdbc;
    @Autowired com.shop.common.code.PolicyValues publicPolicy;
    @Autowired PlatformTransactionManager tx;
    @MockitoSpyBean SecuritySignals signals;
    @MockitoSpyBean com.shop.admin.query.AdminAuditMapper auditMapper;
    @MockitoSpyBean com.shop.common.time.CalendarMapper calendarMapper;

    private static long count(Report r, String code) { return r.lines().stream().map(Line::signal).filter(s -> s.code().equals(code)).findFirst().orElseThrow().count(); }

    private void login(String at, String loginId, String type) {
        String failure = switch (type) { case "LOGIN_FAILURE" -> "WRONG_PASSWORD"; case "MFA_FAILURE" -> "MFA_CODE_MISMATCH"; default -> null; };
        jdbc.update("INSERT INTO SYS_PII_ACCESS_LOG (ACCESSED_AT, ATTEMPTED_LOGIN_ID_VAL, ACCESS_IP, USER_AGENT_VAL, ACCESS_TYPE_CD, SUBJECT_TYPE_CD, RESULT_CD, FAILURE_REASON_CD, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)"
                + " VALUES (?, ?, '203.0.113.9', 'planted agent', ?, 'NONE', ?, ?, 'SYSTEM', 'TEST', NOW(6))", at, loginId, type, failure == null ? "SUCCESS" : "FAILED", failure);
    }

    private void loginAt(LocalDateTime at, String loginId, String type) {
        login(at.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSSSSS")), loginId, type);
    }

    private void access(String at, String type, Integer cnt, String failure) {
        boolean bulk = type.equals("BULK_VIEW") || type.equals("DOWNLOAD");
        jdbc.update("INSERT INTO SYS_PII_ACCESS_LOG (ACCESSED_AT, ADMIN_USER_ID, ACCESS_IP, ACCESS_TYPE_CD, SCREEN_FUNCTION_CD, ACCESS_REASON_CD, SUBJECT_TYPE_CD, SUBJECT_REF_VAL, QUERY_CONDITION_CN, QUERY_BASE_AT, SUBJECT_CNT, RESULT_CD, FAILURE_REASON_CD, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)"
                + " VALUES (?, 1, '203.0.113.9', ?, 'MBR_MEMBER', 'CUSTOMER_INQUIRY', ?, ?, ?, ?, ?, ?, ?, 'ADMIN', '1', NOW(6))",
                at, type, bulk ? "NONE" : "MEMBER", bulk ? null : "1", bulk ? "planted condition" : null, bulk ? at : null, cnt, failure == null ? "SUCCESS" : "FAILED", failure);
    }

    @Test
    @DisplayName("접속 기록: 기준 바로 아래와 바로 그 값, 업무 시간의 경계를 가르고, 점검 화면의 수와 같다. 사람이 적은 글과 접속 주소는 나오지 않는다")
    void accessLog() {
        Report before = reports.read(Set.of(Area.ADMIN_ACCESS), 3, ALL, true);
        int limit = publicPolicy.number(com.shop.common.code.PolicyKey.SYS_REVIEW_LOGIN_FAILURE_CNT);
        int bulk = publicPolicy.number(com.shop.common.code.PolicyKey.SYS_REVIEW_BULK_DOWNLOAD_CNT);
        java.time.LocalTime workStart = publicPolicy.time(com.shop.common.code.PolicyKey.SYS_REVIEW_WORK_START_TIME);
        java.time.LocalTime workEnd = publicPolicy.time(com.shop.common.code.PolicyKey.SYS_REVIEW_WORK_END_TIME);
        for (int i = 0; i < limit - 1; i++) loginAt(MON.atTime(10, 0).plusNanos(i * 1_000_000L), "planted-below", "LOGIN_FAILURE");
        for (int i = 0; i < limit; i++) loginAt(MON.atTime(11, 0).plusNanos(i * 1_000_000L), "planted-exact", "LOGIN_FAILURE");
        for (int i = 0; i < limit - 1; i++) loginAt(MON.plusDays(1).atTime(11, 0).plusNanos(i * 1_000_000L), "planted-mfa", "LOGIN_FAILURE");
        login("2026-11-24 11:02:00", "planted-mfa", "LOGIN_SUCCESS");   // 비밀번호만 맞은 것은 실패를 끊지 않는다
        login("2026-11-24 11:03:00", "planted-mfa", "MFA_FAILURE");
        assertThat(count(reports.read(Set.of(Area.ADMIN_ACCESS), 3, ALL, true), "ADMIN_LOGIN_AFTER_STREAK")).as("아직 성공하지 않음").isEqualTo(count(before, "ADMIN_LOGIN_AFTER_STREAK"));
        login("2026-11-24 11:04:00", "planted-mfa", "MFA_SUCCESS");
        login("2026-11-24 11:05:00", "planted-below", "MFA_SUCCESS");   // 기준 미만 실패 뒤의 성공
        for (int i = 0; i < 2 * limit - 1; i++) loginAt(MON.atTime(13, 0).plusSeconds(i), "planted-broken", i == limit - 1 ? "MFA_SUCCESS" : "LOGIN_FAILURE");
        access(MON.atTime(workStart).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")), "DOWNLOAD", bulk - 1, null);
        access(MON.atTime(workEnd).minusSeconds(1).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")), "DOWNLOAD", bulk, null);
        access(MON.atTime(workEnd).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")), "UNMASK", null, null);
        access("2026-11-23 10:00:00", "BULK_VIEW", 0, "NO_PERMISSION");
        Report r = reports.read(Set.of(Area.ADMIN_ACCESS), 3, ALL, true);
        assertThat(count(r, "ADMIN_LOGIN_FAILURE_STREAK") - count(before, "ADMIN_LOGIN_FAILURE_STREAK")).isEqualTo(2);
        assertThat(count(r, "ADMIN_LOGIN_AFTER_STREAK") - count(before, "ADMIN_LOGIN_AFTER_STREAK")).isEqualTo(1);
        assertThat(count(r, "PII_BULK_DOWNLOAD") - count(before, "PII_BULK_DOWNLOAD")).isEqualTo(1);
        assertThat(count(r, "PII_OFF_HOURS") - count(before, "PII_OFF_HOURS")).isEqualTo(1);
        assertThat(count(r, "PII_NO_PERMISSION") - count(before, "PII_NO_PERMISSION")).isEqualTo(1);
        AdminAuditService.Review screen = audit.review(MON, WED);
        assertThat(count(r, "ADMIN_LOGIN_FAILURE_STREAK")).isEqualTo(screen.loginFailureStreakCnt());
        assertThat(count(r, "PII_OFF_HOURS")).isEqualTo(screen.offHoursCnt());
        assertThat(r.lines().getFirst().signal().verdict()).as("기준을 넘은 것이 먼저").isEqualTo(Verdict.FOUND);
        assertThat(r.toString()).doesNotContain("planted").doesNotContain("203.0.113.9");
    }

    @Test
    @DisplayName("권한이 없는 영역은 읽지 않고, 건수가 어디에도 없으며, 확인하지 못함으로 나온다")
    void notPermitted() {
        Report r = reports.read(Set.of(), 7, List.of("SYS_PII_ACCESS_LOG:READ", "PAY_PAYMENT:WRITE"), true);
        assertThat(r.unchecked()).containsExactly(new Unchecked(Area.PAYMENT, Why.NOT_PERMITTED), new Unchecked(Area.AI, Why.NOT_PERMITTED));
        assertThat(r.lines()).isNotEmpty().allMatch(l -> l.area() == Area.ADMIN_ACCESS);
        assertThat(r.totals().unchecked()).isEqualTo(2);
        assertThat(reports.read(Set.of(Area.AI), 7, ALL, false).unchecked()).as("AI는 최고 관리자만").containsExactly(new Unchecked(Area.AI, Why.NOT_PERMITTED));
        org.mockito.Mockito.verify(signals, org.mockito.Mockito.never()).payments(any(), any(), any());
    }

    @Test
    @DisplayName("한 영역이 실패하고 안쪽 서비스가 되돌림을 표시해도, 나머지 영역은 나오고 바깥 트랜잭션은 살아 있다")
    void oneAreaFails() {
        doAnswer(i -> {
            new TransactionTemplate(tx).executeWithoutResult(s -> { throw new IllegalStateException("숨길 값"); });
            return null;
        }).when(signals).payments(any(), any(), any());
        Report r = reports.read(Set.of(), 7, ALL, true);
        assertThat(r.unchecked()).containsExactly(new Unchecked(Area.PAYMENT, Why.FAILED));
        assertThat(r.lines()).extracting(Line::area).contains(Area.ADMIN_ACCESS, Area.AI).doesNotContain(Area.PAYMENT);
        assertThat(r.toString()).doesNotContain("숨길 값");
        assertThat(new TransactionTemplate(tx).<Boolean>execute(s -> s.isRollbackOnly())).isFalse();
    }

    @Test
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    @DisplayName("바깥 트랜잭션이 없는 길(대시보드의 API)에서도 한 영역의 실패가 나머지를 막지 않는다. 조회 문장이 DB에서 실패한 경우다")
    void oneAreaFailsWithoutOuterTransaction() {
        doAnswer(i -> jdbc.queryForList("SELECT NO_SUCH_COLUMN FROM PAY_PAYMENT")).when(signals).payments(any(), any(), any());
        Report r = reports.read(Set.of(), 7, ALL, true);
        assertThat(r.unchecked()).containsExactly(new Unchecked(Area.PAYMENT, Why.FAILED));
        assertThat(r.lines()).extracting(Line::area).contains(Area.ADMIN_ACCESS, Area.AI);
    }

    @Test
    @DisplayName("기록이 많아도 한 번의 점검에서 달력과 로그인 기록은 한 번씩만 읽는다")
    void readsOnce() {
        for (int i = 0; i < 30; i++) access("2026-11-2" + (3 + i % 3) + " 0" + i % 10 + ":00:00", "UNMASK", null, null);
        reports.read(Set.of(Area.ADMIN_ACCESS), 3, ALL, true);
        org.mockito.Mockito.verify(calendarMapper, org.mockito.Mockito.times(1)).findBetween(any(), any(), any());
        org.mockito.Mockito.verify(auditMapper, org.mockito.Mockito.times(1)).findLoginEvents(any(), any());
    }

    @Test
    @DisplayName("모든 신호가 실제 DB에서 나오고, 신호마다 규칙표의 줄이 있다. 기준을 넘을 수 있는 신호에는 확인할 일이 있다")
    void everySignalHasRule() {
        Report r = reports.read(Set.of(), SecuritySignals.MAX_DAYS, ALL, true);
        assertThat(r.unchecked()).isEmpty();
        assertThat(r.lines()).hasSizeGreaterThan(15).allSatisfy(l -> {
            SecurityRules.Rule rule = SecurityRules.of(l.signal().code());
            assertThat(rule.name()).isEqualTo(l.signal().name());   // 단추가 보내는 이름을 규칙표에서 찾는다
            assertThat(rule).as(l.signal().code()).isNotNull();
            assertThat(rule.menu()).as(l.signal().code()).isEqualTo(l.area().menu);
            if (l.signal().verdict() != Verdict.NO_STANDARD) assertThat(rule.action()).as(l.signal().code()).isNotNull();
        });
        assertThat(r.lines().stream().map(l -> l.signal().code())).doesNotHaveDuplicates();
        assertThat(r.totals().over() + r.totals().within() + r.totals().countOnly()).isEqualTo((int) r.lines().stream().filter(l -> l.signal().verdict() != Verdict.NOT_RECORDED).count());
        assertThat(r.notRecorded()).isNotEmpty().allMatch(s -> s.count() == null && s.verdict() == Verdict.NOT_RECORDED);
    }

    @Test
    @DisplayName("점검이 늦음: 점검한 적이 없으면 0일이 아니라 기록 없음, 기한 날은 0일, 다음 날부터 1일")
    void reviewOverdue() {
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ACTION_TYPE_CD = 'PII_ACCESS_REVIEW'");
        assertThat(overdue().verdict()).isEqualTo(Verdict.NOT_RECORDED);
        assertThat(overdue().count()).isNull();
        reviewed("2026-10-25 09:00:00");
        assertThat(overdue().count()).isZero();
        assertThat(overdue().verdict()).isEqualTo(Verdict.NONE);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ACTION_TYPE_CD = 'PII_ACCESS_REVIEW'");
        reviewed("2026-10-24 09:00:00");
        assertThat(overdue().count()).isEqualTo(1);
        assertThat(overdue().verdict()).isEqualTo(Verdict.FOUND);
    }

    private SecuritySignals.Signal overdue() {
        return reports.read(Set.of(Area.ADMIN_ACCESS), 7, ALL, true).lines().stream().map(Line::signal).filter(s -> s.code().equals("PII_REVIEW_OVERDUE")).findFirst().orElseThrow();
    }

    private void reviewed(String at) {
        jdbc.update("INSERT INTO SYS_ADMIN_ACTION_LOG (LOGGED_AT, ADMIN_USER_ID, ACTION_TYPE_CD, SCREEN_FUNCTION_CD, REQUEST_IP, RESULT_CD, REFERENCE_JSON, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)"
                + " VALUES (?, 1, 'PII_ACCESS_REVIEW', 'SYS_PII_ACCESS_LOG', '203.0.113.9', 'SUCCESS', '{\"periodFrom\": \"2026-10-01\", \"periodTo\": \"2026-10-24\"}', 'ADMIN', '1', NOW(6))", at);
    }

    @Test
    @DisplayName("기간은 1일부터 31일까지")
    void days() {
        assertThat(reports.read(Set.of(Area.AI), 1, ALL, true).from()).isEqualTo(WED);
        for (int d : new int[]{0, 32}) assertThatThrownBy(() -> reports.read(Set.of(), d, ALL, true)).isInstanceOf(IllegalArgumentException.class);
    }
}
