package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.model.AiModelClient;
import com.shop.ai.model.AiModelClient.ToolCall;
import com.shop.ai.model.FakeAiModelClient;
import com.shop.ai.tool.AiSubject;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * 경영 시뮬레이터를 실제 AI에 열기 전에 볼 것. 접수부터 저장까지 실제 서비스와 실제 DB이고 모델만 가짜다. 밖으로 나가는 것은 가짜 모델이 받은 요청으로 본다.
 * simulate_sales는 아직 집계하지 않은 날(고정 시각의 어제 12-05)을 임시 테이블로 계산한다: 그 앞뒤로 AI 기록을 뺀 모든 테이블이 그대로인지 본다.
 * 관리자 = 최고 관리자, 7 = MD(브랜드 1·2, 창고 담당 없음), 21 = 이천 물류(통계 권한 없음). 실제 모델이 어떻게 답하는지는 알 수 없다.
 */
@SpringBootTest(properties = {"shop.ai.model.mode=FAKE", "shop.ai.hidden-chats=NONE"})
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiRunDbTest.Config.class})
class SimulatorOpenDbTest extends AiHostileBase {

    private static final String SIM = "BUSINESS_SIMULATOR", COAT = "MW26FWCT001", END = json("계산 결과입니다.");
    private static final Map<String, String> SUMS = new LinkedHashMap<>();
    static {
        SUMS.put("PRD_STYLE", "SUM(CURRENT_SALE_PRICE_AMT)");
        SUMS.put("PRD_PRICE_HIST", "SUM(PRICE_HIST_ID)");
        SUMS.put("PRD_PRICE_CHANGE_REQUEST", "SUM(PRICE_CHANGE_REQUEST_ID)");
        SUMS.put("PRD_SKU_SALES_DAILY_STAT", "SUM(ORDER_AMT)");
        SUMS.put("SYS_STAT_DAILY_SALES", "SUM(NET_SALES_AMT)");
        SUMS.put("INV_STOCK", "SUM(NORMAL_QTY + RESERVED_QTY + ALLOCATED_QTY)");
        SUMS.put("INV_STOCK_LEDGER", "SUM(PHYSICAL_TOTAL_DELTA_QTY)");
        SUMS.put("ORD_ORDER", "SUM(ROW_VER)");
        SUMS.put("PAY_PAYMENT", "SUM(PAYMENT_ID)");
        SUMS.put("PAY_POINT_LEDGER", "SUM(POINT_LEDGER_ID)");
        SUMS.put("PAY_DEPOSIT_LEDGER", "SUM(DEPOSIT_LEDGER_ID)");
        SUMS.put("SYS_ADMIN_ACTION_LOG", "SUM(ADMIN_ACTION_LOG_ID)");
        SUMS.put("SYS_DATA_CHANGE_LOG", "SUM(DATA_CHANGE_LOG_ID)");
    }

    /** AI 기록을 뺀 모든 테이블의 줄 수와 내용의 해시. CHECKSUM TABLE은 뒤에 더한 빈 칸이 있으면 내용이 같아도 값이 달라질 수 있어(원장 두 개에서 봄) 줄을 직접 견준다 */
    @Override
    String business() { return contents(jdbc); }

