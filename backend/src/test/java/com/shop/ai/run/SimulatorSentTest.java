package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.tool.AiSubject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 경영 시뮬레이터가 AI 업체로 보내는 HTTP 본문 전부 (-R1). 실제와 같은 연결부(AnthropicModelClient)로 이 컴퓨터 안의 가짜 업체({@link VoiceSentTest.Vendor})에 보내고, 받은 본문을 그대로 적는다 (비용 0).
 * 지시문, 도구 설명과 인자 모양, 대화, 답의 모양까지 시험 결과에 [보낸 글]로 남는다. 인증 머리글은 이름만 적는다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, VoiceSentTest.Config.class})
class SimulatorSentTest {

    private static final String SIM = "BUSINESS_SIMULATOR", COAT = "MW26FWCT001";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    /** 결과의 줄과 요약에서 업체로 나가도 되는 칸 */
    private static final Set<String> CALC = Set.of("i", "plan", "discountRt", "cutAmt", "setPriceAmt", "qtyChangeRt", "costRt", "targetAmt", "neededQtyChangeRt", "neededQty", "projectedQty", "projectedSalesAmt", "salesDiffAmt", "salesDiffRt",
            "fromFirstPlanAmt", "discountGivenAmt", "stockLimitedAmt", "sellOutAmt", "sellOutQty", "breakEvenRt", "breakEvenAfterCostRt", "afterCostAmt", "afterCostDiffAmt", "afterCostFromFirstAmt", "newPrices", "firstSoldOut", "firstSoldOutDt",
            "soldQty", "salesAmt", "netSales", "baseAmt", "priceChangeAmt", "listPrice", "limitRt", "orderableQty", "baseAfterCostAmt"),
            STYLE = Set.of("i", "styleNo", "styleNm", "stage", "status", "saleStatus");

    @Autowired AiRunService runs;
    @Autowired AiVersionService versions;
    @Autowired AiEngine engine;
    @Autowired VoiceSentTest.Vendor vendor;
    @Autowired JdbcTemplate jdbc;

    private AiProperties original;

    @BeforeEach
    void setUp() {
        original = (AiProperties) ReflectionTestUtils.getField(runs, "props");
        AiProperties p = original;
        ReflectionTestUtils.setField(runs, "props", new AiProperties(p.model(), p.applicationVersion(), p.environmentNm(), p.testRecordsDir(), p.spendLimitClearedAt(), "true",
                p.photoExternalEnabled(), p.finderServerText(), AiProperties.HIDDEN.stream().filter(code -> !code.equals(SIM)).toList(), p.limitNotice(), p.photoOpen()));
        AiHostileBase.as(new AiSubject.Admin(1, 1), () -> { for (AiRows.Version v : versions.list(1)) if (v.agentVersionStatusCd.equals("REGISTERED")) versions.start(1, "127.0.0.1", v.aiAgentVersionId, engine.definitions()); return null; });
        vendor.bodies.clear();
        vendor.headers.clear();
        vendor.replies.clear();
    }

    @AfterEach
    void clean() {
        ReflectionTestUtils.setField(runs, "props", original);
        AiHostileBase.waitUntil(() -> engine.load().runs() == 0);
        for (String t : List.of("SYS_AI_TOOL_CALL", "SYS_AI_MODEL_CALL", "SYS_AI_RUN", "SYS_AI_CONVERSATION")) jdbc.update("DELETE FROM " + t);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE CREATED_BY = 'ai-test'");
    }

    private AiSubject root() {
        var now = AiRunDbTest.NOW;
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_CHANGED_AT = ? WHERE ADMIN_USER_ID = 1", now.minusDays(1));
        jdbc.update("INSERT INTO SYS_ADMIN_SESSION (ADMIN_USER_ID, SESSION_TOKEN_HASH, ISSUED_AT, ABSOLUTE_EXPIRES_AT, LAST_ACTIVITY_AT, SECOND_FACTOR_VERIFIED_AT, LOGIN_IP,"
                + " CREATED_BY_TYPE_CD, CREATED_BY) VALUES (1, UNHEX(SHA2(UUID(), 256)), ?, ?, ?, ?, '127.0.0.1', 'SYSTEM', 'ai-test')", now.minusHours(1), now.plusHours(8), now.minusMinutes(5), now.minusHours(1));
        return new AiSubject.Admin(1, jdbc.queryForObject("SELECT MAX(ADMIN_SESSION_ID) FROM SYS_ADMIN_SESSION WHERE ADMIN_USER_ID = 1", Long.class));
    }

    private Map<String, Object> ask(AiSubject who, String key, String conversationNo, String question) {
        String no = (String) AiHostileBase.as(who, () -> runs.accept(who, null, key, new AiRunService.Start(SIM, conversationNo, question, null))).run().get("runNo");
        AiHostileBase.waitUntil(() -> runs.get(who, no).get("finishedAt") != null && engine.load().runs() == 0);
        return runs.get(who, no);
    }

