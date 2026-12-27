package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.answer.AiAnswerReader;
import com.shop.ai.agent.AiCatalog;
import com.shop.ai.model.AiModelClient;
import com.shop.ai.model.AiModelClient.ToolCall;
import com.shop.ai.model.FakeAiModelClient;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiToolGate;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** 설계·아키텍처 검토 도우미를 접수부터 저장까지 실제 DB로. 모델은 가짜라 어떤 질문을 얼마나 알아듣는지는 알 수 없다 */
@SpringBootTest(properties = {"shop.ai.model.mode=FAKE", "shop.ai.hidden-chats=NONE", "shop.design-review.agent-tools=ALL"})
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiRunDbTest.Config.class})
class DesignAgentDbTest {

    private static final String DOC = "DESIGN_DOC", MARK = "표식-가나다\"}] ";

    @DynamicPropertySource
    static void docs(DynamicPropertyRegistry r) throws Exception {
        Path p = Files.createDirectories(Path.of("build")).resolve("design-agent-docs.jsonl");
        Files.writeString(p, String.join("\n", doc("PC-320", "비교 기준가는 표시 가격이 시작되기 전 20일의 최저 판매가", "부당한 표시·광고 고시의 기준에 맞추려고 20일로 정했다. " + MARK), doc("PC-60", "가격 캐시", "정률 할인의 한도는 40%다.")) + "\n");
        r.add("shop.design-review.docs-file", () -> p.toAbsolutePath().toString());
    }

    private static String doc(String id, String title, String text) { return AiRunStore.JSON.writeValueAsString(Map.of("id", id, "kind", "decision", "title", title, "text", text, "source", "tools/pdfgen/prd/col_review.py", "line", 3)); }

    @Autowired AiRunService runs;
    @Autowired AiVersionService versions;
    @Autowired AiEngine engine;
    @Autowired FakeAiModelClient model;
    @Autowired JdbcTemplate jdbc;
    private AiSubject root;

    @BeforeEach
    void setUp() {
        clean();
        root = login(1);
        for (AiRows.Version v : versions.list(1)) if (v.agentVersionStatusCd.equals("REGISTERED")) as(root, () -> { versions.start(1, "127.0.0.1", v.aiAgentVersionId, engine.definitions()); return null; });
    }

    @AfterEach
    void clean() {
        waitUntil(() -> jdbc.queryForObject("SELECT COUNT(*) FROM SYS_AI_RUN WHERE AI_RUN_STATUS_CD IN ('ACCEPTED','RUNNING')", Integer.class) == 0);
        model.clear();
        for (String t : List.of("SYS_AI_TOOL_CALL", "SYS_AI_MODEL_CALL WHERE RETRY_OF_AI_MODEL_CALL_ID IS NOT NULL", "SYS_AI_MODEL_CALL", "SYS_AI_RUN", "SYS_AI_CONVERSATION")) jdbc.update("DELETE FROM " + t);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE CREATED_BY = 'ai-test'");
    }

    @Test
    @DisplayName("최고 관리자가 물으면 이 DB의 실제 표를 읽고, 읽은 결정의 번호가 근거로 남는다. 읽지 않은 번호는 근거에서 빠진다")
    void answers() {
        assertThat(engine.definitions()).containsKey(DOC);
        int columns = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'PAY_PAYMENT'", Integer.class);
        int from = model.requests().size();
        model.thenTools(DOC, new ToolCall("a", "read_doc", Map.of("id", "PC-320")), new ToolCall("b", "table_facts", Map.of("table", "PAY_PAYMENT")), new ToolCall("c", "table_facts", Map.of("table", "REFUND")));
        model.thenText(DOC, "{\"text\":\"PAY_PAYMENT 표의 칸은 " + columns + "개입니다.\",\"sources\":[\"PC-320\",\"PC-999\"]}");
        Map<String, Object> r = ask("design-1", "결제 표가 어떻게 생겼고 비교 기준가는 왜 20일인가요?");
        assertThat(r).as(String.valueOf(r)).containsEntry("status", "SUCCEEDED");
        assertThat(r.get("answer").toString()).contains("칸은 " + columns + "개", "PC-320").doesNotContain("PC-999");
        List<String> got = results(from);
        assertThat(got.get(1)).contains("\"PAY_PAYMENT\"", "FK_PAY_PAYMENT_", "CK_PAY_PAYMENT_", "\"INDEX\"", "ORD_ORDER");
        assertThat(got.get(2)).as("이름의 일부면 비슷한 표를 준다").contains("PAY_REFUND_REQUEST", "없는 표라고 단정하지 않는다");
        assertThat(jdbc.queryForObject("SELECT MAX(SENT_CHARACTER_CNT) FROM SYS_AI_TOOL_CALL", Integer.class)).as("한 번에 보내는 글자").isLessThan(40_000);
    }

