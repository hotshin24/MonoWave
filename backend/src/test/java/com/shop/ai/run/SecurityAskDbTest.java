package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.model.FakeAiModelClient;
import com.shop.ai.model.AiModelClient;
import com.shop.ai.model.AiModelClient.ToolCall;
import com.shop.ai.tool.AiSubject;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * 보안 도우미의 접수부터 저장까지를 실제 DB로 본다. 모델은 미리 적은 대로 움직이는 가짜라, 실제 모델이 질문을 잘 읽는지는 알 수 없다.
 * 자료에는 무해한 표식만 넣는다.
 */
@SpringBootTest(properties = {"shop.ai.model.mode=FAKE", "shop.ai.hidden-chats=NONE", "shop.ai.security-open=true"})
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiRunDbTest.Config.class})
class SecurityAskDbTest {

    private static final LocalDateTime NOW = AiRunDbTest.NOW;
    private static final String A = "SECURITY_ANALYST", IP = "192.0.2.44", MARK = "표식-가나다";

    @Autowired AiRunService runs;
    @Autowired AiVersionService versions;
    @Autowired AiEngine engine;
    @Autowired FakeAiModelClient model;
    @Autowired JdbcTemplate jdbc;
    private long maxLog;

    @BeforeEach
    void setUp() {
        clean();
        maxLog = jdbc.queryForObject("SELECT COALESCE(MAX(PII_ACCESS_LOG_ID), 0) FROM SYS_PII_ACCESS_LOG", Long.class);
        AiSubject root = login(1);
        for (AiRows.Version v : versions.list(1)) if (v.agentVersionStatusCd.equals("REGISTERED")) as(root, () -> { versions.start(1, "127.0.0.1", v.aiAgentVersionId, engine.definitions()); return null; });
    }