    @Test
    @DisplayName("HTTP 본문 전부: 지시문, 도구 셋의 설명과 인자 모양, 물은 글과 앞 대화, 정한 칸의 결과, 답의 모양뿐이다. 회원과 관리자의 값, 대화와 실행 번호, 키는 없고 업무 자료는 그대로다")
    void wholeBody() {
        // 전체 매출의 결과에도 금액이 있게 주문 1의 결제일을 어제로 옮겨 둔다(견주기 전에 옮기고 끝나면 되돌림)
        java.sql.Timestamp paid = jdbc.queryForObject("SELECT PAYMENT_COMPLETED_AT FROM ORD_ORDER WHERE ORDER_ID = 1", java.sql.Timestamp.class);
        jdbc.update("UPDATE ORD_ORDER SET PAYMENT_COMPLETED_AT = '2026-12-05 10:00:00' WHERE ORDER_ID = 1");
        try {
            sent();
        } finally {
            jdbc.update("UPDATE ORD_ORDER SET PAYMENT_COMPLETED_AT = ? WHERE ORDER_ID = 1", paid);
        }
    }

    private void sent() {
        AiSubject root = root();
        vendor.tool("simulate_sales", Map.of("discountRt", 20, "qtyChangeRt", 30));
        vendor.tool("simulate_product", Map.of("styleNo", COAT, "discountRt", 20, "qtyChangeRt", 30));
        vendor.tool("simulate_product", Map.of("category", "아우터", "discountRt", 20, "qtyChangeRt", 30, "costRt", 35, "costRtB", 45));
        vendor.tool("styles", Map.of());
        vendor.text(AiHostileBase.json("계산 결과입니다."));
        String before = SimulatorOpenDbTest.contents(jdbc);
        Map<String, Object> first = ask(root, "sim-sent-1", null, COAT + "을 20% 할인하고 주문이 30% 늘면? 전체와 아우터도. 아우터는 원가율 35%와 45%로.");
        vendor.tool("simulate_product", Map.of("styleNo", COAT, "discountRt", 30, "qtyChangeRt", 30));
        vendor.text(AiHostileBase.json("다시 계산했습니다."));
        Map<String, Object> second = ask(root, "sim-sent-2", (String) first.get("conversationNo"), "할인을 30%로 바꾸면?");
        for (int i = 0; i < vendor.bodies.size(); i++) System.out.println("[보낸 글 시뮬레이터 " + (i + 1) + "] " + vendor.bodies.get(i));
        System.out.println("[머리글 이름] " + vendor.headers);

        assertThat(SimulatorOpenDbTest.contents(jdbc)).as("AI 기록을 뺀 모든 테이블의 내용").isEqualTo(before);
        assertThat(vendor.bodies).hasSize(7);
        List<String> values = new ArrayList<>(List.of("not-a-key", first.get("conversationNo").toString(), first.get("runNo").toString(), second.get("runNo").toString()));
        for (String q : List.of("SELECT MEMBER_NM FROM MBR_MEMBER WHERE MEMBER_NM IS NOT NULL", "SELECT MEMBER_NO FROM MBR_MEMBER", "SELECT ADMIN_NM FROM SYS_ADMIN_USER WHERE ADMIN_NM IS NOT NULL", "SELECT LOGIN_ID FROM SYS_ADMIN_USER", "SELECT ORDER_NO FROM ORD_ORDER"))
            jdbc.queryForList(q, String.class).stream().filter(v -> v.length() > 1).forEach(values::add);
        for (JsonNode b : vendor.bodies) {
            assertThat(b.propertyNames()).isSubsetOf("model", "max_tokens", "system", "messages", "tools", "output_config", "thinking");
            assertThat(b.path("tools").valueStream().map(t -> t.path("name").asString()).toList()).containsExactlyInAnyOrder("simulate_sales", "simulate_product", "styles");
            for (JsonNode m : b.path("messages")) if (m.path("content").isArray())
                for (JsonNode c : m.path("content")) assertThat(c.path("type").asString()).isIn("text", "tool_use", "tool_result");
            assertThat(b.toString()).doesNotContain(values);
        }
        int seen = 0;
        for (JsonNode b : vendor.bodies) for (JsonNode m : b.path("messages")) for (JsonNode c : m.path("content")) {
            if (!"tool_result".equals(c.path("type").asString(""))) continue;
            JsonNode content = c.path("content"), r = JSON.readTree(content.isArray() ? content.get(0).path("text").asString() : content.asString());
            boolean style = r.path("tool").asString().equals("styles");
            assertThat(r.path("rows")).as(r.path("tool").asString()).isNotEmpty();
            for (JsonNode row : r.path("rows")) assertThat(row.propertyNames()).isSubsetOf(style ? STYLE : CALC);
            if (!style) assertThat(r.path("summary").propertyNames()).isSubsetOf(CALC);
            seen++;
        }
        assertThat(seen).isPositive();
        assertThat(vendor.headers).doesNotContain("cookie", "referer", "x-forwarded-for");
    }
}
