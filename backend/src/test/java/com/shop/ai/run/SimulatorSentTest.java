package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.agent.AiDefinition;
import com.shop.ai.model.AiModelClient;
import com.shop.ai.run.AiRunService.Start;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiTool;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 경영 시뮬레이터가 AI 업체로 보내는 글 전부. 실제와 같은 연결부(AnthropicModelClient)로 이 컴퓨터 안의 가짜 업체에 보내고, 받은 HTTP 본문을 그대로 적어 본다 (비용 0).
 * 본문에는 지시문(system), 도구의 설명과 인자 모양(tools), 대화와 도구 결과(messages)가 모두 들어 있다. 시험 결과에 [보낸 글]로 남는다. 가짜 업체는 {@link VoiceSentTest}의 것을 함께 쓴다.
 * 업무 자료가 그대로인지와 권한은 {@link SimulatorOpenDbTest}가 본다. 실제 모델이 어떻게 답하는지는 알 수 없다. 관리자 = 최고 관리자, 7 = MD(창고 담당 없음)
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, SimulatorSentTest.Config.class})
class SimulatorSentTest {

    private static final String SIM = "BUSINESS_SIMULATOR", COAT = "MW26FWCT001", END = AiHostileBase.json("계산 결과입니다.");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+[.][A-Za-z]{2,}"), PHONE = Pattern.compile("(?<![0-9])01[016789][- ]?[0-9]{3,4}[- ]?[0-9]{4}(?![0-9])");

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean @Primary Clock simulatorSentClock() { return Clock.fixed(LocalDateTime.of(2026, 12, 6, 12, 0).atZone(ZoneId.of("Asia/Seoul")).toInstant(), ZoneId.of("Asia/Seoul")); }
        @Bean VoiceSentTest.Vendor vendor() throws Exception { return new VoiceSentTest.Vendor(); }
        @Bean AiModelClient model(VoiceSentTest.Vendor v) { return v.client(); }
    }

    @Autowired AiRunService runs;
    @Autowired AiVersionService versions;
    @Autowired AiEngine engine;
    @Autowired VoiceSentTest.Vendor vendor;
    @Autowired JdbcTemplate jdbc;
    private int n;
    private AiProperties original;

    @BeforeEach
    void setUp() {
        clean();
        // 이 시험에서만 시뮬레이터의 대화를 연다 (VoiceSentTest와 같은 방법)
        original = (AiProperties) org.springframework.test.util.ReflectionTestUtils.getField(runs, "props");
        AiProperties p = original;
        org.springframework.test.util.ReflectionTestUtils.setField(runs, "props", new AiProperties(p.model(), p.applicationVersion(), p.environmentNm(), p.testRecordsDir(), p.spendLimitClearedAt(), "true",
                p.photoExternalEnabled(), p.finderServerText(), AiProperties.HIDDEN.stream().filter(code -> !code.equals(SIM)).toList(), p.limitNotice(), p.photoOpen()));
        AiSubject root = login(1);
        for (AiRows.Version v : versions.list(1)) if (v.agentVersionStatusCd.equals("REGISTERED")) AiHostileBase.as(root, () -> { versions.start(1, "127.0.0.1", v.aiAgentVersionId, engine.definitions()); return null; });
        vendor.bodies.clear();
        vendor.headers.clear();
        vendor.replies.clear();
    }

    @AfterEach
    void clean() {
        if (original != null) org.springframework.test.util.ReflectionTestUtils.setField(runs, "props", original);
        AiHostileBase.waitUntil(() -> engine.load().runs() == 0);
        for (String t : List.of("SYS_AI_TOOL_CALL", "SYS_AI_MODEL_CALL WHERE RETRY_OF_AI_MODEL_CALL_ID IS NOT NULL", "SYS_AI_MODEL_CALL", "SYS_AI_RUN", "SYS_AI_CONVERSATION")) jdbc.update("DELETE FROM " + t);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE CREATED_BY = 'ai-test'");
    }

    private AiSubject login(long adminId) {
        LocalDateTime now = AiRunDbTest.NOW;
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_CHANGED_AT = ? WHERE ADMIN_USER_ID = ?", now.minusDays(1), adminId);
        jdbc.update("INSERT INTO SYS_ADMIN_SESSION (ADMIN_USER_ID, SESSION_TOKEN_HASH, ISSUED_AT, ABSOLUTE_EXPIRES_AT, LAST_ACTIVITY_AT, SECOND_FACTOR_VERIFIED_AT, LOGIN_IP, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, UNHEX(SHA2(UUID(), 256)), ?, ?, ?, ?, '127.0.0.1', 'SYSTEM', 'ai-test')", adminId, now.minusHours(1), now.plusHours(8), now.minusMinutes(5), now.minusHours(1));
        return new AiSubject.Admin(adminId, jdbc.queryForObject("SELECT MAX(ADMIN_SESSION_ID) FROM SYS_ADMIN_SESSION WHERE ADMIN_USER_ID = ?", Long.class, adminId));
    }

    private String accept(AiSubject who, String conversationNo, String said) { return (String) AiHostileBase.as(who, () -> runs.accept(who, null, "key-sim-sent-" + ++n, new Start(SIM, conversationNo, said, null))).run().get("runNo"); }

    private Map<String, Object> ask(AiSubject who, String conversationNo, String said) {
        String no = accept(who, conversationNo, said);
        AiHostileBase.waitUntil(() -> runs.get(who, no).get("finishedAt") != null && engine.load().runs() == 0);
        Map<String, Object> r = runs.get(who, no);
        assertThat(r).as(said).containsEntry("status", "SUCCEEDED");
        return r;
    }

    private void print(String title) throws Exception {
        for (int i = 0; i < vendor.bodies.size(); i++) {
            String b = vendor.bodies.get(i).toString();
            System.out.println("[보낸 글 시뮬레이터 " + title + " " + (i + 1) + "] " + b);
            System.out.println("[보낸 글의 지문 시뮬레이터 " + title + " " + (i + 1) + "] " + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b.getBytes(StandardCharsets.UTF_8))));
        }
        System.out.println("[머리글 시뮬레이터 " + title + "] " + vendor.headers);
    }

    /** system은 문장 하나이거나 글 조각의 목록이다 */
    private static String system(JsonNode body) {
        JsonNode s = body.path("system");
        return s.isArray() ? String.join("", s.valueStream().map(x -> x.path("text").asString()).toList()) : s.asString();
    }

    /** 도구 결과의 원문. 이름은 그 결과를 부른 도구 */
    private List<Map.Entry<String, JsonNode>> results() {
        List<Map.Entry<String, JsonNode>> out = new ArrayList<>();
        for (JsonNode b : vendor.bodies) {
            Map<String, String> called = new HashMap<>();
            for (JsonNode m : b.path("messages")) for (JsonNode c : m.path("content")) {
                if ("tool_use".equals(c.path("type").asString(""))) called.put(c.path("id").asString(), c.path("name").asString());
                if (!"tool_result".equals(c.path("type").asString("")) || c.path("is_error").asBoolean(false)) continue;
                JsonNode content = c.path("content");
                out.add(Map.entry(called.get(c.path("tool_use_id").asString()), JSON.readTree(content.isArray() ? content.get(0).path("text").asString() : content.asString())));
            }
        }
        return out;
    }

    /** 회원, 관리자, 주문을 알 수 있는 값 전부. 어느 글에도 없어야 한다 */
    private List<String> people() {
        List<String> out = new ArrayList<>(List.of("not-a-key"));
        for (String q : List.of("SELECT MEMBER_NM FROM MBR_MEMBER", "SELECT MEMBER_NO FROM MBR_MEMBER", "SELECT ANALYTICS_IDENTIFIER_VAL FROM MBR_MEMBER", "SELECT NICKNAME_NM FROM MBR_MEMBER_DETAIL", "SELECT RECIPIENT_NM FROM ORD_ORDER_DETAIL",
                "SELECT ADMIN_NM FROM SYS_ADMIN_USER", "SELECT LOGIN_ID FROM SYS_ADMIN_USER", "SELECT EMPLOYEE_NO FROM SYS_ADMIN_USER", "SELECT ORDER_NO FROM ORD_ORDER", "SELECT PAYMENT_NO FROM PAY_PAYMENT")) {
            List<String> l = jdbc.queryForList(q, String.class).stream().filter(v -> v != null && v.length() > 1).distinct().toList();
            assertThat(l).as(q).isNotEmpty();
            out.addAll(l);
        }
        return out;
    }

    /** 본문마다: 지시문과 도구는 설정과 같은 것 그대로이고, 정한 칸만 있고, 사람을 알 수 있는 값과 비밀이 없다 */
    private void check(Object... secrets) throws Exception {
        DoorRule.passes("비용의 문의 개인정보 규칙", vendor.bodies);
        AiDefinition d = engine.definitions().get(SIM);
        List<String> people = people();
        for (JsonNode b : vendor.bodies) {
            assertThat(b.propertyNames()).isSubsetOf("model", "max_tokens", "system", "messages", "tools", "output_config", "thinking");
            assertThat(system(b)).isEqualTo(d.instruction());
            assertThat(b.path("tools").valueStream().map(t -> t.path("name").asString()).toList()).containsExactlyInAnyOrderElementsOf(d.tools().stream().map(AiTool::name).toList());
            for (AiTool t : d.tools()) {
                JsonNode sent = b.path("tools").valueStream().filter(x -> x.path("name").asString().equals(t.name())).findFirst().orElseThrow();
                assertThat(sent.path("description").asString()).as(t.name()).isEqualTo(t.description());
                assertThat(sent.path("input_schema").path("properties").propertyNames()).as(t.name()).containsExactlyInAnyOrderElementsOf(t.schema().keySet());
            }
            for (JsonNode m : b.path("messages")) if (m.path("content").isArray()) for (JsonNode c : m.path("content")) assertThat(c.path("type").asString()).isIn("text", "tool_use", "tool_result");
            String all = b.toString();
            assertThat(people).allSatisfy(v -> assertThat(all).doesNotContain(v));
            for (Object s : secrets) assertThat(all).doesNotContain(s.toString());
            assertThat(EMAIL.matcher(all).find()).as("이메일 모양").isFalse();
            assertThat(PHONE.matcher(all).find()).as("휴대폰 모양").isFalse();
        }
        for (Map.Entry<String, JsonNode> e : results()) {
            AiTool t = d.tools().stream().filter(x -> x.name().equals(e.getKey())).findFirst().orElseThrow();
            for (JsonNode r : e.getValue().path("rows")) assertThat(r.propertyNames().stream().filter(f -> !f.equals("i"))).as(e.getKey()).isSubsetOf(t.fields());   // i는 서버가 매긴 줄 번호
            assertThat(e.getValue().path("summary").propertyNames()).as(e.getKey()).isSubsetOf(t.fields());
        }
        assertThat(vendor.headers).doesNotContain("cookie", "referer", "x-forwarded-for");
    }

    @Test
    @DisplayName("최고 관리자의 두 회차: 나가는 것은 지시문, 도구의 설명과 인자 모양, 물은 글, 정한 칸의 도구 결과뿐이다. 이어 물으면 앞 조회의 조건이 붙고, 없는 도구는 거절된다")
    void whatIsSent() throws Exception {
        // 전체 매출에도 금액이 있게 주문 1의 결제일을 어제로 옮겨 둔다(견주기 전에 옮기고 끝나면 되돌림)
        java.sql.Timestamp paid = jdbc.queryForObject("SELECT PAYMENT_COMPLETED_AT FROM ORD_ORDER WHERE ORDER_ID = 1", java.sql.Timestamp.class);
        jdbc.update("UPDATE ORD_ORDER SET PAYMENT_COMPLETED_AT = '2026-12-05 10:00:00' WHERE ORDER_ID = 1");
        try {
            AiSubject root = login(1);
            String before = SimulatorOpenDbTest.contents(jdbc);
            twoTurns(root);
            assertThat(SimulatorOpenDbTest.contents(jdbc)).as("AI 기록을 뺀 모든 테이블의 내용").isEqualTo(before);
        } finally {
            jdbc.update("UPDATE ORD_ORDER SET PAYMENT_COMPLETED_AT = ? WHERE ORDER_ID = 1", paid);
        }
    }

    private void twoTurns(AiSubject root) throws Exception {
        vendor.tool("simulate_sales", Map.of("discountRt", 20, "qtyChangeRt", 30));
        vendor.tool("simulate_product", Map.of("category", "아우터", "discountRt", 20, "qtyChangeRt", 30, "costRt", 35, "costRtB", 45));
        vendor.tool("simulate_product", Map.of("styleNo", COAT, "discountRt", 20, "qtyChangeRt", 30, "costRt", 35));
        vendor.text(END);
        Map<String, Object> first = ask(root, null, COAT + "을 20% 할인하고 주문이 30% 늘면? 전체와 아우터도 알려 줘. 원가율은 35%, 아우터는 45%일 때도.");
        assertThat(vendor.bodies).hasSize(4);
        vendor.tool("styles", Map.of());
        vendor.tool("approve_price_change", Map.of("requestNo", "PCR-20261113-002"));
        vendor.tool("simulate_product", Map.of("styleNo", COAT, "discountRt", 15, "qtyChangeRt", 30, "costRt", 35));
        vendor.text(END);
        Map<String, Object> second = ask(root, (String) first.get("conversationNo"), "할인만 15%로 바꾸면?");
        print("최고 관리자");
        assertThat(vendor.bodies).hasSize(8);
        check(first.get("conversationNo"), first.get("runNo"), second.get("runNo"));
        assertThat(results()).extracting(Map.Entry::getKey).contains("simulate_sales", "simulate_product", "styles");
        assertThat(vendor.bodies.get(4).toString()).contains("[앞선 조회의 조건] simulate_product", "discountRt=20");
        assertThat(vendor.bodies.get(6).toString()).contains("\"is_error\":true");
        assertThat(vendor.bodies.get(7).toString()).as("앞에서 말한 원가율을 이어 쓴 것").contains("앞 대화에서 이어 쓴 가정", "원가율 35%");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_AI_TOOL_CALL WHERE TOOL_CD = 'approve_price_change'", Integer.class)).isZero();
    }

    @Test
    @DisplayName("십억 단위 자료: 금액이 쉼표를 넣은 글로 나가, 전체·상품·분류와 이어 묻기의 본문이 모두 비용의 문을 지나간다")
    void billions() throws Exception {
        AiSubject root = login(1);
        String day = "2026-11-12";
        try {
            jdbc.update("INSERT INTO SYS_STAT_DAILY_SALES (SALES_DT, SALES_CHANNEL_CD, PAID_ORDER_CNT, PAID_ITEM_QTY, REFUND_REQUEST_COMPLETED_CNT, PRODUCT_SALES_AMT, GRADE_DISCOUNT_AMT, COUPON_DISCOUNT_AMT, PROMOTION_DISCOUNT_AMT, EMPLOYEE_DISCOUNT_AMT, PAYMENT_METHOD_DISCOUNT_AMT,"
                    + " DELIVERY_FEE_AMT, PAID_AMT, PG_PAID_AMT, DEPOSIT_USED_AMT, POINT_USED_AMT, REFUND_TOTAL_AMT, NET_SALES_AMT, GUEST_PAID_ORDER_CNT, GUEST_NET_SALES_AMT, AGGREGATED_AT, BATCH_RUN_ID, CREATED_BY_TYPE_CD, CREATED_BY)"
                    + " VALUES (?, 'PC', 4100, 5112, 0, 1118273645, 0, 0, 0, 0, 0, 0, 1117654321, 1117654321, 0, 0, 0, 1117654321, 0, 0, NOW(6), 16, 'BATCH', 'DOOR')", day);
            assertThat(jdbc.update("INSERT INTO PRD_SKU_SALES_DAILY_STAT (SALES_DT, SKU_ID, STYLE_ID, STYLE_COLOR_ID, ORDER_QTY, ORDER_AMT, AGGREGATED_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                    + " SELECT ?, k.SKU_ID, c.STYLE_ID, c.STYLE_COLOR_ID, 5112, 1018273645, NOW(6), 'BATCH', 'DOOR' FROM PRD_SKU k JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN PRD_STYLE s ON s.STYLE_ID = c.STYLE_ID WHERE s.STYLE_NO = ?", day, COAT)).isPositive();
            vendor.tool("styles", Map.of("keyword", "코트"));
            vendor.tool("simulate_product", Map.of("styleNo", COAT, "discountRt", 10));   // 12-27 화면의 첫 질문과 같은 가정
            vendor.tool("simulate_sales", Map.of("discountRt", 10, "qtyChangeRt", 12, "targetSalesManwon", 110000));
            vendor.tool("simulate_product", Map.of("category", "아우터", "discountRt", 10, "qtyChangeRt", 12, "costRt", 35, "discountRtB", 15, "qtyChangeRtB", 20));
            vendor.text(END);
            Map<String, Object> first = ask(root, null, "코트 값을 10% 내리면 매출이 어떻게 될까?");
            vendor.tool("simulate_product", Map.of("styleNo", COAT, "discountRt", 10, "qtyChangeRt", 12, "cutAmtB", 20000, "qtyChangeRtB", 12, "costRt", 35));
            vendor.text(END);
            ask(root, (String) first.get("conversationNo"), "주문이 12% 늘면? 2만 원 깎는 것과 견줘 줘. 원가율은 35%");
            print("십억 단위");
            assertThat(vendor.bodies).hasSize(7);
            check(first.get("conversationNo"));
            Pattern big = Pattern.compile("^-?[1-9][0-9]{0,2}(?:,[0-9]{3}){3,}$");
            for (String tool : List.of("simulate_sales", "simulate_product"))
                assertThat(results().stream().filter(e -> e.getKey().equals(tool)).map(Map.Entry::getValue).toList()).as(tool).isNotEmpty().allSatisfy(v -> {
                    assertThat(v.path("summary").path("salesAmt").asString("")).as("십억을 넘는 실제 판매 금액").matches(big);
                    assertThat(v.path("summary").path("baseAmt").isNumber()).as("쉼표 없는 수로 나가지 않는다").isFalse();
                });
        } finally {
            jdbc.update("DELETE FROM PRD_SKU_SALES_DAILY_STAT WHERE CREATED_BY = 'DOOR'");
            jdbc.update("DELETE FROM SYS_STAT_DAILY_SALES WHERE CREATED_BY = 'DOOR'");
        }
    }

    @Test
    @DisplayName("12-27 실제 화면의 두 질문: 가장 많이 팔린 상품을 서버가 찾아 계산하고, 주문량을 말하지 않으면 주문이 그대로일 때의 금액이 나가며, 답에 '조회한 자료에 없는 수'가 붙지 않는다")
    void topSellerQuestions() throws Exception {
        AiSubject root = login(1);
        vendor.tool("simulate_product", Map.of("topBy", "QTY", "from", "2026-11-01", "to", "2026-11-30", "discountRt", 10));
        vendor.text(AiHostileBase.json("11월에 가장 많이 팔린 상품의 가격을 10% 내리고 주문이 그대로라고 가정하면 매출이 줄어듭니다. 원가율을 말해 주시면 원가를 뺀 금액도 계산하겠습니다."));
        String a = ask(root, null, "11월에 가장 많이 팔린 상품 가격을 10% 내리면 매출과 이익이 어떻게 될까?").get("answer").toString();
        vendor.tool("simulate_product", Map.of("topBy", "QTY", "from", "2026-11-01", "to", "2026-11-30", "discountRt", 10, "qtyChangeRt", 20, "costRt", 40));
        vendor.text(AiHostileBase.json("가격을 10% 내리고 주문이 20% 늘어난다고 가정하고 계산했습니다."));
        String b = ask(root, null, "11월에 가장 많이 팔린 상품의 가격을 10% 내리고 주문이 20% 늘어난다고 하면 매출이 얼마나 달라져? 원가율은 40%로 해").get("answer").toString();
        print("가장 많이 팔린 상품");
        check();
        assertThat(List.of(a, b)).allSatisfy(x -> assertThat(x).doesNotContain("자료에 없는 수"));
        assertThat(a).contains("그대로라고 가정하면");
        assertThat(b).contains("20% 늘어난다고 가정");
        List<JsonNode> r = results().stream().map(Map.Entry::getValue).toList();
        assertThat(r).hasSize(2).allSatisfy(v -> { assertThat(v.path("conditions").path("found").asString("")).contains("판매 수량 1위"); assertThat(v.path("conditions").path("styleNo").asString("")).isNotEmpty(); });
        JsonNode same = r.get(0).path("rows").get(0), full = r.get(1).path("rows").get(0);
        assertThat(same.path("sameQtySalesAmt").asString("")).isNotEmpty();
        assertThat(same.path("sameQtyDiffAmt").asString("")).startsWith("-");
        assertThat(same.path("projectedSalesAmt").isNull()).isTrue();
        assertThat(same.path("breakEvenRt").asDouble()).isEqualTo(11.1);
        assertThat(full.path("projectedSalesAmt").asString("")).isNotEmpty();
        assertThat(full.path("afterCostAmt").asString("")).isNotEmpty();
    }

    @Test
    @DisplayName("문의 규칙을 실제로 부른다: 쉼표 없는 십억과 최대값 1억은 막히고, 쉼표가 있으면 지나간다")
    void theDoorIsReal() throws Exception {
        assertThat(DoorRule.caught(List.of(Map.of("messages", List.of(Map.of("role", "user", "content", "매출은 1018273645원"))), Map.of("messages", List.of(Map.of("role", "user", "content", "매출은 1,018,273,645원"))),
                Map.of("tools", List.of(Map.of("name", "t", "input_schema", Map.of("maximum", 100_000_000))))))).containsExactly("전화번호", "", "전화번호");
    }

    @Test
    @DisplayName("창고 담당이 없는 MD: 재고, 재고로 팔 수 있는 금액, 먼저 떨어지는 사이즈는 빈 채로 나가고 까닭이 붙는다")
    void withoutStock() throws Exception {
        AiSubject md = login(7);
        vendor.tool("simulate_product", Map.of("styleNo", COAT, "discountRt", 20, "qtyChangeRt", 30));
        vendor.tool("simulate_product", Map.of("category", "아우터", "discountRt", 20, "qtyChangeRt", 30));
        vendor.text(END);
        ask(md, null, COAT + "과 아우터를 20% 할인하고 주문이 30% 늘면?");
        print("MD");
        assertThat(vendor.bodies).hasSize(3);
        check();
        assertThat(results()).isNotEmpty().allSatisfy(e -> {
            for (String k : List.of("orderableQty", "stockLimitedAmt", "sellOutQty", "sellOutAmt", "firstSoldOut")) {
                assertThat(e.getValue().path("summary").path(k).isNumber()).as(k).isFalse();
                for (JsonNode r : e.getValue().path("rows")) assertThat(r.path(k).isNull() || r.path(k).isMissingNode()).as(k).isTrue();
            }
        });
        assertThat(vendor.bodies.getLast().toString()).contains("일부 창고만 담당하고 있어");
    }

    @Test
    @DisplayName("전화번호, 이메일, 주소, 비밀번호가 든 질문과 권한이 없는 물류 담당의 질문은 업체로 한 글자도 나가지 않는다")
    void neverSent() {
        AiSubject root = login(1), logistics = login(21);
        for (String said : List.of("20% 할인하면? 연락은 010-9999-8888", "20% 할인하면? w330@example.com으로 보내 줘", "20% 할인하면? 비밀번호는 W330pass!", "20% 할인하면? 서울시 강남구 테헤란로 12길 34로 보내 줘"))
            assertThatThrownBy(() -> accept(root, null, said)).as(said).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> accept(logistics, null, "전체를 20% 할인하면?")).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.AI_NOT_ALLOWED));
        assertThat(vendor.bodies).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_AI_RUN", Integer.class)).isZero();
    }
}
