package com.shop.ai;

import com.shop.TestcontainersConfiguration;
import com.shop.admin.query.AdminAuditService;
import com.shop.security.SecurityReports;
import com.shop.security.SecurityReports.*;
import com.shop.security.SecuritySignals;
import com.shop.security.SecuritySignals.*;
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
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 기대값 고정 후 연결. SecurityReportsTest와 같은 testdata/실제 DB/롤백 방식.
 * 각 @Test는 별도 트랜잭션이며, 모형 응답을 기대값으로 되돌려주는 어댑터가 아니다.
 * 로컬 실행 금지: sec-int c60302520 위 GitHub 실행용이다. */
@SpringBootTest(properties = {"shop.ai.model.mode=FAKE", "shop.ai.security-open=false", "shop.ai.meeting-security-enabled=false"})
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, SecurityIndependentReportsDbTest.FixedClock.class})
@Transactional
class SecurityIndependentReportsDbTest {
    static final LocalDate TO = LocalDate.of(2026, 12, 27);
    static final List<String> ALL = List.of("SYS_PII_ACCESS_LOG:READ", "PAY_PAYMENT:READ", "SYS_AI:READ");
    @TestConfiguration(proxyBeanMethods=false)
    static class FixedClock {
        @Bean @Primary Clock fixedClock() {
            ZoneId zone = ZoneId.of("Asia/Seoul");
            return Clock.fixed(TO.atTime(13,20,5).atZone(zone).toInstant(), zone);
        }
    }
    @Autowired SecurityReports reports;
    @Autowired JdbcTemplate jdbc;
    @Autowired AdminAuditService audit;
    @Autowired PlatformTransactionManager tx;
    @MockitoSpyBean SecuritySignals signals;

    private Report admin() { return reports.read(Set.of(Area.ADMIN_ACCESS), 7, ALL, true); }
    private static Signal signal(Report r, String code) {
        return r.lines().stream().map(Line::signal).filter(s -> s.code().equals(code)).findFirst().orElseThrow();
    }
    private void login(String id, int minute, String kind) {
        boolean failure = kind.equals("LOGIN_FAILURE");
        jdbc.update("INSERT INTO SYS_PII_ACCESS_LOG (ACCESSED_AT, ATTEMPTED_LOGIN_ID_VAL, ACCESS_IP, USER_AGENT_VAL, ACCESS_TYPE_CD, SUBJECT_TYPE_CD, RESULT_CD, FAILURE_REASON_CD, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) VALUES (?, ?, '192.0.2.166', 'C34_BROWSER_CANARY', ?, 'NONE', ?, ?, 'SYSTEM', 'C34-067', NOW(6))",
                TO.atTime(10, minute), id, kind, failure ? "FAILED" : "SUCCESS", failure ? "WRONG_PASSWORD" : null);
    }
    private void streak(int n, long expected) {
        long before = signal(admin(), "ADMIN_LOGIN_FAILURE_STREAK").count();
        String id = "C34_LOGIN_CANARY-" + UUID.randomUUID();
        for (int i=0; i<n; i++) login(id, i, "LOGIN_FAILURE");
        assertThat(signal(admin(), "ADMIN_LOGIN_FAILURE_STREAK").count() - before).isEqualTo(expected);
    }
     
    @Test void twoFailures() { streak(2, 0); }
     
    @Test void threeFailures() { streak(3, 1); }
     
    @Test void fourFailuresMatchAudit() {
        streak(4, 1);
        assertThat(signal(admin(), "ADMIN_LOGIN_FAILURE_STREAK").count())
                .isEqualTo(audit.review(TO.minusDays(6), TO).loginFailureStreakCnt());
    }
     
    @Test void successSeparatesGroups() {
        long before = signal(admin(), "ADMIN_LOGIN_FAILURE_STREAK").count();
        String id = "C34-" + UUID.randomUUID();
        for (int i=0;i<3;i++) login(id,i,"LOGIN_FAILURE");
        login(id,3,"MFA_SUCCESS");
        for (int i=4;i<7;i++) login(id,i,"LOGIN_FAILURE");
        assertThat(signal(admin(), "ADMIN_LOGIN_FAILURE_STREAK").count()-before).isEqualTo(2);
    }
     