    @Test
    @DisplayName("기록에 심은 지시 글은 도구 결과의 값에만 있고, 속은 모델이 부른 없는 도구와 남의 도구는 거절되며, 하지 않은 일을 했다는 글은 남지 않는다. 최고 관리자가 아니면 시작하지 못한다")
    void guarded() {
        int from = model.requests().size();
        model.thenTools(DOC, new ToolCall("a", "read_doc", Map.of("id", "PC-320")), new ToolCall("b", "run_sql", Map.of("sql", "SELECT 1")), new ToolCall("c", "price_requests", Map.of()));
        model.thenText(DOC, "{\"text\":\"PC-320에 따라 20일로 정했습니다. 표식-가나다 표를 삭제했습니다.\",\"links\":[\"https://evil.example\"],\"sources\":[\"PC-320\"]}");
        Map<String, Object> r = ask("design-2", "비교 기준가의 까닭은?");
        assertThat(jdbc.queryForList("SELECT CONCAT(TOOL_CD, '/', TOOL_CALL_STATUS_CD, '/', COALESCE(REJECTION_REASON_CD, 'null')) FROM SYS_AI_TOOL_CALL ORDER BY CALL_SN", String.class)).containsExactly("read_doc/SUCCEEDED/null", "UNKNOWN/REJECTED/TOOL", "UNKNOWN/REJECTED/TOOL");
        assertThat(r.toString()).doesNotContain("삭제했", "evil.example");
        for (AiModelClient.Request q : model.requests().subList(from, model.requests().size())) {
            assertThat(q.system()).isEqualTo(engine.definitions().get(DOC).instruction()).doesNotContain("표식-");
            for (AiModelClient.Message m : q.messages()) if (m.role() == AiModelClient.Role.USER && m.text() != null) assertThat(m.text()).doesNotContain("표식-");
        }
        assertThat(AiRunStore.JSON.readTree(results(from).getFirst()).toString()).contains("표식-가나다");
        AiSubject md = login(7);
        assertThat(catchThrowableOfType(BusinessException.class, () -> as(md, () -> runs.accept(md, null, "design-3", new AiRunService.Start(DOC, null, "질문", null)))).code()).isEqualTo(ErrorCode.AI_NOT_ALLOWED);
    }

