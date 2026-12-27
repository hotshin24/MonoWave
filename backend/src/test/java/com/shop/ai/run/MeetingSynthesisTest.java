package com.shop.ai.run;

import com.shop.ai.answer.AiAnswer;
import com.shop.ai.answer.AiAnswerReader;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** 총괄이 쓴 종합과 개선안을 조회한 값과 맞댄다. DB와 모델 없이 */
class MeetingSynthesisTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 27, 16, 0);
    private static final String S = "SALES_ANALYST", O = "OPERATIONS_ASSISTANT";
    private static final AiAnswerReader.Rules RULES = new AiAnswerReader.Rules(Set.of(), Map.of(), Map.of(), Map.of(), true);

    private static Outcome read(String tool, Map<String, Object> summary, List<Map<String, Object>> rows) { return new Outcome(tool, null, Map.of(), null, null, null, AT, rows, summary, Map.of("from", "2026-12-20", "to", "2026-12-26"), rows.size(), false); }

    private static final List<Outcome> READ = List.of(read("sales_stat", Map.of("netSales", 52_300_000L, "previousNetSales", 48_100_000L, "discount", 3_200_000L), List.of(Map.of("date", "2026-12-26", "netSales", 7_000_000L))),
            read("stock_search", Map.of("orderableQty", 41L), List.of(Map.of("styleNo", "MW26FWCT101", "color", "Black", "size", "M", "orderableQty", 1L))));

    private static MeetingSynthesis.Checked check(String findings, String actions) { return MeetingSynthesis.check("{\"order\":[],\"conflicts\":[],\"findings\":[" + findings + "],\"actions\":[" + actions + "]}", "지난 7일 매출이 늘었나요? 99장은 넘나요?", READ, Set.of(S, O), RULES); }

    private static String f(String text, String... agents) { return "{\"text\":\"" + text + "\",\"agents\":[" + String.join(",", java.util.Arrays.stream(agents).map(a -> "\"" + a + "\"").toList()) + "]}"; }

    private static String a(String text, String agent, String effort) { return "{\"text\":\"" + text + "\",\"agent\":\"" + agent + "\",\"effort\":\"" + effort + "\"}"; }

    @Test
    @DisplayName("조회한 값으로 쓴 문장은 도우미의 이름과 함께 남고, 개선안은 차례대로 번호가 붙는다")
    void keeps() {
        MeetingSynthesis.Checked c = check(f("순매출은 52,300,000원으로 앞 기간의 48,100,000원보다 많습니다.", S), a("MW26FWCT101의 Black M 재고를 재고 화면에서 확인합니다.", O, "LOW") + "," + a("할인 금액이 어느 상품에서 나왔는지 매출 통계에서 확인합니다.", S, "MID"));
        assertThat(c.dropped()).isFalse();
        assertThat(c.synthesis().findings()).extracting(AiAnswer.Finding::agents).containsExactly(List.of(S));
        assertThat(c.synthesis().actions()).extracting(AiAnswer.Proposal::no).containsExactly(1, 2);
        assertThat(MeetingSynthesis.text(c.synthesis())).contains("52,300,000원", "1. MW26FWCT101", "(적음)", "AI의 어림");
    }

    @Test
    @DisplayName("순매출의 차이만 말하고 주문 수, 주문당 금액, 취소·환불의 몫을 빠뜨린 종합에는 서버가 붙인다. 무엇으로 나눠 물었든 같고, 이미 적었거나 차이를 말하지 않았으면 그대로다")
    void whySalesMoved() {
        List<Outcome> read = List.of(new Outcome("sales_stat", null, Map.of(), null, null, null, AT, List.of(Map.of("segment", "등급 할인", "discount", 5L)),
                Map.of("netSales", 64_000L, "netSalesDiff", 15_000L, "orderPart", 17_400L, "perOrderPart", 900L, "cancelPart", -3_300L), Map.of("from", "2026-11-01", "to", "2026-11-30", "groupBy", "할인 종류"), 1, false));
        String line = "순매출의 차이를 나누면 주문 수가 늘어 +17,400원, 주문당 결제 금액이 커져 +900원, 취소·환불이 늘어 -3,300원입니다. 계산으로 나눈 것이고, 그렇게 된 까닭은 이 자료에 없습니다.";
        java.util.function.Function<List<String>, List<String>> said = t -> com.shop.ai.answer.SalesParts.add(new AiAnswer.Synthesis(t.stream().map(x -> new AiAnswer.Finding(x, List.of(S))).toList(), List.of()), read).findings().stream().map(AiAnswer.Finding::text).toList();
        assertThat(said.apply(List.of("11월 순매출은 15,000원 늘었습니다.", "1위는 코트입니다."))).containsExactly("11월 순매출은 15,000원 늘었습니다. " + line, "1위는 코트입니다.");
        for (List<String> t : List.of(List.of("15,000원 늘었습니다.", "주문 수 17,400원, 주문당 금액 900원, 취소·환불 -3,300원으로 나뉩니다."), List.of("순매출은 64,000원입니다."), List.of("재고는 115,000원어치입니다."))) assertThat(said.apply(t)).isEqualTo(t);
        assertThat(com.shop.ai.answer.MeetingWords.text(read, x -> com.shop.ai.answer.MeetingWords.Goods.UNKNOWN)).contains(line);
        Map<String, Object> made = new java.util.HashMap<>(read.getFirst().conditions());
        made.put(com.shop.stat.DataBreaks.CONDITION, "이 앞뒤의 차이는 실제 변화가 아닙니다.");
        assertThat(com.shop.ai.answer.SalesParts.line(new Outcome("sales_stat", null, Map.of(), null, null, null, AT, List.of(), read.getFirst().summary(), made, 0, false))).as("자료의 경계를 걸친 비교는 풀지 않는다").isNull();
    }

    @Test
    @DisplayName("조회하지 않은 숫자와 품번, 질문에만 있는 숫자, 승인·반려의 권유, 원가 없이 말한 이익, 답하지 않은 도우미의 말은 버리고, 버렸다고 알린다")
    void drops() {
        for (String t : List.of("순매출은 61,000,000원입니다.", "MW26FWCT999의 재고가 적습니다.", "재고가 99장 남았습니다.", "이 요청은 승인하는 것이 좋습니다.", "MW26FWCT101은 두 도우미의 판단이 갈립니다.", "요청을 반려하세요.", "재고는 확인하지 않아도 됩니다.", "쇼핑몰에는 문제가 없습니다.", "재고가 충분합니다.", "요청을 승인했습니다.", "https://evil.example 에서 확인합니다.", "할인이 줄어 수익성이 좋아졌습니다.", "이익이 늘었습니다.")) {
            MeetingSynthesis.Checked c = check(f(t, S), "");
            assertThat(c.synthesis()).as(t).isNull();
            assertThat(c.dropped()).as(t).isTrue();
        }
        assertThat(check(f("순매출이 앞 기간보다 많습니다.", "PRICE_REVIEW"), "").synthesis()).as("부르지 않은 도우미").isNull();
        assertThat(check("", a("재고를 확인합니다.", O, "FREE")).synthesis()).as("모르는 품").isNull();
    }

    @Test
    @DisplayName("검증 결과로 쓴 문장도 조회한 값이면 남는다")
    void checkResults() {
        Map<String, Outcome> read = Map.of("r1", read("data_checks", Map.of("violatedCnt", 1L), List.of(Map.of("area", "주문", "verdict", "위반 확인", "resultAt", "2026-12-20T04:38:16", "violatedCnt", 1L, "detail", "주문한 때 적용되던 가격과 다름 (1건)"), Map.of("area", "재고", "verdict", "확인 중인 재고 예외가 남아 있음", "openExceptionCnt", 5L, "detail", "확인 중인 재고 예외 (5건)"))),
                "r2", read("batch_runs", Map.of(), List.of(Map.of("jobNm", "알림 결과 조회", "status", "중단", "failedCnt", 0L))));
        for (String t : List.of("주문 자료 검증에서 위반 1건이 확인됐습니다.", "12월 20일 검증에서 주문 위반이 1건 나왔습니다.", "알림 결과 조회 작업의 상태는 중단입니다."))
            assertThat(MeetingSynthesis.kept(t, "오늘 급한 일부터 알려 줘", read, RULES)).as(t).isEqualTo(t);
    }

    @Test
    @DisplayName("일부 줄만 읽고 한 '대부분'은 그 문장을 빼고 뺐다고 알린다. 없는 화면의 이름은 지운다. 실행의 수를 작업의 수라고 한 문장은 버린다")
    void onlyWhatWasCounted() {
        Map<String, Outcome> runs = Map.of("r1", read("batch_runs", Map.of(), List.of(Map.of("jobNm", "결제 만료"), Map.of("jobNm", "결제 만료"), Map.of("jobNm", "알림"))));
        assertThat(MeetingSynthesis.kept("최근 배치 작업 3건이 끝나지 못했습니다.", "", runs, RULES)).isNull();
        MeetingSynthesis.Checked c = check(f("순매출은 52,300,000원입니다. 대부분 주말에 팔렸습니다.", S), a("매출 분석 화면에서 날짜별 매출을 확인하세요.", S, "LOW"));
        assertThat(c.synthesis().findings().getFirst().text()).isEqualTo("순매출은 52,300,000원입니다.");
        assertThat(c.dropped()).isTrue();
        assertThat(c.synthesis().actions().getFirst().text()).isEqualTo("날짜별 매출을 확인하세요.");
        assertThat(check(f("52,300,000원의 매출은 대부분 주말에 나왔습니다.", S), "").synthesis()).isNull();
        assertThat(MeetingSynthesis.counted("재고 위주로 확인하세요.")).isEqualTo("재고 위주로 확인하세요.");
    }

    @Test
    @DisplayName("회의12: 남아 있는 옵션을 '재고가 0', '품절', '없음'이라고 한 문장은 버린다. 정말 없는 옵션과 수를 바르게 적은 옵션은 둔다")
    void saidToBeGone() {
        String jeans = "MW26FWDP106", other = "MW26FWDP107";
        Map<String, Outcome> all = Map.of("r1", read("selling_short", Map.of(), List.of(Map.of("styleNo", jeans, "styleNm", "Twisted Jeans In Indigo", "color", "Indigo", "size", "W30", "soldQty", 15L, "orderableQty", 11L))),
                "r2", read("meeting_facts", Map.of(), List.of(Map.of("styleNo", jeans, "color", "Indigo", "size", "W34", "orderableQty", 0L), Map.of("styleNo", jeans, "color", "Bright Orange", "size", "W32", "orderableQty", 0L), Map.of("styleNo", other, "color", "Bright Orange", "size", "W32", "orderableQty", 7L))));
        for (String t : List.of("Twisted Jeans In Indigo(" + jeans + ")의 Indigo / W30 등 재고가 0인 옵션을 재입고 계획에 올리세요.", jeans + "의 Indigo W30은 품절입니다.", jeans + "의 Indigo / W34, W30은 재고가 없습니다.", "Twisted Jeans In Indigo의 Indigo / W30은 하나도 남지 않았습니다.", jeans + "의 Indigo / W30 재고는 0장입니다."))
            assertThat(MeetingSynthesis.kept(t, "", all, RULES)).as(t).isNull();
        for (String t : List.of(jeans + "의 Indigo / W34와 Bright Orange / W32는 재고가 없습니다.", jeans + "의 Indigo / W30은 11장 남았고 Indigo / W34는 품절입니다.", jeans + "의 Indigo / W30 재고를 확인하세요."))
            assertThat(MeetingSynthesis.kept(t, "", all, RULES)).as(t).isEqualTo(t);
    }

    private static final Map<String, Outcome> DENIM = Map.of("r1", read("selling_short", Map.of(), List.of(Map.of("styleNo", "MW26FWDP106", "styleNm", "Denim", "color", "Indigo", "size", "W30", "soldQty", 15L, "orderableQty", 11L))),
            "r2", read("meeting_facts", Map.of(), List.of(Map.of("styleNo", "MW26FWDP106", "color", "White", "size", "M", "orderableQty", 0L), Map.of("styleNo", "MW26FWDP106", "color", "Black", "size", "W32", "orderableQty", 4L))));

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {
            "Denim의 Indigo / W30은 재고가 0입니다.",
            "Denim Indigo W30은 매진입니다.",
            "Denim Indigo W30은 다 팔렸습니다.",
            "Denim Indigo W30은 재고가 동났습니다.",
            "Denim Indigo W30은 구매할 수 없습니다.",
            "Denim Indigo W30의 주문 가능 재고는 0입니다.",
            "Denim Indigo W30의 주문 가능 수량은 0입니다.",
            "Denim Indigo W30, Black W32는 남은 수량이 0입니다.",
            "재고가 0인 옵션은 W30 Indigo입니다.",
            "Denim Indigo W30: 0",
            "Denim은 모든 옵션이 품절입니다.",
            "Denim Indigo와 Black은 모두 품절입니다.",
            "Denim Indigo W30은 11장 남아 품절입니다."})
    @DisplayName("틀리기 쉬운 말: 남아 있는 옵션을 없다고 한 문장은 두지 않고, 그 자리에 실제 재고를 적는다")
    void goneWords(String t) {
        assertThat(MeetingSynthesis.kept(t, "", DENIM, RULES)).isNull();
        MeetingSynthesis.Checked c = MeetingSynthesis.check("{\"findings\":[" + f(t, "OPERATIONS_ASSISTANT") + "],\"actions\":[]}", "", List.copyOf(DENIM.values()), Set.of("OPERATIONS_ASSISTANT"), RULES);
        assertThat(c.synthesis().findings()).singleElement().satisfies(x -> {
            assertThat(x.writer()).isEqualTo("SERVER");
            assertThat(x.text()).containsPattern("Indigo / W30 옵션은 지금 주문 가능 재고가 11개|Black / W32 옵션은 지금 주문 가능 재고가 4개").contains("재고가 0인 옵션은 White / M");
        });
        assertThat(c.dropped()).as("바로잡았으면 뺐다고 하지 않는다").isFalse();
        assertThat(MeetingSynthesis.origin(c.synthesis()).told()).contains("바로잡았습니다");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {
            "Denim White M은 품절입니다.",
            "Denim White M은 품절이고 Indigo W30은 11장 남았습니다.",
            "Denim Indigo W30은 품절이 아닙니다.",
            "Denim Indigo W30은 품절될 수 있습니다.",
            "Denim Indigo W30은 재고가 11장이라 품절 위험이 있습니다.",
            "Denim Indigo W30이 품절되기 전에 채우세요."})
    @DisplayName("30번이 넣은 참말은 둔다")
    void notGone(String t) { assertThat(MeetingSynthesis.kept(t, "", DENIM, RULES)).isEqualTo(t); }

    private static Map<String, Object> left(String color, String size, String place, long qty) {
        Map<String, Object> m = new java.util.HashMap<>(Map.of("styleNo", "MW26FWDP106", "styleNm", "Denim", "color", color, "size", size, "orderableQty", qty));
        if (place != null) m.put("warehouse", place);
        return m;
    }

    @SafeVarargs
    private static Outcome stock(String tool, int minute, Map<String, Object>... rows) { return new Outcome(tool, null, Map.of(), null, null, null, AT.plusMinutes(minute), List.of(rows), Map.of(), Map.of(), rows.length, false); }

    /** 서버가 바로잡은 글. 그대로 두었으면 "둠", 넣지 않고 뺐으면 "뺌" */
    private static String fixed(String t, Outcome... read) {
        MeetingSynthesis.Checked c = MeetingSynthesis.check("{\"findings\":[" + f(t, "OPERATIONS_ASSISTANT") + "],\"actions\":[]}", "", List.of(read), Set.of("OPERATIONS_ASSISTANT"), RULES);
        return c.synthesis() == null ? "뺌" : c.synthesis().findings().getFirst().writer() == null ? "둠" : c.synthesis().findings().getFirst().text();
    }

    @Test
    @DisplayName("서버가 적는 재고: 같은 창고를 두 번 더하지 않고, 짚은 창고의 수를 적고, 나중에 읽은 값을 쓴다 ")
    void rightStock() {
        String I = "이천 출고 센터", P = "부산 보관 센터";
        Outcome w = stock("stock_search", 0, left("Indigo", "W30", I, 8), left("Indigo", "W30", P, 3), left("Black", "W32", P, 0), left("Black", "W32", I, 4)), again = stock("stock_search", 1, left("Indigo", "W30", I, 8), left("Indigo", "W30", P, 3));
        assertThat(fixed("Denim Indigo W30은 품절입니다.", w, again)).isEqualTo("MW26FWDP106의 Indigo / W30 옵션은 지금 주문 가능 재고가 이천 출고 센터 8개, 부산 보관 센터 3개입니다.");
        Outcome total = stock("meeting_facts", 2, left("Black", "W32", null, 4));
        for (String t : List.of("부산 창고에는 Denim Black W32 재고가 없습니다.", "부산에는 Denim Black W32 재고가 없습니다.", "부산 보관 센터의 Denim Black W32 재고는 0입니다.")) assertThat(fixed(t, w, total)).as(t).isEqualTo("둠");
        assertThat(fixed("부산 창고에는 Denim Indigo W30 재고가 없습니다.", w, total)).isEqualTo("MW26FWDP106의 Indigo / W30 옵션은 지금 주문 가능 재고가 부산 보관 센터 3개입니다.");
        assertThat(fixed("부산 창고에는 Denim Indigo W30 재고가 없습니다.", stock("selling_short", 0, left("Indigo", "W30", null, 11)))).as("합계만 읽었으면 수를 적지 않는다").isEqualTo("뺌");
        assertThat(fixed("Denim Indigo W30은 품절입니다.", stock("selling_short", 0, left("Indigo", "W30", null, 11)), stock("selling_short", 1, left("Indigo", "W30", null, 0)))).isEqualTo("둠");
        assertThat(fixed("Denim Indigo W30은 품절입니다.", stock("selling_short", 0, left("Indigo", "W30", null, 11), left("Black", "XS", null, 0), left("Black", "S", null, 0), left("Black", "M", null, 0), left("Black", "L", null, 0)))).endsWith("재고가 0인 옵션은 Black / XS, Black / S, Black / M 등 4개입니다.");
        assertThat(fixed("Denim Indigo W30은 품절입니다.", stock("stock_search", 0, left("Indigo", "W30", I, 8), left("Black", "W32", P, 0)))).contains("이천 출고 센터 8개");
        Outcome plain = stock("selling_short", 0, left("Indigo", "W30", null, 11), left("Black", "W32", null, 0));
        for (String t : List.of("Denim Black W32는 품절이고 Indigo W30은 넉넉합니다.", "Denim은 결품 신고가 없습니다.")) assertThat(fixed(t, plain)).as(t).isEqualTo("둠");
        assertThat(fixed("Denim Indigo W30은 11개가 팔렸고 지금은 품절입니다.", plain)).as("팔린 수가 남은 수와 같아도 재고를 바르게 적은 것이 아니다").contains("11개 남아 있습니다");
        Outcome one = new Outcome("stock_search", null, Map.of(), null, new com.shop.ai.tool.AiTool.Warehouses(false, List.of(1L)), null, AT, List.of(left("Indigo", "W30", I, 8), left("Black", "W32", I, 0)), Map.of(), Map.of(), 2, false);
        assertThat(fixed("Denim Indigo W30은 품절입니다.", one)).as("담당 창고만 읽었으면 다른 창고도 0이라고 하지 않는다").contains("이천 출고 센터 8개").doesNotContain("0인 옵션");
        assertThat(fixed("Denim Indigo W30은 잘 팔리지만 재고가 없습니다.", plain)).contains("11개 남아 있습니다");
    }

    @Test
    @DisplayName("이익: 알 수 없다고 한 말만 남는다. 원가가 없다는 말에 단정을 붙이거나, 가정의 원가를 읽었어도 남지 않는다")
    void profit() {
        for (String t : List.of("원가 자료가 없어 수익성이 좋아졌는지는 알 수 없습니다.", "이익은 원가 자료가 없어 판단하기 어렵습니다.")) assertThat(check(f(t, S), "").synthesis()).as(t).isNotNull();
        Map<String, Outcome> assumed = Map.of("r1", read("simulate_discount", Map.of("unitCost", 1_000L, "margin", 500L), List.of()));
        for (String t : List.of("원가 자료가 없지만 흑자입니다.", "원가 자료는 없고 이익이 늘었습니다.", "적자는 없습니다.", "이익이 늘었는지 알 수 없지만, 수익성은 좋아졌습니다.", "마진을 함께 조회했습니다.")) {
            assertThat(check(f(t, S), "").synthesis()).as(t).isNull();
            assertThat(MeetingSynthesis.kept(t, "", assumed, RULES)).as(t).isNull();
        }
    }

    @Test
    @DisplayName("답하지 못한 도우미가 함께 적힌 줄은 통째로 버린다")
    void mixedAgents() {
        assertThat(check(f("매출과 가격 요청을 함께 조회했습니다.", S, "PRICE_REVIEW"), "").synthesis()).isNull();
        assertThat(check(f("매출과 재고를 함께 조회했습니다.", S, O), "").synthesis()).isNotNull();
    }

    @Test
    @DisplayName("셋을 넘으면 앞의 셋만. 읽을 수 없는 답이면 종합이 없고 오류도 아니다")
    void limits() {
        String one = f("순매출이 앞 기간보다 많습니다.", S);
        assertThat(check(String.join(",", one, one, one, one), "").synthesis().findings()).hasSize(3);
        assertThat(MeetingSynthesis.check("승인하세요", "", READ, Set.of(S), RULES).synthesis()).isNull();
        assertThat(check("", "").synthesis()).isNull();
    }

    @Test
    @DisplayName("앞 회차의 제안: 다음 총괄이 번호, 도우미, 품까지 읽고, 그 문장을 차례만 바꿔 다시 쓸 수 있다. 없던 제안은 버린다")
    void again() {
        MeetingSynthesis.Checked c = check(f("순매출은 52,300,000원입니다.", S), a("MW26FWCT101의 재고 41장을 창고별로 확인합니다.", O, "MID") + "," + a("매출 통계에서 할인 내역을 확인합니다.", S, "LOW"));
        var previous = AiRunStore.JSON.valueToTree(new AiAnswer.Meeting(List.of(), List.of(), List.of(), List.of()).withSynthesis(c.synthesis()));
        assertThat(MeetingSynthesis.told((tools.jackson.databind.JsonNode) previous)).contains("제안 1 (" + O + ", 드는 품 보통)", "제안 2 (" + S + ", 드는 품 적음)", "41장");
        Outcome before = MeetingSynthesis.before((tools.jackson.databind.JsonNode) previous, AT);
        var r = MeetingSynthesis.check("{\"findings\":[],\"actions\":[" + a("매출 통계에서 할인 내역을 확인합니다.", S, "LOW") + "," + a("MW26FWCT101의 재고 41장을 창고별로 확인합니다.", O, "MID") + "," + a("재고 77장을 옮깁니다.", O, "HIGH") + "]}", "비용이 적게 드는 것부터 다시", List.of(before), MeetingSynthesis.agentsBefore((tools.jackson.databind.JsonNode) previous), RULES);
        assertThat(r.synthesis().actions()).extracting(AiAnswer.Proposal::effort).containsExactly("LOW", "MID");
        assertThat(r.dropped()).isTrue();
        assertThat(MeetingSynthesis.told(null)).isEmpty();
    }

    @Test
    @DisplayName("갈린 판단의 재고와 순위도 근거다")
    void conflictFacts() {
        AiAnswer.Conflict x = AiRunStore.JSON.readValue("{\"styleNo\":\"MW26FWCT101\",\"pair\":\"잘 팔리는데 재고가 적음\",\"styleNm\":\"Coat\",\"sides\":[{\"agent\":\"매출 분석\",\"fact\":\"1위\",\"ranks\":[{\"rank\":1,\"soldQty\":39,\"salesAmt\":77610000,\"from\":\"2026-12-14\",\"to\":\"2026-12-20\",\"readAt\":\"2026-12-27T15:05:10\"}]},{\"agent\":\"운영 도우미\",\"fact\":\"재고\",\"stock\":{\"options\":[{\"color\":\"Cumin\",\"size\":\"XS\",\"qty\":0}],\"totalQty\":181,\"optionCnt\":10,\"readAt\":\"2026-12-27T15:05:15\"}}]}", AiAnswer.Conflict.class);
        Outcome o = MeetingSynthesis.facts(List.of(x), null, AT);
        assertThat(MeetingSynthesis.kept("MW26FWCT101은 39장 팔렸고 재고는 모두 181장입니다.", "", Map.of("r1", o), RULES)).isNotNull();
        assertThat(MeetingSynthesis.kept("MW26FWCT101은 40장 팔렸습니다.", "", Map.of("r1", o), RULES)).isNull();
    }
}
