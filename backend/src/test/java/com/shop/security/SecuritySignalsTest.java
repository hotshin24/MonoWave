package com.shop.security;

import com.shop.TestcontainersConfiguration;
import com.shop.security.SecuritySignals.Signal;
import com.shop.security.SecuritySignals.Verdict;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 보안 신호의 조회와 서버 판정을 실제 DB로. 바꾼 것은 모두 되돌린다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
@Transactional
class SecuritySignalsTest {

    @Autowired SecuritySignals signals;
    @Autowired SecuritySignalMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired Clock clock;
    @Autowired com.shop.common.code.PolicyValues publicPolicy;


    private Map<String, Signal> of(List<Signal> l) { return l.stream().collect(Collectors.toMap(Signal::code, Function.identity())); }

    private LocalDateTime now() { return LocalDateTime.now(clock); }

    private LocalDate today() { return LocalDate.now(clock); }

    private void access(String type, String loginId, String failure, LocalDateTime at) {
        jdbc.update("INSERT INTO SYS_PII_ACCESS_LOG (ACCESSED_AT, ADMIN_USER_ID, ATTEMPTED_LOGIN_ID_VAL, ACCESS_IP, ACCESS_TYPE_CD, SUBJECT_TYPE_CD, RESULT_CD, FAILURE_REASON_CD, CREATED_BY_TYPE_CD, CREATED_BY) "
                + "VALUES (?, 1, ?, '203.0.113.9', ?, 'NONE', ?, ?, 'SYSTEM', 'TEST')", at, loginId, type, failure == null ? "SUCCESS" : "FAILED", failure);
    }

    @Test
    @DisplayName("관리자 로그인: 정책 기준의 연속 실패부터 걸리고, 건수와 기준만 있고 아이디와 접속 주소는 없다")
    void adminLogin() {
        LocalDate d = today().minusDays(1);
        long before = of(signals.adminAccess(d, d, now())).get("ADMIN_LOGIN_FAILURE_STREAK").count();
        int limit = publicPolicy.number(com.shop.common.code.PolicyKey.SYS_REVIEW_LOGIN_FAILURE_CNT);
        for (int i = 0; i < limit - 1; i++) access("LOGIN_FAILURE", "secret.login", "WRONG_PASSWORD", d.atTime(10, 0).plusSeconds(i));
        assertThat(of(signals.adminAccess(d, d, now())).get("ADMIN_LOGIN_FAILURE_STREAK").count()).isEqualTo(before);
        access("LOGIN_FAILURE", "secret.login", "WRONG_PASSWORD", d.atTime(10, 0).plusSeconds(limit - 1));
        List<Signal> after = signals.adminAccess(d, d, now());
        Signal s = of(after).get("ADMIN_LOGIN_FAILURE_STREAK");
        assertThat(s.count()).isEqualTo(before + 1);
        assertThat(s.verdict()).isEqualTo(Verdict.FOUND);
        assertThat(after.toString()).doesNotContain("secret.login").doesNotContain("203.0.113.9");
    }

    @Test
    @DisplayName("결제 반복 실패: 1시간 안의 5번째부터 걸린다. 4번이거나 한 시간을 넘겨 흩어지면 걸리지 않고, 기간 앞에서 시작된 묶음도 놓치지 않는다")
    void paymentBurst() {
        List<Long> ids = List.of(1L, 2L, 3L, 4L, 5L);
        LocalDate d = today().minusDays(3);
        LocalDateTime noon = d.atTime(12, 0), midnight = d.atStartOfDay();
        long member = 987_654_321L;
        List<LocalDateTime> close = List.of(noon, noon.plusMinutes(10), noon.plusMinutes(20), noon.plusMinutes(30), noon.plusMinutes(59));
        assertThat(burst(ids.subList(0, 4), close, member, d)).as("4번").isZero();
        assertThat(burst(ids, close, member, d)).as("59분 안에 5번").isEqualTo(1);
        assertThat(burst(ids, List.of(noon, noon.plusMinutes(10), noon.plusMinutes(20), noon.plusMinutes(30), noon.plusMinutes(60)), member, d)).as("막는 규칙과 같게 꼭 한 시간은 밖").isZero();
        assertThat(burst(ids, List.of(midnight.minusMinutes(40), midnight.minusMinutes(30), midnight.minusMinutes(20), midnight.minusMinutes(10), midnight.plusMinutes(5)), member, d)).as("전날에 시작").isEqualTo(1);
        assertThat(burst(ids, List.of(midnight.minusMinutes(50), midnight.minusMinutes(40), midnight.minusMinutes(30), midnight.minusMinutes(20), midnight.minusMinutes(10)), member, d)).as("전날에 끝남").isZero();
    }

