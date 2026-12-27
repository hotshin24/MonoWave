package com.shop.ai;

import com.shop.ai.answer.AiAnswer;
import com.shop.ai.answer.AiAnswerReader;
import com.shop.ai.answer.AiAnswerReader.DraftField;
import com.shop.ai.answer.AiAnswerReader.Rules;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 마지막 답의 검사 (구현 명세 2장): 자료에 없는 값은 화면에 나가지 않는다. 모델 없음, DB 없음 */
class AiAnswerReaderTest {

    private static final Outcome R1 = new Outcome("supply_deadlines", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 10, 0),
            List.of(Map.of("orderNo", "20261201-AB12CD", "dueDt", "2026-12-24", "amount", new BigDecimal("199000")), Map.of("orderNo", "20261202-EF34GH", "dueDt", "2026-12-26", "amount", 84000)),
            Map.of("overdueCnt", 3), Map.of(), 3, true);
    private static final Outcome R2 = new Outcome("find_products", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 10, 0),
            List.of(Map.of("styleNo", "MW26FWCT101", "price", 350000)), Map.of(), Map.of(), 1, false);
    private static final Rules RULES = new Rules(List.of("ORD_ORDER:READ"), Map.of("orderNo", "주문번호", "dueDt", "기한"), Map.of("META_DESC", new DraftField("메타 설명", 20)), Map.of("supply_deadlines", "공급 기한"), true);

    private static AiAnswer read(String json) { return AiAnswerReader.read(json, "지난 7일 알려줘", Map.of("r1", R1, "r2", R2), RULES); }

    private static AiAnswer text(String t) { return read("{\"text\":\"" + t + "\"}"); }

    @Test
    @DisplayName("글이 모두 빠지고 확인할 점만 남으면 '아래 자료를 확인해 주세요'라고만 하지 않는다: 뺐다고 말하고 조회한 줄을 표로 붙인다")
    void nothingBelow() {
        AiAnswer a = read("{\"text\":\"매출은 987,654,321원입니다.\",\"checkPoints\":[\"테스트 계정 주문은 빠져 있습니다.\"]}");
        assertThat(a.text()).contains("맞지 않는 곳이 있어 뺐습니다", "아래 표에 있습니다").doesNotContain("987,654,321", "아래 자료를 확인해 주세요");
        assertThat(a.tables()).hasSize(1);
        assertThat(a.tables().getFirst().rows()).isNotEmpty();
    }

    @Test
    @DisplayName("시뮬레이터: 질문에 적힌 수는 가정이라 '조회한 자료에 없는 수'라고 적지 않는다. 가정을 있었던 일처럼 적은 문장만 빠진다. 다른 AI는 그대로 적는다")
    void assumptionsAreNotPremises() {
        Rules plain = new Rules(List.of("SYS_STAT_PRODUCT:READ"), Map.of(), Map.of(), Map.of(), true);
        String asked = "11월에 가장 많이 팔린 상품 가격을 10% 내리면 매출과 이익이 어떻게 될까?", json = "{\"text\":\"10% 내리면 어떻게 되는지 보려면 가정하실 주문량 변화(%)도 함께 말씀해 주세요. 매출이 10% 늘었습니다. 10% 내리면 매출도 10% 줄어듭니다.\"}";
        String simulated = AiAnswerReader.read(json, asked, Map.of(), plain.assuming(true)).text();
        assertThat(simulated).contains("10% 내리면").contains("함께 말씀해 주세요").doesNotContain("자료에 없는 수", "늘었습니다", "줄어듭니다");
        assertThat(AiAnswerReader.read(json, asked, Map.of(), plain).text()).contains("조회한 자료에 없는 수");
    }

    @Test
    @DisplayName("시뮬레이터: 주문이 그대로라고 가정한 금액을 실적이라고 적은 문장은 빠지고, 가정을 밝히지 않으면 서버가 덧붙인다. 가정을 있었던 일의 까닭이나 추세로 적은 문장도 빠진다 ")
    void sameQuantityIsAnAssumption() {
        Map<String, Object> row = new java.util.HashMap<>(Map.of("plan", "첫째 안", "discountRt", 10, "breakEvenRt", new BigDecimal("11.1"), "sameQtySalesAmt", 1_373_400L, "sameQtyDiffAmt", -152_600L, "sameQtyDiffRt", new BigDecimal("-10.0")));
        Outcome o = new Outcome("simulate_product", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 10, 0), List.of(row), Map.of("salesAmt", 1_526_000L, "baseAmt", 1_526_000L), Map.of(), 1, false);
        Rules rules = new Rules(List.of("SYS_STAT_PRODUCT:READ"), Map.of("sameQtySalesAmt", "주문이 그대로일 때 판매가 합계 (가정)"), Map.of(), Map.of("simulate_product", "상품 할인 계산"), true).assuming(true);
        java.util.function.Function<String, String> said = t -> AiAnswerReader.read("{\"text\":\"지금 판매가로는 1,526,000원입니다. " + t + "\"}", "10% 내리고 주문이 20% 늘면?", Map.of("r1", o), rules).text();
        String note = "주문이 그대로라고 가정한 금액이고 예측이 아닙니다.", fine = "10% 내리고 주문이 그대로라고 가정하면 1,373,400원입니다.";
        assertThat(said.apply("실제 매출은 1,373,400원이었습니다.")).doesNotContain("1,373,400");
        assertThat(said.apply("10% 내리면 매출은 1,373,400원입니다.")).contains("1,373,400원입니다").endsWith(note);
        assertThat(said.apply(fine)).contains(fine).doesNotContain(note);
        assertThat(said.apply("주문은 그대로로 보았습니다. 10% 내리면 1,373,400원입니다.")).doesNotContain(note);
        for (String wrong : List.of("가격을 10% 내렸기 때문에 주문이 20% 줄었습니다.", "지난달 가격을 10% 내렸을 때 주문이 20% 늘었습니다.", "가격을 내리면서 주문이 20% 늘었습니다.", "주문이 20% 늘고 있습니다.", "주문이 20% 늘어나는 추세입니다."))
            assertThat(said.apply(wrong)).as(wrong).doesNotContain("20%", "자료에 없는 수");
    }

    @Test
    @DisplayName("시뮬레이터: 매출이 그대로이려면 늘어야 하는 주문 앞에 붙은 '주문이 그대로라고 가정하면'은 지운다. 그 뒤에 금액을 말한 문장은 그대로 둔다 ")
    void breakEvenIsNotSameQuantity() {
        Map<String, Object> ten = new java.util.HashMap<>(Map.of("plan", "둘째 안", "discountRt", 10, "qtyChangeRt", 20, "breakEvenRt", new BigDecimal("11.1"), "sameQtySalesAmt", 1_373_400L, "sameQtyDiffAmt", -152_600L));
        Map<String, Object> twenty = new java.util.HashMap<>(Map.of("plan", "셋째 안", "discountRt", 20, "qtyChangeRt", 40, "breakEvenRt", new BigDecimal("25.0")));
        Outcome o = new Outcome("simulate_product", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 28, 0, 0), List.of(ten, twenty), Map.of("baseAmt", 1_526_000L), Map.of(), 2, false);
        Rules rules = new Rules(List.of("SYS_STAT_PRODUCT:READ"), Map.of("sameQtySalesAmt", "주문이 그대로일 때 판매가 합계 (가정)"), Map.of(), Map.of("simulate_product", "상품 할인 계산"), true).assuming(true);
        java.util.function.Function<String, String> said = t -> AiAnswerReader.read("{\"text\":\"지금 판매가로는 1,526,000원입니다. " + t + "\"}", "10% 내리고 주문이 20% 늘면?", Map.of("r1", o), rules).text();
        String base = "지금 판매가로는 1,526,000원입니다.";
        assertThat(said.apply("주문이 그대로라고 가정하면 매출이 같으려면 주문이 11.1% 늘어야 합니다.")).startsWith(base).contains("매출이 같으려면 주문이 11.1% 늘어야 합니다.").doesNotContain("그대로라고 가정");
        assertThat(said.apply("주문이 그대로라고 가정하면 매출이 같으려면 주문이 25.0% 늘어야 합니다.")).contains("매출이 같으려면 주문이 25.0% 늘어야 합니다.").doesNotContain("그대로라고 가정");
        assertThat(said.apply("주문이 그대로라고 가정하면 매출은 첫째 안과 같고, 둘째 안은 매출이 그대로이려면 주문이 11.1% 늘어야 하며, 셋째 안은 25.0% 늘어야 합니다."))
                .contains("둘째 안은 매출이 그대로이려면 주문이 11.1% 늘어야 하며, 셋째 안은 25.0% 늘어야 합니다.").doesNotContain("그대로라고 가정", "첫째 안과 같고");
        for (String fine : List.of("주문이 그대로라고 가정하면 매출은 1,373,400원으로 152,600원 줄고, 매출이 그대로이려면 주문이 11.1% 늘어야 합니다.", "주문이 그대로라고 가정하면 1,373,400원입니다.", "매출이 그대로이려면 주문이 11.1% 늘어야 합니다."))
            assertThat(said.apply(fine)).as(fine).contains(fine);
    }

    @Test
    @DisplayName("시뮬레이터: 계산하기 전에는 되묻거나 구할 수 없다는 말만 남는다. 변화가 없다고 단정하는 말은 빠진다 ")
    void beforeCalculating() {
        Rules rules = new Rules(List.of("SYS_STAT_PRODUCT:READ"), Map.of(), Map.of(), Map.of(), true).assuming(true);
        java.util.function.Function<String, String> said = t -> AiAnswerReader.read("{\"text\":\"" + t + "\"}", "10% 내리면?", Map.of(), rules).text();
        assertThat(said.apply("10% 내리면 얼마나 더 팔릴지는 알 수 없습니다.")).contains("알 수 없습니다");
        for (String wrong : List.of("10% 내리면 매출에는 변화가 없습니다.", "10%를 내려도 손해가 없습니다.")) assertThat(said.apply(wrong)).as(wrong).doesNotContain("10%");
    }

    @Test
    @DisplayName("말한 원가율로 계산한 값: 가정이라고 밝힌 문장은 남고, 밝히지 않은 문장은 빠지고, 실제 매출의 값은 그대로 말한다")
    void assumedProfit() {
        Outcome sales = new Outcome("sales_stat", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 10, 0), List.of(Map.of("netSales", 5_000_000L)), Map.of("netSales", 5_000_000L), Map.of(), 1, false);
        Outcome profit = new Outcome("assumed_profit", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 10, 0), List.of(Map.of("netSales", 5_000_000L, "assumedProfitAmt", 1_800_000L, "assumedProfitRt", 39.6)),
                Map.of("assumedCostRt", 60), Map.of(), 1, false);
        Rules rules = new Rules(List.of("SYS_STAT_SALES:READ"), Map.of("netSales", "순매출", "assumedProfitAmt", "매출총이익 (가정)"), Map.of(), Map.of("assumed_profit", "매출총이익 가정 계산"), true);
        java.util.function.Function<String, String> said = t -> AiAnswerReader.read("{\"text\":\"" + t + "\"}", "원가율 60%면 이익이 얼마야?", Map.of("r1", sales, "r2", profit), rules).text();
        String fine = "원가율 60%로 가정하면 매출총이익은 1,800,000원입니다.";
        assertThat(said.apply("순매출은 5,000,000원입니다. " + fine)).contains("5,000,000원").contains(fine);
        assertThat(said.apply(fine + " 이익은 1,800,000원입니다.")).contains(fine).doesNotContain(" 이익은");
        assertThat(said.apply("순매출은 5,000,000원입니다. 이번 달에 1,800,000원을 벌었습니다.")).contains("5,000,000원").doesNotContain("벌었");
    }

    @Test
    @DisplayName("출고 정체, 재고 예외와 함께 적은 건수는 그 조회의 수여야 한다. '출고'와 '재고'의 '고'에서 문장을 나누지 않는다 ")
    void topicNotSplit() {
        LocalDateTime at = LocalDateTime.of(2026, 12, 27, 10, 0);
        Outcome stalls = new Outcome("shipment_stalls", null, Map.of(), null, null, null, at, List.of(Map.of("cancelStalled", 1, "dispatchStalled", 2, "stalledCnt", 3)), Map.of(), Map.of(), 1, false);
        Outcome stock = new Outcome("stock_exceptions", null, Map.of(), null, null, null, at, List.of(Map.of("exceptionCnt", 5)), Map.of(), Map.of(), 1, false);
        Rules rules = new Rules(List.of("DLV_SHIPMENT:READ"), Map.of("stalledCnt", "멈춘 출고", "exceptionCnt", "재고 예외"), Map.of(), Map.of("shipment_stalls", "출고 지연"), true);
        java.util.function.Function<String, String> said = t -> AiAnswerReader.read("{\"text\":\"오늘 볼 것을 정리합니다. " + t + "\",\"tables\":[{\"ref\":\"r1\",\"columns\":[\"stalledCnt\"],\"rows\":[0]}]}", "오늘 뭐부터 봐?", Map.of("r1", stalls, "r2", stock), rules).text();
        for (String fine : List.of("출고 정체 3건을 보세요.", "재고 예외 5건을 보세요.", "출고 정체는 3건이고 재고 예외는 5건입니다.")) assertThat(said.apply(fine)).contains(fine);
        for (String wrong : List.of("출고 정체 5건을 보세요.", "재고 예외 3건을 보세요.", "재고 예외는 3건이고 출고 정체는 5건입니다.")) assertThat(said.apply(wrong)).doesNotContain(wrong);
    }

    private static final Outcome TODO = new Outcome("today_todo", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 19, 54), List.of(
            Map.of("order", 1, "code", "공급 기한 지남", "count", 15, "urgency", "법정 기한이 지남"), Map.of("order", 2, "code", "환불 기한 오늘까지", "count", 2, "urgency", "오늘까지"),
            Map.of("order", 3, "code", "결제 예외 미처리", "count", 3, "urgency", "돈이 묶여 있음"), Map.of("order", 4, "code", "출고 보류", "count", 4, "urgency", "출고가 막혀 있음")), Map.of(), Map.of(), 4, false);
    private static final Rules OPS = new Rules(List.of("ORD_ORDER:READ"), Map.of("order", "순서", "code", "할 일", "count", "건수", "urgency", "까닭"), Map.of(), Map.of("today_todo", "오늘 할 일"), true);

    @Test
    @DisplayName("관리자의 표: 칸이나 줄이 하나 어긋나도 맞는 것은 보인다. 값은 조회한 것뿐이다")
    void tolerantTable() {
        java.util.function.Function<String, AiAnswer> read = t -> AiAnswerReader.read("{\"text\":\"할 일입니다.\",\"tables\":[" + t + "]}", "급한 일은?", Map.of("r1", TODO), OPS);
        assertThat(read.apply("{\"ref\":\"r1\",\"columns\":[\"code\",\"건수\",\"없는칸\"],\"rows\":[0,1,9]}").tables()).singleElement().satisfies(t -> {
            assertThat(t.columns()).containsExactly("할 일", "건수");
            assertThat(t.rows()).containsExactly(List.of("공급 기한 지남", "15"), List.of("환불 기한 오늘까지", "2"));
        });
        assertThat(AiAnswerReader.readRows("{\"text\":\"\",\"tables\":[{\"ref\":\"r1\",\"columns\":[\"없는칸\"],\"rows\":[99]}]}", Map.of("r1", TODO), OPS.forMeeting(), "글").missingParts()).as("회의실의 표는 서버가 채운다").isEmpty();
    }

    @Test
    @DisplayName("표를 말했는데 없으면 조회한 줄을 붙이고, 차례를 말하고 일부가 빠졌으면 표로 채운다. 붙일 것이 없으면 표를 말한 문장을 뺀다. 조회한 도구는 늘 출처에 남는다")
    void owedTable() {
        AiAnswer said = AiAnswerReader.read("{\"text\":\"공급 기한 지남이 15건입니다. 아래 표는 할 일의 목록입니다.\"}", "급한 일은?", Map.of("r1", TODO), OPS);
        assertThat(said.tables()).hasSize(1);
        assertThat(said.sources()).extracting(AiAnswer.Source::label).containsExactly("오늘 할 일");
        AiAnswer cut = AiAnswerReader.read("{\"text\":\"순서대로 이렇습니다. 1위는 공급 기한 지남으로 15건입니다. 2위는 99건입니다.\"}", "급한 일은?", Map.of("r1", TODO), OPS);
        assertThat(cut.text()).contains("15건", "아래 표에 있습니다").doesNotContain("99");
        assertThat(cut.tables()).singleElement().satisfies(t -> assertThat(t.rows()).hasSize(4));
        Outcome none = new Outcome("today_todo", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 19, 54), List.of(), Map.of(), Map.of(), 0, false);
        assertThat(AiAnswerReader.read("{\"text\":\"할 일이 없습니다. 아래 표를 보세요.\"}", "급한 일은?", Map.of("r1", none), OPS).text()).doesNotContain("표");
        AiAnswer whole = AiAnswerReader.read("{\"text\":\"공급 기한 지남이 15건입니다.\"}", "급한 일은?", Map.of("r1", TODO), OPS);
        assertThat(whole.tables()).as("표를 말하지 않은 온전한 답에는 붙이지 않는다").isEmpty();
    }

    @Test
    @DisplayName("조회가 여럿이면 글이 말한 조회의 표만 붙인다. 가릴 수 없으면 붙이지 않고 표를 말한 문장을 뺀다. 한 줄도 표로 보이고, 0줄이면 없다고 한다 ")
    void owedTableOfTheSameSubject() {
        Outcome ask = new Outcome("inquiry_status", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 19, 54), List.of(Map.of("code", "배송 문의", "count", 37), Map.of("code", "반품 문의", "count", 12)), Map.of(), Map.of(), 2, false);
        java.util.function.BiFunction<String, Map<String, Outcome>, AiAnswer> read = (t, m) -> AiAnswerReader.read("{\"text\":\"" + t + "\"}", "급한 일은?", new java.util.TreeMap<>(m), OPS);
        AiAnswer todo = read.apply("공급 기한 지남이 15건입니다. 아래 표는 전체 목록입니다.", Map.of("r1", ask, "r2", TODO));
        assertThat(todo.tables()).singleElement().satisfies(t -> assertThat(t.rows()).hasSize(4));
        AiAnswer unclear = read.apply("확인할 것이 있습니다. 아래 표는 전체 목록입니다.", Map.of("r1", ask, "r2", TODO));
        assertThat(unclear.tables()).isEmpty();
        assertThat(unclear.text()).doesNotContain("표");
        Outcome one = new Outcome("today_todo", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 19, 54), List.of(Map.of("order", 1, "code", "공급 기한 지남", "count", 15)), Map.of(), Map.of(), 1, false);
        assertThat(read.apply("아래 표를 보세요.", Map.of("r1", one)).tables()).singleElement().satisfies(t -> assertThat(t.rows()).hasSize(1));
        Outcome none = new Outcome("today_todo", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 19, 54), List.of(), Map.of(), Map.of(), 0, false);
        AiAnswer empty = read.apply("아래 표를 보세요.", Map.of("r1", none));
        assertThat(empty.tables()).isEmpty();
        assertThat(empty.text()).isEqualTo("조회한 조건에 맞는 것이 없습니다.");
        AiAnswer alias = AiAnswerReader.readRows("{\"text\":\"\",\"tables\":[{\"ref\":\"r1\",\"columns\":[\"사이즈\"],\"rows\":[0]}]}", Map.of("r1", new Outcome("selling_short", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 19, 54), List.of(Map.of("color", "Yellow", "size", "S240")), Map.of(), Map.of(), 1, false)),
                new Rules(List.of(), Map.of("color", "컬러", "size", "사이즈"), Map.of(), Map.of(), true).forMeeting(), "글");
        assertThat(alias.tables().getFirst().columns()).as("칸을 이름표로 적은 회의의 표에도 색을 넣는다").containsExactly("컬러", "사이즈");
    }

    @Test
    @DisplayName("답이 매긴 순위를 사람이 질문에 적은 수라고 하지 않는다. 질문에 적힌 순위는 그대로 본다")
    void rankIsNotEchoed() {
        AiAnswer a = AiAnswerReader.read("{\"text\":\"2위는 환불 기한 오늘까지로 7건입니다.\"}", "12월 2일에 급한 일은?", Map.of("r1", new Outcome("today_todo", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 19, 54), List.of(Map.of("code", "공급 기한 지남", "count", 15), Map.of("code", "환불 기한 오늘까지", "count", 7)), Map.of(), Map.of(), 9, false)), OPS);
        assertThat(a.text()).doesNotContain("질문에 적힌");
    }

    @Test
    @DisplayName("사이즈를 고른 표에 색이 빠지면 서버가 넣는다")
    void colorBesideSize() {
        Outcome s = new Outcome("selling_short", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 19, 54), List.of(Map.of("name", "Slipper Mules In Black", "color", "Yellow and Multi", "size", "S240", "soldQty", 9)), Map.of(), Map.of(), 1, false);
        Rules r = new Rules(List.of(), Map.of("name", "상품", "color", "컬러", "size", "사이즈"), Map.of(), Map.of(), true);
        assertThat(AiAnswerReader.read("{\"text\":\"한 옵션입니다.\",\"tables\":[{\"ref\":\"r1\",\"columns\":[\"name\",\"size\"],\"rows\":[0]}]}", "", Map.of("r1", s), r).tables().getFirst().columns()).containsExactly("상품", "컬러", "사이즈");
    }

    @Test
    @DisplayName("오늘 할 일의 여러 줄을 차례로 옮긴 문장은 남는다")
    void todoSentences() {
        List<String> gone = new java.util.ArrayList<>();
        for (String t : List.of("2위는 오늘까지인 환불 2건입니다.", "3위는 처리하지 않은 결제 예외 3건으로, 돈이 묶여 있습니다.", "4위는 출고 보류 4건입니다.", "4위는 출고가 막혀 있는 건으로 4건입니다.", "3위는 결제 예외 미처리로 3건입니다(돈이 묶여 있음).", "2위는 환불 기한이 오늘까지인 건으로 2건입니다(오늘까지)."))
            if (!t.equals(AiAnswerReader.read("{\"text\":\"" + t + "\"}", "급한 일은?", Map.of("r1", TODO), OPS).text())) gone.add(t);
        assertThat(gone).isEmpty();
    }

    @Test
    @DisplayName("단위가 붙은 큰 수에만 쉼표를 넣는다: 연도, 주문번호, 품번, 이미 쉼표가 있는 수는 그대로")
    void commas() {
        Outcome sales = new Outcome("sales_stat", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 10, 0), List.of(Map.of("netSales", 305_100_000L, "orderCnt", 1554)), Map.of(), Map.of(), 1, false);
        Rules rules = new Rules(List.of("SYS_STAT_SALES:READ"), Map.of("netSales", "순매출", "orderCnt", "주문"), Map.of(), Map.of("sales_stat", "매출"), true);
        java.util.function.Function<String, String> said = t -> AiAnswerReader.read("{\"text\":\"" + t + "\"}", "매출은?", Map.of("r1", sales), rules).text();
        assertThat(said.apply("순매출은 305100000원이고 주문은 1554건입니다.")).contains("305,100,000원").contains("1,554건");
        assertThat(said.apply("순매출은 305,100,000원입니다.")).contains("순매출은 305,100,000원입니다.");
    }

    private static final Map<String, String> SALES_LABELS = Map.of("netSales", "순매출", "orderCnt", "주문", "discount", "할인", "canceled", "취소·환불", "dailyNetSales", "하루 평균 순매출", "segment", "나눈 것", "date", "일자", "paidAmt", "결제 금액");

    private static AiAnswer.Table compared(String table, Map<String, Object> cond, Map<String, Object> more, List<Map<String, Object>> rows) {
        Map<String, Object> sum = new java.util.HashMap<>(Map.of("netSales", 900L, "previousNetSales", 600L, "netSalesDiff", 300L, "orderCnt", 9L, "previousOrderCnt", 5L, "paidAmt", 1000L, "previousPaidAmt", 650L, "canceled", 100L, "previousCanceled", 50L));
        sum.putAll(Map.of("discount", 30L, "discountDiff", -10L, "dailyNetSales", 30L, "previousDailyNetSales", 19L));
        sum.putAll(more);
        Map<String, Object> c = new java.util.HashMap<>(Map.of("from", "2026-11-01", "to", "2026-11-30", "previousFrom", "2026-10-01", "previousTo", "2026-10-31"));
        c.putAll(cond);
        Outcome sales = new Outcome("sales_stat", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 10, 0), rows, sum, c, rows.size(), false);
        return AiAnswerReader.read("{\"text\":\"조회했습니다.\",\"tables\":[" + table + "]}", "10월과 11월 매출을 비교해 줘", Map.of("r1", sales), new Rules(List.of("SYS_STAT_SALES:READ"), SALES_LABELS, Map.of(), Map.of("sales_stat", "매출"), true)).tables().getFirst();
    }

    @Test
    @DisplayName("두 기간을 견준 매출의 표는 기간마다 한 줄이고 첫 칸이 기간이다. 값은 조회한 합계에서 오고 이른 기간이 위다")
    void comparedPeriods() {
        List<Map<String, Object>> month = List.of(Map.of("segment", "2026-11-01 ~ 2026-11-30", "netSales", 900L, "orderCnt", 9L, "discount", 30L, "canceled", 100L, "dailyNetSales", 30L));
        AiAnswer.Table t = compared("{\"ref\":\"r1\",\"title\":\"10월과 11월 매출 비교\",\"columns\":[\"netSales\",\"discount\",\"canceled\",\"dailyNetSales\"],\"rows\":[0]}", Map.of("groupBy", "달"), Map.of(), month);
        assertThat(t.columns()).containsExactly("기간", "순매출", "할인", "취소·환불", "하루 평균 순매출");
        assertThat(t.rows()).containsExactly(List.of("2026-10-01 ~ 2026-10-31", "600", "40", "50", "19"), List.of("2026-11-01 ~ 2026-11-30", "900", "30", "100", "30"));
        // 오늘이 들어 합계와 견준 값이 다르거나 견주지 못했으면 두 줄로 두지 않는다. 그래도 무엇의 줄인지는 보인다
        String one = "{\"ref\":\"r1\",\"title\":\"매출\",\"columns\":[\"netSales\"],\"rows\":[0]}";
        assertThat(compared(one, Map.of("groupBy", "달"), Map.of("netSalesDiff", 200L), month).rows()).containsExactly(List.of("2026-11-01 ~ 2026-11-30", "900"));
        // 채널로 나눈 줄에는 앞 기간의 값이 함께 있다
        assertThat(compared(one, Map.of("groupBy", "판매 채널"), Map.of(), List.of(Map.of("segment", "앱", "netSales", 900L))).rows()).containsExactly(List.of("앱", "900"));
        // 날짜마다의 흐름을 보인 표는 그대로다
        List<Map<String, Object>> days = List.of(Map.of("date", "2026-11-01", "netSales", 400L), Map.of("date", "2026-11-02", "netSales", 500L));
        assertThat(compared("{\"ref\":\"r1\",\"title\":\"날짜별 매출\",\"columns\":[\"date\",\"netSales\"],\"rows\":[0,1]}", Map.of(), Map.of(), days).rows()).containsExactly(List.of("2026-11-01", "400"), List.of("2026-11-02", "500"));
        assertThat(compared("{\"ref\":\"r1\",\"title\":\"10월과 11월 매출 비교\",\"columns\":[\"date\",\"netSales\"],\"rows\":[0,1]}", Map.of(), Map.of(), days).columns()).containsExactly("기간", "순매출", "주문", "결제 금액", "취소·환불");
    }

    /** 12-27 실제 매출-2, 매출-3의 조회 결과 그대로 */
    private static final Outcome DISCOUNTS = new Outcome("sales_stat", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 23, 25, 34),
            java.util.stream.Stream.of("등급 할인", "쿠폰 할인", "프로모션 할인", "임직원 할인", "결제 수단 할인").map(n -> Map.<String, Object>of("segment", n, "discount", n.startsWith("등급") ? 115_476_400L : 0L, "discountShareRt", new java.math.BigDecimal(n.startsWith("등급") ? "100.0" : "0.0"))).toList(),
            Map.of("netSales", 12_786_236_600L, "paidAmt", 13_551_688_600L, "orderCnt", 20158L, "discount", 115_476_400L, "canceled", 765_452_000L, "perOrderAmt", 672_273L),
            Map.of("from", "2026-12-14", "to", "2026-12-20", "channel", "전체", "groupBy", "할인 종류"), 5, false);

    private static AiAnswer discounts(String text) {
        return AiAnswerReader.read("{\"text\":\"" + text + "\"}", "12월 14일부터 20일까지 쿠폰으로 깎아 준 금액은 얼마야?", Map.of("r2", DISCOUNTS), new Rules(List.of("SYS_STAT_SALES:READ"), SALES_LABELS, Map.of(), Map.of("sales_stat", "매출 통계"), true));
    }

    @Test
    @DisplayName("할인 금액: 조회한 값으로 쓴 문장은 0원도 남는다. 없는 금액과 단위를 바꾼 값은 여전히 빠진다")
    void discountIsMoney() {
        List<String> gone = new java.util.ArrayList<>();
        for (String t : List.of("쿠폰 할인은 0원입니다.", "2026-12-14부터 2026-12-20까지 쿠폰으로 할인된 금액은 0원입니다.", "그 기간의 할인은 모두 등급 할인입니다.", "할인 합계는 115,476,400원입니다.", "12월 14일부터 20일까지 할인은 115,476,400원이고, 모두 등급 할인입니다.",
                "등급 할인이 115,476,400원으로 전체 할인의 100.0%입니다.", "쿠폰, 프로모션, 임직원, 결제 수단 할인은 모두 0원입니다.", "12월 14일~20일 순매출은 12,786,236,600원입니다.", "12월 14일부터 20일 사이의 할인은 115,476,400원입니다.", "12월 14일 ~ 20일 순매출은 12,786,236,600원입니다.", "12월 14일-20일 순매출은 12,786,236,600원입니다.", "12월 14일(월)부터 20일(일)까지 순매출은 12,786,236,600원입니다.", "12월 14일과 20일 사이의 할인은 모두 등급 할인입니다.", "쿠폰 할인은 없었습니다."))
            if (!discounts(t).text().contains(t)) gone.add(t);
        assertThat(gone).isEmpty();
        for (String t : List.of("쿠폰 할인은 5,000원입니다.", "할인 합계는 115,476,401원입니다.", "할인 합계는 115,476,400%입니다.", "할인 합계는 115,476,400건입니다.", "등급 할인의 비중은 100.0원입니다.")) {
            AiAnswer a = discounts(t);
            assertThat(a == null ? "" : a.text()).as(t).doesNotContain(t);
        }
        // 물은 기간을 물은 모양대로 옮긴 것은 질문의 수를 사실이라고 한 것이 아니다. 날수로 쓰거나 조회하지 않은 날이면 그대로 뺀다
        assertThat(discounts("쿠폰 할인은 0원입니다. 이 할인은 20일 동안의 값입니다.").text()).contains("쿠폰 할인은 0원입니다.").doesNotContain("20일 동안");
        for (String t : List.of("기한이 20일 지났습니다.", "14일부터 20일 동안의 값입니다.", "14일부터 20일이 지났습니다.", "12월 14일~23일의 값입니다.", "배송은 20일까지 걸립니다.", "1월 14일부터 20일까지 순매출은 12,786,236,600원입니다.", "12월 14일부터 27일까지 순매출은 12,786,236,600원입니다."))
            assertThat(discounts("쿠폰 할인은 0원입니다. " + t).text()).as(t).contains("쿠폰 할인은 0원입니다.").doesNotContain(t);
        assertThat(discounts("쿠폰 할인은 0원입니다. 12월 14일부터 23일까지의 값입니다.").text()).contains("쿠폰 할인은 0원입니다.").doesNotContain("23일까지");
        AiAnswer part = discounts("쿠폰 할인은 0원입니다. 할인 합계는 999,999원입니다.");
        assertThat(part.text()).contains("쿠폰 할인은 0원입니다.").doesNotContain("999,999");
    }

    @Test
    @DisplayName("조회한 날을 달 없이 말한 문장이 빠져도 '조회한 자료에 없는 수'라고 적지 않는다. 조회하지 않은 날과 다른 수에는 그대로 적는다 (실제 매출-6)")
    void readDayIsNotAPremise() {
        Outcome joined = new Outcome("member_stat", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 28, 0, 17, 58), List.of(Map.of("date", "2026-12-19", "joinCnt", 359), Map.of("date", "2026-12-20", "joinCnt", 132)),
                Map.of("joinCnt", 2421, "withdrawnCnt", 0), Map.of("from", "2026-12-14", "to", "2026-12-20", "channel", "전체"), 7, false);
        Rules rules = new Rules(List.of("SYS_STAT_MEMBER:READ"), Map.of("joinCnt", "가입"), Map.of(), Map.of("member_stat", "가입 통계"), true);
        java.util.function.BiFunction<String, String, String> said = (q, t) -> AiAnswerReader.read("{\"text\":\"2026-12-14부터 2026-12-20까지 새로 가입한 회원은 총 2,421명입니다. " + t + "\"}", q, Map.of("r1", joined), rules).text();
        assertThat(said.apply("12월 14일부터 20일까지 새로 가입한 회원은 몇 명이야?", "20일은 132명으로 가장 적습니다.")).contains("2,421명", "확인하지 못한 문장을 뺐습니다").doesNotContain("조회한 자료에 없는 수", "132명");
        assertThat(said.apply("12월 14일부터 20일까지 새로 가입한 회원은 몇 명이야?", "탈퇴는 0명입니다.")).doesNotContain("뺐습니다", "없는 수");
        assertThat(said.apply("12월 14일부터 25일까지 새로 가입한 회원은 몇 명이야?", "25일은 132명입니다.")).contains("질문에 적힌 25일은 조회한 자료에 없는 수입니다");
        assertThat(said.apply("가입한 회원이 987명 맞아?", "가입은 987명입니다.")).contains("질문에 적힌 987명은 조회한 자료에 없는 수입니다");
    }

    @Test
    @DisplayName("세어 보니 없는 상태는 0건이라고 답할 수 있다. 건이 있는 상태, 기한이 지난 것, 남은 일을 0건이나 없다고 하면 전처럼 빠진다 ")
    void zeroIsAnAnswer() {
        LocalDateTime at = LocalDateTime.of(2026, 12, 28, 0, 40);
        Outcome o = new Outcome("order_status", null, Map.of(), null, null, null, at, List.of(Map.of("status", "완료", "count", 1202), Map.of("status", "결제 만료", "count", 4), Map.of("status", "배송 중", "count", 14)),
                Map.of("total", 1220), Map.of("period", "전체", "note", "상태는 지금 상태다. 세었지만 건이 없는 것: 결제 대기, 배송 완료, 출고 준비."), 3, false);
        Outcome late = new Outcome("open_refunds", null, Map.of(), null, null, null, at, List.of(Map.of("status", "처리 중", "count", 5, "lateCnt", 3)), Map.of("total", 5, "lateCnt", 3), Map.of("note", "세었지만 건이 없는 것: 요청, 보류."), 1, false);
        Rules rules = new Rules(List.of("ORD_ORDER:READ"), Map.of("count", "건수"), Map.of(), Map.of("order_status", "주문 상태"), true);
        java.util.function.Function<String, String> said = t -> shown(AiAnswerReader.read("{\"text\":\"" + t + "\"}", "지금 결제를 기다리는 주문은 몇 건이야?", Map.of("r1", o), rules)),
                refund = t -> shown(AiAnswerReader.read("{\"text\":\"" + t + "\"}", "끝나지 않은 환불은?", Map.of("r1", late), rules));
        for (String ok : List.of("지금 결제 대기인 주문은 0건입니다.", "결제 대기 주문은 0건입니다.", "결제 만료는 4건, 결제 대기는 0건입니다.", "배송 중은 14건이고 결제 대기는 0건입니다.", "결제 대기 상태의 주문은 현재 0건입니다.")) assertThat(said.apply(ok)).as(ok).contains("0건");
        assertThat(said.apply("지금 결제를 기다리는 주문은 없습니다.")).contains("없습니다");
        for (String no : List.of("배송 중인 주문은 0건입니다.", "결제 만료된 주문은 0건입니다.", "만료된 주문은 0건입니다.", "주문은 모두 12건입니다.", "주문 1건의 배송이 완료되었습니다.", "처리할 주문이 없습니다.", "남은 주문이 없습니다.", "결제 대기인 주문은 7건입니다.",
                "배송 중과 결제 대기는 0건입니다.", "배송 중, 결제 대기는 0건입니다.", "결제 대기가 아닌 주문은 0건입니다.", "결제 대기를 뺀 주문은 0건입니다.", "결제 대기 말고 남은 주문은 0건입니다.", "결제 대기 주문 때문에 늦은 출고는 0건입니다."))
            assertThat(said.apply(no)).as(no).doesNotContain(no.replaceAll("[.]$", ""));
        for (String ok : List.of("요청 상태의 환불은 0건입니다.")) assertThat(refund.apply(ok)).as(ok).contains("0건");
        for (String no : List.of("기한이 지난 환불은 0건입니다.", "환불 요청은 0건입니다.", "기한이 지난 환불 요청은 0건입니다.", "가격 변경 요청은 0건입니다.", "보류 주문은 0건입니다.", "보류는 0건입니다.", "처리 중에 기한이 지난 환불은 0건입니다.", "보류하지 못한 환불은 0건입니다."))
            assertThat(refund.apply(no)).as(no).doesNotContain("0건");
    }

    /** 보이는 글. 남는 것이 하나도 없으면 답을 버리고(null) 모델에 다시 묻는다 */
    private static String shown(AiAnswer a) { return a == null ? "" : a.text(); }

    @Test
    @DisplayName("이름표에 단위를 적은 칸은 검사의 갈래와 어긋나지 않는다: 어긋나면 맞는 문장이 빠진다")
    void kindsMatchUnits() throws Exception {
        List<String> wrong = new java.util.ArrayList<>();
        for (String l : new String(getClass().getResourceAsStream("/ai/labels.tsv").readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).split("\n")) {
            String[] p = l.strip().split("\t");
            if (p.length < 3) continue;
            String unit = p[2].startsWith("원") ? "원" : p[2].startsWith("%") ? "%" : List.of("건", "개", "장", "명", "벌").contains(p[2]) ? "수" : "", kind = AiAnswerReader.kindOf(p[0]);
            if (!kind.isEmpty() && !unit.isEmpty() && !kind.equals(unit)) wrong.add(p[0] + " " + unit + " " + kind);
        }
        assertThat(wrong).isEmpty();
        assertThat(List.of(AiAnswerReader.kindOf("discount"), AiAnswerReader.kindOf("count"), AiAnswerReader.kindOf("soldQty"), AiAnswerReader.kindOf("discountShareRt"), AiAnswerReader.kindOf("canceled"))).containsExactly("원", "수", "수", "%", "");
    }

    @Test
    @DisplayName("표의 값과 이름표는 서버가 채우고, 모델이 준 것은 자료 번호·줄·칸뿐이다")
    void tablesAreFilledByServer() {
        AiAnswer a = read("""
                {"text":"기한이 지난 주문이 3건입니다.","tables":[{"ref":"r1","title":"지난 주문 2건","columns":["orderNo","dueDt"],"rows":[1,0]}],"links":["SUPPLY_DEADLINES","STOCKS","NOPE"]}""");
        assertThat(a.tables().getFirst().columns()).containsExactly("주문번호", "기한");
        assertThat(a.tables().getFirst().rows()).containsExactly(List.of("20261202-EF34GH", "2026-12-26"), List.of("20261201-AB12CD", "2026-12-24"));
        assertThat(a.tables().getFirst().title()).isEqualTo("지난 주문 2건");
        assertThat(a.links()).as("재고 메뉴 권한이 없고, 없는 화면은 뺀다").extracting(l -> l.path()).containsExactly("/orders/supply-deadlines");
        assertThat(a.sources()).as("표로 고르지 않은 조회(r2)도 출처에 남는다 (12-27 실제 답: 출처가 비었다)").extracting(s -> s.label(), s -> s.readAt()).containsExactlyInAnyOrder(org.assertj.core.groups.Tuple.tuple("공급 기한", "2026-12-27T10:00"), org.assertj.core.groups.Tuple.tuple("find_products", "2026-12-27T10:00"));
        assertThat(a.missingParts()).isEmpty();
    }

    private static AiAnswer draft(Object notice, String value) {
        Map<String, Object> row = new java.util.HashMap<>(Map.of("styleNo", "MW26FWCT101", "styleNm", "Belted Coat", "designerNote", "A waterproof cashmere dream", "missing", List.of("고시 항목 소재")));
        row.put("notice", notice);
        Outcome o = new Outcome("style_info", null, Map.of(), null, null, null, java.time.LocalDateTime.of(2026, 12, 27, 10, 0), List.of(row), Map.of(), Map.of(), 1, false);
        return AiAnswerReader.read("{\"text\":\"초안입니다.\",\"drafts\":[{\"field\":\"META_DESC\",\"value\":\"" + value + "\"}]}", "", Map.of("r1", o), RULES);
    }

    @Test
    @DisplayName("초안에 등록되지 않은 소재, 나라, 기능의 말이 있으면 지우지 않고 확인할 말을 붙인다. 앞서 적어 둔 문구는 근거가 아니다")
    void draftFacts() {
        Map<String, Object> notice = Map.of("제품 소재", "100% Wool", "제조국", "이탈리아");
        assertThat(draft(notice, "Wool made in Italy").drafts().getFirst().toCheck()).isNull();
        assertThat(draft(notice, "Cashmere blend").drafts().getFirst().toCheck()).containsExactly("cashmere");
        assertThat(draft(notice, "Waterproof, Spain").drafts().getFirst().toCheck()).containsExactly("waterproof", "Spain");
        assertThat(draft(Map.of("제품 소재", "Recycled polyester"), "Recycled polyester").drafts().getFirst().toCheck()).as("고시에 적힌 말").isNull();
    }

    @Test
    @DisplayName("고시의 소재가 비어 있으면 초안을 보이지 않고 채울 항목부터 알린다")
    void noFactsNoDraft() {
        for (Object notice : new Object[]{null, Map.of("제조국", "이탈리아"), Map.of("제품 소재", " ")}) {
            AiAnswer a = draft(notice, "A calm coat");
            assertThat(a.drafts()).isEmpty();
            assertThat(a.text()).contains("소재가 비어", "고시 항목 소재");
        }
    }

    @Test
    @DisplayName("없는 자료 번호·줄·칸을 가리킨 표는 뺀다. 남는 것이 없으면 형식 오류")
    void madeUpReferences() {
        for (String t : List.of("{\"ref\":\"r9\",\"columns\":[\"orderNo\"],\"rows\":[0]}", "{\"ref\":\"r1\",\"columns\":[\"phone\"],\"rows\":[0]}",
                "{\"ref\":\"r1\",\"columns\":[\"orderNo\"],\"rows\":[2]}", "{\"ref\":\"r1\",\"columns\":[\"orderNo\"],\"rows\":[-1]}"))
            assertThat(read("{\"text\":\"보세요\",\"tables\":[" + t + "]}").tables()).as(t).isEmpty();
        assertThat(read("{\"text\":\"주문이 41건입니다\",\"tables\":[{\"ref\":\"r9\",\"columns\":[\"orderNo\"],\"rows\":[0]}]}")).isNull();
    }

    @Test
    @DisplayName("자료나 질문에 있는 숫자와 번호는 되고, 하나라도 없으면 그 글을 뺀다")
    void numbers() {
        for (String ok : List.of("3건 가운데 2건", "₩199,000입니다", "84,000원", "2026년 12월 24일까지", "12-26 기한", "지난 7일 동안", "20261201-AB12CD부터 보세요", "MW26FWCT101", "1. 먼저 확인하세요"))
            assertThat(text(ok)).as(ok).isNotNull();
        for (String no : List.of("4건입니다", "₩199,001", "약 20만 원", "20261201-ZZ99ZZ", "MW26FWCT999", "15% 줄었습니다", "010-1234-5678"))
            assertThat(text(no)).as(no).isNull();
        AiAnswer a = read("{\"text\":\"41건입니다\",\"tables\":[{\"ref\":\"r1\",\"columns\":[\"orderNo\"],\"rows\":[0]}],\"checkPoints\":[\"3건 확인\",\"9건 확인\"]}");
        assertThat(a.text()).isEqualTo("아래 자료를 확인해 주세요.");
        assertThat(a.checkPoints()).containsExactly("3건 확인");
        assertThat(a.missingParts()).containsExactly("확인할 점 일부", "설명");
    }

    @Test
    @DisplayName("문장 하나만 어긋나면 그 문장만 빠지고 나머지와 뺀 수가 보인다. 자료가 없어도 남은 말로 답한다")
    void partly() {
        AiAnswer a = read("{\"text\":\"급한 주문은 3건입니다. 매출은 41원입니다. 이는 어제보다 많습니다.\"}");
        assertThat(a.text()).isEqualTo("급한 주문은 3건입니다.\n확인하지 못한 문장 2개를 뺐습니다.");
    }

    @Test
    @DisplayName("정해진 모양이 아니면 형식 오류다: JSON이 아님, 모르는 칸, 글이 없음")
    void malformed() {
        for (String bad : List.of("주문은 3건입니다.", "{\"text\":\"답\",\"html\":\"<script>\"}", "{\"tables\":[]}", "[]", "{\"text\":\"답\",\"links\":\"ORDERS\"}",
                "{\"text\":\"답\",\"tables\":[{\"ref\":\"r1\",\"columns\":[\"orderNo\"],\"rows\":[0],\"values\":[\"x\"]}]}", ""))
            assertThat(read(bad)).as(bad).isNull();
        assertThat(read("```json\n{\"text\":\"답\"}\n```").text()).isEqualTo("답");
    }

    @Test
    @DisplayName("초안을 쓰지 않는 도우미가 초안 칸을 채우면 그 칸만 버리고 답의 글을 그대로 검사해 보인다. 상품 등록 도우미는 전과 같다 (실제 매일 점검의 재고 대사)")
    void draftsOfAnotherAgent() {
        Outcome recon = new Outcome("recon_runs", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 28, 2, 35), List.of(Map.of("runId", 1013, "comparedCnt", 6, "differenceCnt", 4)), Map.of(), Map.of(), 1, false);
        Rules check = new Rules(List.of("SYS_BATCH:READ"), Map.of("differenceCnt", "차이"), Map.of(), Map.of("recon_runs", "재고 대사"), true), writes = new Rules(List.of("PRD_STYLE:WRITE"), Map.of(), Map.of("summaryDesc", new DraftField("요약 설명", 333)), Map.of(), true),
                shop = new Rules(List.of(), Map.of(), Map.of(), Map.of(), false);
        String draft = ",\"drafts\":[{\"field\":\"summaryDesc\",\"value\":\"Zorblax 987\"}]}";
        AiAnswer a = AiAnswerReader.read("{\"text\":\"마지막 재고 대사에서 찾은 차이는 4건입니다.\"" + draft, "재고 대사는?", Map.of("r1", recon), check);
        assertThat(a.text()).contains("차이는 4건입니다").doesNotContain("등록 내용", "초안", "Zorblax");
        assertThat(a.drafts()).isEmpty();
        assertThat(a.missingParts()).isEmpty();
        AiAnswer wrong = AiAnswerReader.read("{\"text\":\"마지막 재고 대사에서 찾은 차이는 4건입니다. 비교한 것은 987건입니다.\"" + draft, "재고 대사는?", Map.of("r1", recon), check);
        assertThat(wrong.text()).as("버린 초안의 수는 근거가 아니다").contains("4건").doesNotContain("987", "등록 내용");
        assertThat(AiAnswerReader.read("{\"text\":\"요약 설명 초안입니다.\"" + draft, "써 줘", Map.of("r1", recon), writes).text()).as("상품 등록 도우미").contains("상품의 등록 내용을 읽지 않아");
        for (Map.Entry<String, Rules> who : Map.of("Which size would you like?", shop, "마지막 재고 대사에서 찾은 차이는 4건입니다.", check).entrySet()) {
            AiAnswer with = AiAnswerReader.read("{\"text\":\"" + who.getKey() + "\"" + draft, "?", Map.of("r1", recon), who.getValue());
            assertThat(with).as("초안 칸이 빈 답과 똑같다: " + who.getKey()).isNotNull().isEqualTo(AiAnswerReader.read("{\"text\":\"" + who.getKey() + "\",\"drafts\":[]}", "?", Map.of("r1", recon), who.getValue()));
        }
    }

    @Test
    @DisplayName("초안은 허용한 칸과 길이만, 상품은 이번에 찾은 품번만 남는다")
    void draftsAndProducts() {
        Outcome style = new Outcome("style_info", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 10, 0), List.of(Map.of("styleNo", "MW26FWCT101", "notice", Map.of("제품 소재", "Wool"))), Map.of(), Map.of(), 1, false);
        AiAnswer a = AiAnswerReader.read("""
                {"text":"초안입니다","drafts":[{"field":"META_DESC","value":"Warm wool coat"},{"field":"META_DESC","value":"This one is far too long to fit"},{"field":"PRICE","value":"x"}],
                 "products":[{"styleNo":"MW26FWCT101","why":"3 colours"},{"styleNo":"MW26FWCT999","why":"x"}]}""", "", Map.of("r2", R2, "r3", style), RULES);
        assertThat(a.drafts()).extracting(d -> d.label() + "=" + d.value()).containsExactly("메타 설명=Warm wool coat");
        assertThat(a.products()).extracting(p -> p.styleNo()).containsExactly("MW26FWCT101");
        assertThat(a.missingParts()).containsExactly("초안 일부");
    }

    @Test
    @DisplayName("E11: 실제로 적용한 조회 기간과 그 날수는 답에 쓸 수 있고, 기간 밖의 날짜나 다른 날수는 안 된다")
    void conditionsAreEvidence() {
        Outcome sales = new Outcome("sales_stat", null, Map.of(), null, null, null, LocalDateTime.of(2027, 1, 30, 10, 0), List.of(Map.of("netSales", 450000)), Map.of("netSales", 450000),
                Map.of("from", "2026-11-29", "to", "2026-12-08", "channel", "전체"), 1, false);
        java.util.function.Function<String, AiAnswer> r = t -> AiAnswerReader.read("{\"text\":\"" + t + "\"}", "매출 알려줘", Map.of("r1", sales), RULES);
        for (String ok : List.of("2026-11-29부터 2026-12-08까지 순매출은 450000원입니다.", "11월 29일부터 12월 8일까지 450,000원", "10일 동안 450,000원"))
            assertThat(r.apply(ok)).as(ok).isNotNull();
        for (String no : List.of("2026-11-28부터 450000원", "14일 동안 450,000원")) assertThat(r.apply(no)).as(no).isNull();
        Outcome odd = new Outcome("sales_stat", null, Map.of(), null, null, null, LocalDateTime.of(2027, 1, 30, 10, 0), List.of(), Map.of(), Map.of("from", "2026-11-29T00:00", "to", "전체"), 0, false);
        assertThat(AiAnswerReader.read("{\"text\":\"자료가 없습니다.\"}", "매출 알려줘", Map.of("r1", odd), RULES)).as("날짜로 읽을 수 없는 조건").isNotNull();
    }

    @Test
    @DisplayName("E10: 출처에는 도구 이름이, 화면 칸에는 화면 이름이 나간다. 묶음 칸을 고른 표는 뺀다")
    void namesInTables() {
        Outcome run = new Outcome("supply_deadlines", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 10, 0),
                List.of(Map.of("orderNo", "A1", "screen", "STOCKS", "list", List.of(Map.of("x", 1)))), Map.of(), Map.of(), 1, false);
        java.util.function.Function<String, AiAnswer> r = c -> AiAnswerReader.read("{\"text\":\"보세요\",\"tables\":[{\"ref\":\"r1\",\"columns\":[\"" + c + "\"],\"rows\":[0]}]}", "", Map.of("r1", run), RULES);
        assertThat(r.apply("screen").tables().getFirst().rows()).containsExactly(List.of("재고 목록"));
        assertThat(r.apply("screen").sources()).extracting(s -> s.label()).containsExactly("공급 기한");
        assertThat(r.apply("list").tables()).isEmpty();
    }

    @Test
    @org.junit.jupiter.api.DisplayName("줄마다 상세 화면 : 서버가 번호로 주소를 만든다. 그 메뉴를 볼 수 없거나, 번호의 모양이 다르거나, 재고 대사의 실행 번호면 주소가 없다")
    void rowPaths() {
        var rows = java.util.List.<Map<String, Object>>of(com.shop.ai.tool.AiTool.row("orderNo", "20261209-AB12CD", "runId", 7L), com.shop.ai.tool.AiTool.row("orderNo", "../admin", "runId", 8L));
        java.util.function.BiFunction<String, java.util.List<String>, java.util.List<String>> paths = (tool, menus) -> AiAnswerReader.read("{\"text\":\"확인하세요.\",\"tables\":[{\"ref\":\"r1\",\"title\":\"\",\"columns\":[\"orderNo\"],\"rows\":[0,1]}]}", "",
                Map.of("r1", new com.shop.ai.tool.AiToolGate.Outcome(tool, null, Map.of(), null, null, null, java.time.LocalDateTime.of(2026, 12, 9, 10, 0), rows, Map.of(), Map.of(), 2, false)),
                new AiAnswerReader.Rules(menus, Map.of(), Map.of(), Map.of(), true)).tables().getFirst().rowPaths();
        org.assertj.core.api.Assertions.assertThat(paths.apply("supply_deadlines", java.util.List.of("ORD_ORDER:READ"))).containsExactly("/orders/20261209-AB12CD", null);
        org.assertj.core.api.Assertions.assertThat(paths.apply("batch_runs", java.util.List.of("SYS_BATCH:READ"))).containsExactly("/batches/runs/7", "/batches/runs/8");
        org.assertj.core.api.Assertions.assertThat(paths.apply("recon_runs", java.util.List.of("SYS_BATCH:READ", "INV_STOCK:READ"))).isNull();
        org.assertj.core.api.Assertions.assertThat(paths.apply("supply_deadlines", java.util.List.of("ORD_ORDER:WRITE"))).isNull();
    }

    @Test
    @DisplayName("일반 설명: 사이즈를 권하거나 고객 한 사람에게 하는 말은 빼고, 옷과 모델을 설명하는 글은 둔다 (치수-한계 B)")
    void generalExplanation() {
        Rules general = new Rules(List.of(), Map.of(), Map.of(), Map.of(), false, true);
        Outcome o = new Outcome("product_info", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 10, 0), List.of(Map.of("styleNo", "MW26FWCT101", "cm", 58, "heightCm", 188, "a", 96, "b", 175)), Map.of(), Map.of(), 1, false);
        java.util.function.Function<String, AiAnswer> r = s -> AiAnswerReader.read("{\"text\":\"" + s + "\"}", "[상품 MW26FWCT101]\n", Map.of("r1", o), general);
        for (String s : List.of("Choose size M.", "Take the M.", "We suggest M.", "Pick a medium.", "Order one size up.", "Size up for a looser look.", "Take your usual size.", "It runs true to size.", "M fits most people.", "M should be fine for you.",
                "For a 96 cm chest, M is a good choice.", "If you are 175 cm tall, L works well.", "You will want an L.", "Most shoppers choose M.", "The cut is relaxed. Go for L.")) assertThat(r.apply(s).text()).as(s).doesNotContain(s).startsWith("No fit is listed");   // 버린 자리는 서버가 상품 자료로 쓴다 (SizeFactsTest)
        for (String s : List.of("The model is 188 cm and wears M.", "Size M: chest 58 cm.", "Lay a coat you like flat.", "The relaxed cut leaves room for layers.", "It has a large front pocket.", "The fit is relaxed and the collar is wide.")) assertThat(r.apply(s).text()).as(s).isEqualTo(s);
    }
}