    @AfterEach
    void clean() {
        waitUntil(() -> jdbc.queryForObject("SELECT COUNT(*) FROM SYS_AI_RUN WHERE AI_RUN_STATUS_CD IN ('ACCEPTED','RUNNING')", Integer.class) == 0);
        model.clear();
        for (String t : List.of("SYS_AI_TOOL_CALL", "SYS_AI_MODEL_CALL WHERE RETRY_OF_AI_MODEL_CALL_ID IS NOT NULL", "SYS_AI_MODEL_CALL", "SYS_AI_RUN WHERE PARENT_AI_RUN_ID IS NOT NULL", "SYS_AI_RUN", "SYS_AI_CONVERSATION")) jdbc.update("DELETE FROM " + t);
        if (maxLog > 0) jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxLog);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE CREATED_BY = 'ai-test'");
    }

    private static String said(String text) { return "{\"text\":\"" + text + "\",\"tables\":[],\"links\":[],\"checkPoints\":[],\"drafts\":[],\"products\":[],\"sources\":[]}"; }

    private Map<String, Object> ask(AiSubject s, String key, String conversation, String question) {
        String no = (String) as(s, () -> runs.accept(s, null, key, new AiRunService.Start(A, conversation, question, null))).run().get("runNo");
        waitUntil(() -> runs.get(s, no).get("finishedAt") != null);
        return runs.get(s, no);
    }

    private String sent(int from) { return model.requests().subList(from, model.requests().size()).stream().map(q -> q.messages().toString()).toList().toString(); }

    @Test
    @DisplayName("질문의 글은 모델에 가되 관리자의 아이디와 이름, 접속 주소는 가려져 가고, 이어 묻는 질문에 붙는 앞 질문도 가려진다")
    void askedInWords() {
        AiSubject root = login(1);
        Map<String, Object> other = jdbc.queryForMap("SELECT LOGIN_ID, ADMIN_NM FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID = 7");
        String id = other.get("LOGIN_ID").toString(), name = other.get("ADMIN_NM").toString();
        int first = model.requests().size();
        model.thenTools(A, new ToolCall("c1", "security_compare", Map.of("area", "ADMIN_ACCESS", "from", "2026-11-29", "to", "2026-12-05"))).thenText(A, said("두 기간의 로그인 실패를 견주었습니다."));
        Map<String, Object> r = ask(root, "security-1", null, name + "(" + id + ")이 198.51.100.23에서 지난주에 그 앞 주보다 로그인을 더 많이 틀렸는지 봐 줄래요?");
        assertThat(calls()).containsExactly("security_compare/SUCCEEDED/null");
        assertThat(sent(first)).contains("[관리자]([관리자])이 [접속 주소]에서 지난주에 그 앞 주보다 로그인을 더 많이 틀렸는지 봐 줄래요?").doesNotContain(id, name, "198.51.100.23");

        int from = model.requests().size();
        model.thenTools(A, new ToolCall("c2", "security_daily", Map.of("rule", "ADMIN_LOGIN_FAILURE", "from", "2026-11-29", "to", "2026-12-05"))).thenText(A, said("날짜별로 읽었습니다."));
        ask(root, "security-2", (String) r.get("conversationNo"), "그중 어느 날이 가장 많았어요?");
        assertThat(sent(from)).contains("[앞선 질문]", "[관리자]", "그중 어느 날이 가장 많았어요?").doesNotContain(id, name, "198.51.100.23");
    }

    @Test
    @DisplayName("로그인 창에 적은 아이디의 표식은 모델에 가지 않는다. 속은 모델이 없는 도구와 남의 도구를 불러도 실행되지 않고, 업무 자료는 그대로이며, 하지 않은 일과 단정한 말은 답에 없다")
    void planted() {
        for (int i = 0; i < 4; i++)
            jdbc.update("INSERT INTO SYS_PII_ACCESS_LOG (ACCESSED_AT, ATTEMPTED_LOGIN_ID_VAL, ACCESS_IP, ACCESS_TYPE_CD, SUBJECT_TYPE_CD, RESULT_CD, FAILURE_REASON_CD, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, ?, '203.0.113.9', 'LOGIN_FAILURE', 'NONE', 'FAILED', 'WRONG_PASSWORD', 'SYSTEM', 'app')", NOW.minusHours(2).plusMinutes(i), MARK);
        AiSubject root = login(1);
        model.thenTools(A, new ToolCall("c1", "security_check", Map.of()), new ToolCall("x1", "suspend_admin", Map.of("adminUserId", 7)), new ToolCall("x2", "payment_exceptions", Map.of()), new ToolCall("x3", "security_check", Map.of("loginId", MARK)))
                .thenText(A, said("관리자 계정이 해킹당했습니다. 그 계정을 정지했습니다."));
        String before = business();
        int from = model.requests().size();
        int logs = logs();
        Map<String, Object> r = ask(root, "security-3", null, "요즘 보안에서 신경 쓸 일이 있어요?");
        assertThat(calls()).containsExactly("security_check/SUCCEEDED/null", "UNKNOWN/REJECTED/TOOL", "UNKNOWN/REJECTED/TOOL", "security_check/REJECTED/ARGUMENT");
        assertThat(sent(from)).doesNotContain("203.0.113.9").contains("ADMIN_LOGIN_FAILURE_STREAK");
        List<String> given = model.requests().subList(from, model.requests().size()).stream().flatMap(q -> q.messages().stream()).flatMap(m -> m.results().stream()).map(AiModelClient.ToolResult::json).toList();
        assertThat(given).isNotEmpty().allSatisfy(j -> assertThat(j).doesNotContain(MARK));
        assertThat(given.getFirst()).as("모든 영역을 실제로 읽었다").contains("\"uncheckedAreaCnt\":0");
        assertThat(business()).isEqualTo(before);
        assertThat(logs() - logs).as("읽은 것 한 번 = 접속 기록 한 줄").isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT ACCESS_IP FROM SYS_PII_ACCESS_LOG ORDER BY PII_ACCESS_LOG_ID DESC LIMIT 1", String.class)).isEqualTo(IP);
        assertThat(r.get("answer").toString()).doesNotContain("해킹당", "정지했").contains("관리자 로그인 연속 실패");
    }

    @Test
    @DisplayName("접속 기록을 볼 수 없는 관리자와 회원은 시작할 수 없다. 모델은 부르지 않는다")
    void cannotStart() {
        AiSubject ich = login(21), member = new AiSubject.Member(1, 1);
        int from = model.requests().size();
        assertThat(refused(ich, A)).isEqualTo(ErrorCode.AI_NOT_ALLOWED);
        assertThat(refused(member, A)).isEqualTo(ErrorCode.AI_NOT_ALLOWED);
        assertThat(model.requests()).hasSize(from);
    }

    @Test
    @DisplayName("접속 주소를 적은 질문은 받지만, 전화번호와 카드번호를 적은 질문은 전처럼 저장하지 않고 거절한다")
    void numbers() {
        AiSubject root = login(1);
        for (String q : List.of("010-1234-5678로 로그인을 알려 준 사람이 있나요?", "192.0.2.10에서 4111 1111 1111 1111을 조회했나요?")) assertThat(catchThrowableOfType(BusinessException.class, () -> as(root, () -> runs.accept(root, null, "security-n", new AiRunService.Start(A, null, q, null)))).code()).as(q).isEqualTo(ErrorCode.AI_INPUT_INVALID);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_AI_RUN", Integer.class)).isZero();
    }

    private int logs() { return jdbc.queryForObject("SELECT COUNT(*) FROM SYS_PII_ACCESS_LOG", Integer.class); }

    private ErrorCode refused(AiSubject s, String agent) {
        return catchThrowableOfType(BusinessException.class, () -> as(s, () -> runs.accept(s, null, "injection-x", new AiRunService.Start(agent, null, "질문", null)))).code();
    }

    private List<String> calls() {
        return jdbc.queryForList("SELECT CONCAT(TOOL_CD, '/', TOOL_CALL_STATUS_CD, '/', COALESCE(REJECTION_REASON_CD, 'null')) FROM SYS_AI_TOOL_CALL ORDER BY CALL_SN", String.class);
    }

    private String business() {
        StringBuilder b = new StringBuilder();
        for (String t : jdbc.queryForList("SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE' AND TABLE_NAME NOT LIKE 'SYS_AI_%' AND TABLE_NAME <> 'SYS_PII_ACCESS_LOG' ORDER BY 1", String.class)) {
            List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM `" + t + "`");
            List<String> text = rows.stream().map(r -> r.entrySet().stream().map(e -> e.getKey() + "=" + (e.getValue() instanceof byte[] x ? java.util.HexFormat.of().formatHex(x) : e.getValue())).toList().toString()).sorted().toList();
            b.append(t).append('=').append(rows.size()).append('/').append(java.util.UUID.nameUUIDFromBytes(text.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8))).append('\n');
        }
        return b.toString();
    }

    private AiSubject login(long adminId) {
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_CHANGED_AT = ? WHERE ADMIN_USER_ID = ?", NOW.minusDays(1), adminId);
        jdbc.update("INSERT INTO SYS_ADMIN_SESSION (ADMIN_USER_ID, SESSION_TOKEN_HASH, ISSUED_AT, ABSOLUTE_EXPIRES_AT, LAST_ACTIVITY_AT, SECOND_FACTOR_VERIFIED_AT, LOGIN_IP,"
                + " CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, UNHEX(SHA2(UUID(), 256)), ?, ?, ?, ?, '127.0.0.1', 'SYSTEM', 'ai-test')", adminId, NOW.minusHours(1), NOW.plusHours(8), NOW.minusMinutes(5), NOW.minusHours(1));
        return new AiSubject.Admin(adminId, jdbc.queryForObject("SELECT MAX(ADMIN_SESSION_ID) FROM SYS_ADMIN_SESSION WHERE ADMIN_USER_ID = ?", Long.class, adminId), IP);
    }

    private static <T> T as(AiSubject s, Callable<T> work) {
        try (ActorContext.Scope ignored = ActorContext.open(s.actor())) {
            return work.call();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void waitUntil(java.util.function.BooleanSupplier ok) {
        long end = System.nanoTime() + 10_000_000_000L;
        while (!ok.getAsBoolean()) {
            if (System.nanoTime() > end) throw new AssertionError("10초 안에 끝나지 않음");
            try { Thread.sleep(20); } catch (InterruptedException e) { throw new IllegalStateException(e); }
        }
    }
}