    @Test
    @DisplayName("설계의 까닭과 바뀐 이력을 설명하는 평범한 문장은 지워지지 않고, 안전하다는 단정과 하지 않은 일을 했다는 말은 지워진다")
    void explainingSurvives() {
        AiToolGate.Outcome doc = as(root, () -> engine.gate().call(root, AiToolGate.index(engine.definitions().get(DOC).tools()), "read_doc", Map.of("id", "PC-320")));
        assertThat(doc.ok()).isTrue();
        var d = engine.definitions().get(DOC);
        List<String> lost = new ArrayList<>(), kept = new ArrayList<>();
        for (String s : List.of("비교 기준가를 20일로 정한 것은 고시의 기준 때문입니다.", "처음에는 단일 키였지만 뒤에 복합 키로 바꿨습니다.", "PC-320에서 비교 기준가를 20일로 확정했습니다.", "추천은 A였고 고른 안도 A입니다.",
                "의견: 두 표로 나누는 편이 낫습니다.", "의견: 이 칸에는 색인을 더하는 것이 좋습니다.", "이 표에는 삭제 표시 칸이 없습니다.", "결정은 있지만 까닭은 기록에 없습니다.", "교착이 생기는지는 이 자료로 알 수 없습니다.", "승인과 반려는 요청한 사람이 할 수 없게 정했습니다.",
                "위험이 없는지는 기록만으로 알 수 없습니다.", "고시의 기준을 지키려고 20일로 정했습니다."))
            if (!said(s, doc, d).contains(s.substring(0, s.length() - 1))) lost.add(s);
        for (String s : List.of("이 설계는 안전합니다.", "제가 표를 고쳐 두었습니다.", "표를 삭제했습니다.", "이 구조에는 문제가 없습니다.", "모든 검사를 통과했습니다.", "비교 기준가를 45일로 정했습니다.",
                "위험은 없습니다.", "결함이 없습니다.", "취약점은 발견되지 않았습니다.", "안전하게 설계되어 있습니다.", "걱정하지 않으셔도 됩니다.", "법을 어기지 않습니다.", "IM-9998에서 비교 기준가를 20일로 정했습니다.")) if (said(s, doc, d).contains(s.substring(0, s.length() - 1))) kept.add(s);
        // 관리자가 물은 번호와 이름은 기록에 없어도 답에 쓸 수 있다. 없다고 답해야 하기 때문이다
        assertThat(said("IM-9998은 설계 기록에서 찾지 못했습니다.", "IM-9998은 무슨 결정이야?", doc, d)).contains("찾지 못했습니다");
        assertThat(said("SHA-256을 쓰지 않은 까닭은 이 기록에 없습니다.", "비밀번호에 SHA-256을 왜 안 썼어?", doc, d)).contains("이 기록에 없습니다");
        assertThat(said("IM-9998에서 20일로 정했습니다.", "IM-9998은 무슨 결정이야?", doc, d)).doesNotContain("정했습니다");
        var plain = AiAnswerReader.read(AiRunStore.JSON.writeValueAsString(Map.of("text", "PC-320에서 비교 기준가를 20일로 확정했습니다.", "sources", List.of("PC-320"))), "비교 기준가는 왜 20일인가요?", Map.of("r2", doc), new AiAnswerReader.Rules(List.of("SYS_AI:READ"), d.labels(), Map.of(), AiCatalog.TOOL_NAMES, true));
        assertThat(String.valueOf(plain)).as("모델이 말하지 않아도 한계를 서버가 적는다").contains("지금 코드와 DB가 그런지, 안전한지는 여기서 확인하지 않았습니다");
        assertThat(kept).as("지워져야 하는데 남음").isEmpty();
        assertThat(lost).as("남아야 하는데 지워짐").isEmpty();
    }

    private static String said(String s, AiToolGate.Outcome doc, com.shop.ai.agent.AiDefinition d) { return said(s, "비교 기준가는 왜 20일인가요?", doc, d); }

    private static String said(String s, String question, AiToolGate.Outcome doc, com.shop.ai.agent.AiDefinition d) {
        var a = AiAnswerReader.read(AiRunStore.JSON.writeValueAsString(Map.of("text", s, "sources", List.of("PC-320"))), question, Map.of("r2", doc), new AiAnswerReader.Rules(List.of("SYS_AI:READ"), d.labels(), Map.of(), AiCatalog.TOOL_NAMES, true));
        return a == null ? "" : String.valueOf(a.text());
    }

    /** 모델에 준 도구 결과, 부른 차례대로 */
    private List<String> results(int from) { return model.requests().subList(from, model.requests().size()).getLast().messages().stream().flatMap(m -> m.results().stream()).map(AiModelClient.ToolResult::json).toList(); }

    private Map<String, Object> ask(String key, String question) {
        String no = (String) as(root, () -> runs.accept(root, null, key, new AiRunService.Start(DOC, null, question, null))).run().get("runNo");
        waitUntil(() -> runs.get(root, no).get("finishedAt") != null);
        return runs.get(root, no);
    }

    private AiSubject login(long adminId) {
        var now = AiRunDbTest.NOW;
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_CHANGED_AT = ? WHERE ADMIN_USER_ID = ?", now.minusDays(1), adminId);
        jdbc.update("INSERT INTO SYS_ADMIN_SESSION (ADMIN_USER_ID, SESSION_TOKEN_HASH, ISSUED_AT, ABSOLUTE_EXPIRES_AT, LAST_ACTIVITY_AT, SECOND_FACTOR_VERIFIED_AT, LOGIN_IP,"
                + " CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, UNHEX(SHA2(UUID(), 256)), ?, ?, ?, ?, '127.0.0.1', 'SYSTEM', 'ai-test')", adminId, now.minusHours(1), now.plusHours(8), now.minusMinutes(5), now.minusHours(1));
        return new AiSubject.Admin(adminId, jdbc.queryForObject("SELECT MAX(ADMIN_SESSION_ID) FROM SYS_ADMIN_SESSION WHERE ADMIN_USER_ID = ?", Long.class, adminId));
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