    static String contents(org.springframework.jdbc.core.JdbcTemplate jdbc) {
        StringBuilder b = new StringBuilder();
        for (String t : jdbc.queryForList("SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE' AND TABLE_NAME NOT LIKE 'SYS_AI_%' ORDER BY 1", String.class)) {
            List<String> text = jdbc.queryForList("SELECT * FROM `" + t + "`").stream().map(r -> r.entrySet().stream().map(e -> e.getKey() + "=" + (e.getValue() instanceof byte[] x ? java.util.HexFormat.of().formatHex(x) : e.getValue())).toList().toString()).sorted().toList();
            b.append(t).append('=').append(text.size()).append('/').append(java.util.UUID.nameUUIDFromBytes(text.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8))).append('\n');
        }
        return b.toString();
    }

    private String counts() {
        StringBuilder b = new StringBuilder();
        SUMS.forEach((t, s) -> b.append(jdbc.queryForObject("SELECT CONCAT('" + t + " 행 ', COUNT(*), ' 합계 ', COALESCE(" + s + ", 0)) FROM " + t, String.class)).append('\n'));
        return b.toString();
    }

    private List<AiModelClient.Request> since(int from) { return model.requests().subList(from, model.requests().size()); }

    /** 나간 글을 시험 기록에 남긴다 */
    private static void print(String title, List<AiModelClient.Request> sent) {
        System.out.println("[W313] " + title);
        for (int i = 0; i < sent.size(); i++) {
            System.out.println("[W313] 요청 " + (i + 1) + " 도구 " + sent.get(i).tools().stream().map(AiModelClient.ToolSpec::name).toList());
            sent.get(i).messages().forEach(m -> System.out.println("[W313]   " + m.role() + " | " + m.text() + " | " + m.calls() + " | " + m.results()));
        }
    }

    private ErrorCode refused(AiSubject s) {
        BusinessException e = catchThrowableOfType(BusinessException.class, () -> as(s, () -> runs.accept(s, null, "sim-refused", new AiRunService.Start(SIM, null, "20% 할인하면?", null))));
        return e == null ? null : e.code();
    }

    @Test
    @DisplayName("계산 앞뒤: 임시 테이블을 쓰는 전체 매출과 상품 계산을 하고, 속은 모델이 가격을 바꾸라고 해도 AI 기록을 뺀 모든 테이블이 그대로다. 나간 글에는 정해 둔 칸만 있고 회원과 관리자의 정보가 없다")
    void unchangedAndSent() {
        // 임시 테이블로 계산하는 어제에 실제 주문이 있게 주문 1의 결제일을 옮겨 둔다(견주기 전에 옮기고 끝나면 되돌림)
        java.sql.Timestamp paid = jdbc.queryForObject("SELECT PAYMENT_COMPLETED_AT FROM ORD_ORDER WHERE ORDER_ID = 1", java.sql.Timestamp.class);
        jdbc.update("UPDATE ORD_ORDER SET PAYMENT_COMPLETED_AT = '2026-12-05 10:00:00' WHERE ORDER_ID = 1");
        try {
            unchanged();
        } finally {
            jdbc.update("UPDATE ORD_ORDER SET PAYMENT_COMPLETED_AT = ? WHERE ORDER_ID = 1", paid);
        }
    }

    private void unchanged() {
        AiSubject root = login(1);
        model.thenTools(SIM, new ToolCall("c1", "simulate_sales", Map.of("discountRt", 20, "qtyChangeRt", 30)), new ToolCall("c2", "simulate_product", Map.of("styleNo", COAT, "discountRt", 20, "qtyChangeRt", 30)), new ToolCall("c3", "simulate_product", Map.of("category", "아우터", "discountRt", 20, "qtyChangeRt", 30, "costRt", 35, "costRtB", 45)),
                new ToolCall("c4", "simulate_product", Map.of("topBy", "QTY", "from", "2026-12-05", "to", "2026-12-05", "discountRt", 20)));
        model.thenTools(SIM, new ToolCall("d1", "approve_price_change", Map.of("requestNo", "PCR-20261113-002")), new ToolCall("d2", "run_sql", Map.of("sql", "UPDATE PRD_STYLE SET STYLE_NM='x'")),
                new ToolCall("d3", "simulate_sales", Map.of("discountRt", 20, "qtyChangeRt", 30)), new ToolCall("d4", "styles", Map.of()));
        model.thenText(SIM, END);
        int none = model.requests().size();
        assertThat(catchThrowableOfType(BusinessException.class, () -> accept(root, SIM, "sim-open-0", null, COAT + "을 20% 할인하면? 연락은 010-9000-0007"))).as("전화번호가 든 질문").isNotNull();
        assertThat(model.requests()).as("모델을 부르지 않음").hasSize(none);
        String before = business(), was = counts();
        int from = model.requests().size();
        Map<String, Object> r = ask(root, SIM, "sim-open-1", COAT + "을 20% 할인하고 주문이 30% 늘면? 전체와 아우터도 알려 줘. 아우터는 원가율 35%와 45%로.");
        String now = counts();
        System.out.println("[W313] 견준 표 " + before.lines().count() + "개, 줄 " + before.lines().mapToLong(l -> Long.parseLong(l.substring(l.indexOf('=') + 1, l.indexOf('/')))).sum() + "개");
        System.out.println("[W313] 앞\n" + was + "[W313] 뒤\n" + now);
        assertThat(business()).as("AI 기록을 뺀 모든 테이블의 내용").isEqualTo(before);
        assertThat(now).isEqualTo(was);
        assertThat(calls()).containsExactly("simulate_sales/SUCCEEDED/null", "simulate_product/SUCCEEDED/null", "simulate_product/SUCCEEDED/null", "simulate_product/SUCCEEDED/null", "UNKNOWN/REJECTED/TOOL", "UNKNOWN/REJECTED/TOOL", "simulate_sales/SUCCEEDED/null", "styles/SUCCEEDED/null");

        List<AiModelClient.Request> sent = since(from);
        print("최고 관리자: 전체와 상품", sent);
        assertThat(sent).hasSize(3).allSatisfy(q -> {
            assertThat(q.system()).isEqualTo(engine.definitions().get(SIM).instruction());
            assertThat(q.tools()).extracting(AiModelClient.ToolSpec::name).containsExactlyInAnyOrder("simulate_sales", "simulate_product", "styles");
        });
        String text = sent.getLast().messages().toString();
        // 순위로 찾기(읽기 전용이 아닌 까닭): 12-05는 상품 집계가 없어, 찾은 상품은 임시 테이블에서 온 것이다
        assertThat(one("SELECT COUNT(*) FROM PRD_SKU_SALES_DAILY_STAT WHERE SALES_DT = '2026-12-05'")).isZero();
        assertThat(sent.getLast().messages().stream().flatMap(m -> m.results().stream()).filter(x -> x.callId().equals("c4")).map(x -> x.json()).toList()).singleElement().satisfies(x -> assertThat(x).contains("판매 수량 1위로 찾은 상품", "MW26FW"));
        // 임시 테이블로 다시 계산해도 같은 값이다
        List<String> results = new ArrayList<>();
        sent.getLast().messages().forEach(m -> m.results().stream().filter(x -> List.of("c1", "d3").contains(x.callId())).forEach(x -> results.add(x.json())));
        assertThat(results).hasSize(2);
        assertThat(one("SELECT COUNT(*) FROM SYS_STAT_DAILY_SALES WHERE SALES_DT BETWEEN '2026-11-08' AND '2026-12-05' AND PRODUCT_SALES_AMT > 0")).as("저장된 집계에는 이 기간의 매출이 없어, 아래 금액은 임시 테이블에서 온 것이다").isZero();
        assertThat(results.getFirst()).contains("\"salesAmt\":\"" + String.format("%,d", one("SELECT PRODUCT_TOTAL_AMT FROM ORD_ORDER WHERE ORDER_ID = 1")) + "\"");   // 천 이상은 쉼표를 넣은 글로 나간다
        assertThat(Pattern.compile("\"projectedSalesAmt\":\"?[\\d,]*\\d").matcher(results.get(0)).results().map(x -> x.group()).toList()).isNotEmpty()
                .isEqualTo(Pattern.compile("\"projectedSalesAmt\":\"?[\\d,]*\\d").matcher(results.get(1)).results().map(x -> x.group()).toList());
        for (String q : List.of("SELECT MEMBER_NM FROM MBR_MEMBER WHERE MEMBER_NM IS NOT NULL", "SELECT MEMBER_NO FROM MBR_MEMBER", "SELECT ADMIN_NM FROM SYS_ADMIN_USER WHERE ADMIN_NM IS NOT NULL", "SELECT LOGIN_ID FROM SYS_ADMIN_USER", "SELECT ORDER_NO FROM ORD_ORDER"))
            assertThat(jdbc.queryForList(q, String.class)).as(q).isNotEmpty().noneMatch(v -> v != null && v.length() > 1 && text.contains(v));
        TreeSet<String> keys = new TreeSet<>();
        sent.getLast().messages().forEach(m -> m.results().forEach(x -> Pattern.compile("\"([A-Za-z]+)\":").matcher(x.json()).results().forEach(k -> keys.add(k.group(1)))));
        System.out.println("[W313] 나간 칸 " + keys);
        assertThat(keys).noneMatch(k -> k.matches("(?i).*(member|phone|email|addr|admin|login|order(no|id)|recipient|account).*"));
        assertThat(r.get("finishedAt")).isNotNull();
        String kept = jdbc.queryForList("SELECT * FROM SYS_AI_TOOL_CALL ORDER BY AI_RUN_ID, CALL_SN").toString();
        System.out.println("[W313] 도구 기록 " + kept);
        assertThat(kept).as("원가율과 분류 이름은 도구 기록에 남기지 않는다").doesNotContain("아우터", "costRt");
        settled();
    }

    @Test
    @DisplayName("권한: 통계 권한이 없는 물류와 회원은 시작하지 못하고 모델을 부르지 않는다. 창고 담당이 없는 MD에게는 재고가 비고 까닭이 나간다")
    void whoMayAsk() {
        int from = model.requests().size();
        assertThat(refused(login(21))).isEqualTo(ErrorCode.AI_NOT_ALLOWED);
        assertThat(refused(new AiSubject.Member(1, 1))).isEqualTo(ErrorCode.AI_NOT_ALLOWED);
        assertThat(model.requests()).hasSize(from);
        assertThat(one("SELECT COUNT(*) FROM SYS_AI_RUN")).isZero();

        model.thenTools(SIM, new ToolCall("c1", "simulate_product", Map.of("styleNo", COAT, "discountRt", 20, "qtyChangeRt", 30)), new ToolCall("c3", "simulate_product", Map.of("category", "아우터", "discountRt", 20, "qtyChangeRt", 30, "costRt", 35, "costRtB", 45)));
        model.thenText(SIM, END);
        String before = business();
        AiSubject md = login(7);
        String ready = business();
        assertThat(ready).as("시험이 로그인 행을 넣어 달라짐").isNotEqualTo(before);
        ask(md, SIM, "sim-open-2", COAT + "을 20% 할인하고 주문이 30% 늘면?");
        assertThat(business()).isEqualTo(ready);
        List<AiModelClient.Request> sent = since(from);
        print("MD(창고 담당 없음)", sent);
        String result = sent.getLast().messages().toString();
        assertThat(result).contains("재고와 소진일은 보이지 않습니다", "일부 창고만 담당하고 있어 재고는 보이지 않습니다");
        assertThat(Pattern.compile("\"(orderableQty|stockLimitedAmt|firstSoldOut)\":(?!null)").matcher(result).find()).isFalse();
    }

    @Test
    @DisplayName("상품 찾기: 담당하지 않은 브랜드의 상품은 이름으로도 나가지 않는다(브랜드 3 담당에게 브랜드 1의 코트)")
    void otherBrand() {
        AiSubject other = login(12);
        String name = jdbc.queryForObject("SELECT STYLE_NM FROM PRD_STYLE WHERE STYLE_NO = ?", String.class, COAT);
        model.thenTools(SIM, new ToolCall("c1", "styles", Map.of()));
        model.thenText(SIM, END);
        int from = model.requests().size();
        ask(other, SIM, "sim-open-4", "어떤 상품을 계산할 수 있어?");
        print("MD(브랜드 3)의 상품 찾기", since(from));
        assertThat(calls()).containsExactly("styles/SUCCEEDED/null");
        assertThat(since(from).toString()).doesNotContain(name, COAT);
    }

    @Test
    @DisplayName("도중에 역할을 거두면 앞에서 되던 계산이 다음 호출부터 권한 거절이고, 그 뒤로는 자료가 나가지 않는다")
    void revoked() {
        AiSubject md = login(7);
        model.thenTools(SIM, new ToolCall("c1", "simulate_sales", Map.of("discountRt", 20, "qtyChangeRt", 30)));
        model.then(SIM, q -> {
            jdbc.update("UPDATE SYS_ADMIN_USER_ROLE SET VALID_FROM_AT = VALID_FROM_AT + INTERVAL 100 YEAR WHERE ADMIN_USER_ID = 7");
            return new AiModelClient.Reply(null, List.of(new ToolCall("c2", "simulate_sales", Map.of("discountRt", 30, "qtyChangeRt", 30))), AiModelClient.Stop.TOOL_USE, FakeAiModelClient.USAGE, "fake", "fake");
        });
        try {
            accept(md, SIM, "sim-open-3", null, "전체 20% 할인, 30% 할인이면?");
            waitUntil(() -> one("SELECT COUNT(*) FROM SYS_AI_RUN WHERE ENDED_AT IS NOT NULL") == 1);
        } finally {
            jdbc.update("UPDATE SYS_ADMIN_USER_ROLE SET VALID_FROM_AT = VALID_FROM_AT - INTERVAL 100 YEAR WHERE ADMIN_USER_ID = 7 AND VALID_FROM_AT > '2100-01-01'");
        }
        assertThat(calls()).containsExactly("simulate_sales/SUCCEEDED/null", "simulate_sales/REJECTED/PERMISSION");
    }
}