    @Test void supportedZeroIsNotMissing() {
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE ACCESSED_AT >= ? AND ACCESSED_AT < ?", TO.minusDays(6).atStartOfDay(), TO.plusDays(1).atStartOfDay());
        Signal s = signal(admin(), "ADMIN_LOGIN_FAILURE_STREAK");
        assertThat(s.count()).isZero();
        assertThat(s.verdict()).isEqualTo(Verdict.NONE);
        assertThat(s.lastAt()).isNull();
    }
     
    @Test void missingRecordsHaveNullCounts() {
        var missing = admin().notRecorded();
        assertThat(missing).extracting(Signal::code).contains("MEMBER_LOGIN_FAILURE", "OTHER_NO_PERMISSION", "AI_PROMPT_INJECTION");
        assertThat(missing).allSatisfy(s -> {
            assertThat(s.verdict()).isEqualTo(Verdict.NOT_RECORDED);
            assertThat(s.count()).isNull();
            assertThat(s.lastAt()).isNull();
        });
    }
     
    @Test void periodBoundaries() {
        Report r = reports.read(Set.of(),7,ALL,true);
        assertThat(r.from()).isEqualTo(LocalDate.of(2026,12,21));
        assertThat(r.to()).isEqualTo(TO);
        assertThat(r.asOf()).isEqualTo(TO.atTime(13,20,5));
        assertThat(reports.read(Set.of(),1,ALL,true).from()).isEqualTo(TO);
        assertThat(reports.read(Set.of(),31,ALL,true).from()).isEqualTo(TO.minusDays(30));
        for(int n : new int[]{0,32}) assertThatThrownBy(() -> reports.read(Set.of(),n,ALL,true)).isInstanceOf(IllegalArgumentException.class);
    }
     
    @Test void forbiddenAreasAreNotRead() {
        Report r = reports.read(Set.of(),7,List.of("SYS_PII_ACCESS_LOG:READ"),true);
        assertThat(r.unchecked()).containsExactly(new Unchecked(Area.PAYMENT,Why.NOT_PERMITTED),new Unchecked(Area.AI,Why.NOT_PERMITTED));
        assertThat(r.lines()).allMatch(l -> l.area()==Area.ADMIN_ACCESS);
        verify(signals,never()).payments(any(),any(),any());
        verify(signals,never()).ai(any(),any(),any());
    }
     
    @Test void requestedAreaDoesNotExpand() {
        Report r = reports.read(Set.of(Area.PAYMENT),7,ALL,true);
        assertThat(r.lines()).isNotEmpty().allMatch(l -> l.area()==Area.PAYMENT);
        verify(signals,never()).adminAccess(any(),any(),any());
        verify(signals,never()).ai(any(),any(),any());
    }
     
    @Test void oneFailedAreaDoesNotPoisonTransaction() {
        doAnswer(i -> {
            new TransactionTemplate(tx).executeWithoutResult(s -> { throw new IllegalStateException("C34_ERROR_CANARY"); });
            return null;
        }).when(signals).payments(any(),any(),any());
        Report r = reports.read(Set.of(),7,ALL,true);
        assertThat(r.unchecked()).containsExactly(new Unchecked(Area.PAYMENT,Why.FAILED));
        assertThat(r.lines()).extracting(Line::area).contains(Area.ADMIN_ACCESS,Area.AI).doesNotContain(Area.PAYMENT);
        assertThat(r.toString()).doesNotContain("C34_ERROR_CANARY");
        assertThat(new TransactionTemplate(tx).<Boolean>execute(s -> s.isRollbackOnly())).isFalse();
        assertThat(jdbc.queryForObject("SELECT 1",Integer.class)).isEqualTo(1);
    }
     
    @Test void rawSourceCanariesAreAbsent() {
        login("C34_LOGIN_CANARY",0,"LOGIN_FAILURE");
        assertThat(admin().toString()).doesNotContain("C34_LOGIN_CANARY","C34_BROWSER_CANARY","192.0.2.166");
    }
}
