package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.admin.service.AdminAuthorization;
import com.shop.ai.agent.AiCatalog;
import com.shop.ai.engine.AiCallPermits;
import com.shop.ai.engine.AiEngineLimits;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiToolGate;
import com.shop.ai.tool.AiToolGate.Denial;
import com.shop.ai.tool.AiToolGate.Outcome;
import com.shop.common.actor.ActorContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 보안 분석의 실제 도구를 관문을 거쳐 실제 DB로 부른다. 읽은 것이 접속 기록에 남는지, 남기지 못하면 자료가 나오지 않는지 */
@SpringBootTest(properties = "shop.ai.security-open=true")
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class AiSecurityReadLogTest {

    private static final String IP = "192.0.2.44";

    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager tx;
    @Autowired AdminAuthorization authz;
    @Autowired AiCatalog catalog;
    @Autowired AiSecurityReadLog reads;
    @Autowired Clock clock;

    private AiCallPermits permits;
    private AiToolGate gate;
    private Map<String, AiTool> tools;
    private long maxLog, maxSession, session;

    @BeforeEach
    void ready() {
        maxLog = jdbc.queryForObject("SELECT COALESCE(MAX(PII_ACCESS_LOG_ID), 0) FROM SYS_PII_ACCESS_LOG", Long.class);
        maxSession = jdbc.queryForObject("SELECT COALESCE(MAX(ADMIN_SESSION_ID), 0) FROM SYS_ADMIN_SESSION", Long.class);
        jdbc.update("INSERT INTO SYS_ADMIN_SESSION (SESSION_TOKEN_HASH, ADMIN_USER_ID, LOGIN_IP, ABSOLUTE_EXPIRES_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (UNHEX(REPEAT('ab', 32)), 1, '198.51.100.7', NOW(6) + INTERVAL 1 HOUR, 'ADMIN', '1')");
        session = jdbc.queryForObject("SELECT MAX(ADMIN_SESSION_ID) FROM SYS_ADMIN_SESSION", Long.class);
        // DB 자리가 하나뿐이다: 조회와 기록이 연결을 함께 쥐면 여기서 막힌다
        permits = new AiCallPermits(new AiEngineLimits(new AiEngineLimits.Lane(1, 1), new AiEngineLimits.Lane(1, 1), 1, 1, Duration.ofMillis(500), Duration.ofSeconds(2), Duration.ofSeconds(5), false), tx);
        gate = new AiToolGate(permits, authz, s -> true, clock, (s, o) -> {
            if (reads.needed(o)) permits.save(() -> {
                reads.write((AiSubject.Admin) s, o);
                return null;
            });
        });
        tools = AiToolGate.index(catalog.definitions("FAKE").get(AiCatalog.SECURITY).tools());
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxLog);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
    }

    private Outcome call(String ip, Map<String, Object> args) { return call("security_check", ip, args); }

    private Outcome call(String tool, String ip, Map<String, Object> args) {
        AiSubject.Admin me = new AiSubject.Admin(1, session, ip);
        return ActorContext.callAs(me.actor(), () -> {
            try {
                return gate.call(me, tools, tool, args);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private List<Map<String, Object>> logs() { return jdbc.queryForList("SELECT * FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxLog); }

    @Test
    @DisplayName("접속 기록을 읽은 조회마다 한 줄이 남고, 결제나 AI만 읽은 조회는 남기지 않는다. 남긴 줄에 결과의 내용은 없다")
    void oneRowPerRead() {
        Outcome o = call(IP, Map.of());
        assertThat(o.denial()).isNull();
        assertThat(o.rows()).isNotEmpty();
        assertThat(o.summary()).as("읽기 전용 연결이라 모두 조회하지 못함이 되는 일이 없다").containsEntry("uncheckedAreaCnt", 0);
        assertThat(logs()).singleElement().satisfies(l -> {
            assertThat(l).as("로그인한 주소가 아니라 질문을 보낸 주소").containsEntry("ACCESS_IP", IP).containsEntry("ACCESS_TYPE_CD", "BULK_VIEW").containsEntry("RESULT_CD", "SUCCESS").containsEntry("SUBJECT_CNT", o.rows().size())
                    .containsEntry("ADMIN_SESSION_ID", session).containsEntry("SCREEN_FUNCTION_CD", "SYS_PII_ACCESS_LOG").containsEntry("ACCESS_REASON_CD", "SYSTEM_OPERATION");
            assertThat(l.get("QUERY_CONDITION_CN").toString()).startsWith("AI 보안 분석, 기간=");
        });
        assertThat(call(IP, Map.of("area", "PAYMENT")).ok()).isTrue();
        assertThat(call(IP, Map.of("area", "AI")).ok()).isTrue();
        assertThat(logs()).hasSize(1);
        assertThat(call(IP, Map.of("rule", "ADMIN_LOGIN_FAILURE")).ok()).isTrue();
        assertThat(logs()).hasSize(2);
        assertThat(call(IP, Map.of("rule", "PAYMENT_FAILURE")).ok()).as("결제의 규칙 하나는 접속 기록을 읽지 않는다").isTrue();
        assertThat(logs()).hasSize(2);
        Outcome compared = call("security_compare", IP, Map.of("area", "ADMIN_ACCESS")), daily = call("security_daily", IP, Map.of("rule", "ADMIN_LOGIN_FAILURE"));
        assertThat(compared.ok()).isTrue();
        assertThat(compared.rows()).isNotEmpty().allMatch(r -> r.containsKey("previousCount"));
        assertThat(daily.ok()).isTrue();
        assertThat(daily.rows()).hasSize(7);
        assertThat(((Number) daily.summary().get("total")).longValue()).as("날짜별 수의 합 = 한 번에 센 수").isEqualTo(((Number) call(IP, Map.of("rule", "ADMIN_LOGIN_FAILURE")).rows().getFirst().get("count")).longValue());
        assertThat(logs()).hasSize(5);
    }

    @Test
    @DisplayName("접속 기록을 남길 수 없으면 조회 실패가 되고, 읽은 자료는 한 줄도 나오지 않는다")
    void noLogNoData() {
        Outcome o = call(null, Map.of());
        assertThat(o.denial()).isEqualTo(Denial.FAILED);
        assertThat(o.rows()).isEmpty();
        assertThat(o.summary()).isEmpty();
        assertThat(logs()).isEmpty();
        assertThat(new AiSubject.Admin(1, session, IP).toString()).doesNotContain(IP);
    }

    @Test
    @DisplayName("판정하는 동안 업무 표는 그대로다")
    void readsOnly() {
        List<Long> before = rows();
        LocalDate today = LocalDate.now(clock);
        assertThat(call(IP, Map.of("from", today.minusDays(30).toString(), "to", today.toString())).ok()).as("실제로 읽었다").isTrue();
        assertThat(call("security_compare", IP, Map.of()).ok()).isTrue();
        assertThat(call("security_daily", IP, Map.of("rule", "ADMIN_LOGIN_FAILURE")).ok()).isTrue();
        assertThat(rows()).isEqualTo(before);
    }

    private List<Long> rows() {
        return java.util.stream.Stream.of("PAY_PAYMENT", "PAY_PAYMENT_PROCESSING", "SYS_ADMIN_USER", "SYS_ADMIN_USER_ROLE", "SYS_ADMIN_ACTION_LOG", "MBR_LOGIN_ACCOUNT", "SYS_AI_RUN", "SYS_AI_TOOL_CALL", "ORD_ORDER")
                .flatMap(t -> java.util.stream.Stream.of("SELECT COUNT(*) FROM " + t, "CHECKSUM TABLE " + t)).map(q -> {
                    Map<String, Object> r = jdbc.queryForMap(q);
                    return ((Number) r.values().stream().filter(v -> v instanceof Number).findFirst().orElseThrow()).longValue();
                }).toList();
    }
}