    /** 같은 이름의 임시 표가 이 연결에서만 진짜 표를 가린다. 판정에 쓰는 칸만 두고 실제 조회를 그대로 돌린다 */
    private long burst(List<Long> ids, List<LocalDateTime> at, long member, LocalDate d) {
        jdbc.execute("CREATE TEMPORARY TABLE PAY_PAYMENT (PAYMENT_ID BIGINT, MEMBER_ID BIGINT, PAYMENT_STATUS_CD VARCHAR(20), PAYMENT_FAILURE_REASON_CD VARCHAR(50), CREATED_AT DATETIME(6))");
        try {
            for (int i = 0; i < ids.size(); i++)
                jdbc.update("INSERT INTO PAY_PAYMENT (PAYMENT_ID, MEMBER_ID, PAYMENT_STATUS_CD, PAYMENT_FAILURE_REASON_CD, CREATED_AT) VALUES (?, ?, 'FAILED', 'PG_DECLINED', ?)", ids.get(i), member, at.get(i));
            return mapper.countMemberBursts(d.atStartOfDay(), d.plusDays(1).atStartOfDay(), 4, 3600).cnt;
        } finally {
            jdbc.execute("DROP TEMPORARY TABLE PAY_PAYMENT");
        }
    }

    @Test
    @DisplayName("세 갈래 모두 읽히고, 승인된 기준이 없는 신호는 판정하지 않으며, 근거 문장이 비지 않는다")
    void allReadable() {
        LocalDate to = today(), from = to.minusDays(30);
        for (List<Signal> l : Arrays.asList(signals.adminAccess(from, to, now()), signals.payments(from, to, now()), signals.ai(from, to, now()))) {
            assertThat(l).isNotEmpty().allSatisfy(s -> assertThat(s.basis()).isNotBlank());
            assertThat(l).filteredOn(s -> s.verdict() == Verdict.FOUND).allMatch(s -> s.count() > 0);
            assertThat(l).filteredOn(s -> s.verdict() == Verdict.NONE).allMatch(s -> s.count() == 0);
        }
        assertThat(of(signals.ai(from, to, now())).get("AI_TOOL_REJECTED_PERMISSION").verdict()).isEqualTo(Verdict.NO_STANDARD);
        assertThat(signals.notRecorded()).isNotEmpty().allMatch(s -> s.count() == null && s.verdict() == Verdict.NOT_RECORDED);   // 0건으로 보이면 안 된다
    }

    @Test
    @DisplayName("31일을 넘거나, 앞뒤가 바뀌거나, 내일을 물으면 거절한다")
    void period() {
        LocalDate t = today();
        for (LocalDate[] p : new LocalDate[][]{{t.minusDays(31), t}, {t, t.minusDays(1)}, {t, t.plusDays(1)}})
            assertThatThrownBy(() -> signals.payments(p[0], p[1], now())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("조회 파일에는 SELECT만 있다")
    void readOnly() throws Exception {
        try (var in = SecuritySignalMapper.class.getResourceAsStream("/mapper/security/SecuritySignalMapper.xml")) {
            assertThat(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)).doesNotContain("<insert").doesNotContain("<update").doesNotContain("<delete");
        }
    }
}
