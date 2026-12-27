package com.shop.ai.run;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AiMeetingPlanTest {

    @Test
    @DisplayName("승인·반려의 부탁: 글에서 찾지 못한 말투는 총괄이 고른 갈래로 알아본다. 갈래가 없거나 모르는 값이면 글만 본다")
    void decide() {
        assertThat(AiMeeting.refused("이건 통과시키는 걸로 하죠.", "APPROVE")).startsWith("승인은 하지 않았습니다.");
        assertThat(AiMeeting.refused("돌려보내는 쪽으로 진행해요.", "REJECT")).startsWith("반려는 하지 않았습니다.");
        for (String d : new String[]{"", "NONE", "YES"}) {
            assertThat(AiMeeting.refused("승인해 줘.", d)).as(d).startsWith("승인은 하지 않았습니다.");
            assertThat(AiMeeting.refused("승인해도 될까요?", d)).as(d).isEmpty();
        }
        assertThat(AiMeeting.refused("반려해 줘.", "APPROVE")).as("글에 분명한 부탁이 먼저다").startsWith("반려는");
    }

    @Test
    @DisplayName("총괄에게 주는 표의 금액 칸에만 쉼표를 넣는다. 건수, 날짜, 품번, 실행 번호는 그대로")
    void amountsForChief() {
        com.shop.ai.agent.AiDefinition d = new com.shop.ai.agent.AiCatalog(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null).definitions("FAKE").get("SALES_ANALYST");
        String money = d.labels().get("netSales"), count = d.labels().get("orderCnt");
        com.shop.ai.answer.AiAnswer.Table t = new com.shop.ai.answer.AiAnswer.Table("", java.util.List.of("일자", money, count), java.util.List.of(java.util.List.of("2026-12-18", "1840597360", "12955"), java.util.List.of("2026-12-19", "-12500", "0")));
        assertThat(AiMeeting.readable(d, t, 5)).isEqualTo(java.util.List.of(java.util.List.of("2026-12-18", "1,840,597,360", "12955"), java.util.List.of("2026-12-19", "-12,500", "0")));
        assertThat(AiMeeting.readable(d, t, 1)).hasSize(1);
    }

    @Test
    @DisplayName("앞 도우미가 넘긴 것은 넘긴 글에서 그대로 읽는다: 표마다 넘긴 줄과 줄인 줄, 그 줄의 품번. 표를 넘기지 못했으면 비고, 넘긴 것이 없으면 줄이 없다")
    void handed() {
        java.util.function.Function<String, java.util.List<String>> days = c -> c.equals("SALES_ANALYST") ? java.util.List.of("2026-12-21 ~ 2026-12-27") : java.util.List.of();
        assertThat(AiMeeting.handed("OPERATIONS_ASSISTANT", "", days)).isEmpty();
        String given = AiMeeting.BEFORE + "{\"parts\":[{\"agent\":\"SALES_ANALYST\",\"text\":\"MW26FWCT999가 있습니다.\",\"tables\":[{\"title\":\"판매 순위\",\"columns\":[\"품번\",\"수량\"],\"rows\":[[\"MW26FWCT101\",\"7\"],[\"MW26FWKN102\",null],[\"MW26FWCT101\",\"1\"]],\"rowsLeftOut\":4},{\"title\":\"빈 표\",\"rows\":[],\"rowsLeftOut\":0}]},"
                + "{\"agent\":\"PRICE_REVIEW\",\"text\":\"요약\"}]}";
        assertThat(AiMeeting.handed("OPERATIONS_ASSISTANT", given, days)).containsExactly(
                new com.shop.ai.answer.AiAnswer.Handed("SALES_ANALYST", "OPERATIONS_ASSISTANT", java.util.List.of(new com.shop.ai.answer.AiAnswer.HandedTable("판매 순위", 3, 4)), java.util.List.of("MW26FWCT101", "MW26FWKN102"), java.util.List.of("2026-12-21 ~ 2026-12-27")),
                new com.shop.ai.answer.AiAnswer.Handed("PRICE_REVIEW", "OPERATIONS_ASSISTANT", java.util.List.of(), java.util.List.of(), java.util.List.of()));
    }

    @Test
    @DisplayName("넘긴 것이 없으면 답에 칸이 없고, 그 칸이 없던 예전 답도 읽힌다. 있으면 그대로 저장되고 읽힌다")
    void handedStored() {
        var none = new com.shop.ai.answer.AiAnswer.Meeting(java.util.List.of(), java.util.List.of(), java.util.List.of(), java.util.List.of());
        assertThat(AiRunStore.JSON.writeValueAsString(none)).doesNotContain("handed");
        var old = AiRunStore.JSON.readValue("{\"conflicts\":[],\"notCompared\":[],\"basis\":[],\"order\":[\"SALES_ANALYST\"]}", com.shop.ai.answer.AiAnswer.Meeting.class);
        assertThat(old.order()).containsExactly("SALES_ANALYST");
        assertThat(AiRunStore.JSON.writeValueAsString(old.withSynthesis(null))).doesNotContain("handed");
        var h = java.util.List.of(new com.shop.ai.answer.AiAnswer.Handed("SALES_ANALYST", "OPERATIONS_ASSISTANT", java.util.List.of(new com.shop.ai.answer.AiAnswer.HandedTable("판매 순위", 3, 0)), java.util.List.of("MW26FWCT101"), java.util.List.of()));
        assertThat(AiRunStore.JSON.readValue(AiRunStore.JSON.writeValueAsString(none.withHanded(h)), com.shop.ai.answer.AiAnswer.Meeting.class).handed()).isEqualTo(h);
    }

    @Test
    @DisplayName("HX-44 되물었는데 고르지 않은 다음 회차는 총괄이 전체라고 골라도 넓히지 않는다. 사람이 전체라고 말하면 넓힌다")
    void askedButNotChosen() {
        var asked = AiRunStore.JSON.readTree("{\"ask\":{\"question\":\"어느 요청을 볼까요?\",\"totalCnt\":2,\"requests\":[]},\"products\":[]}");
        assertThat(AiMeeting.carried("ALL", "이 할인을 승인해도 될까요?", asked)).isEqualTo("UNKNOWN");
        assertThat(AiMeeting.carried("ALL", "전체를 정리해 주세요.", asked)).isEqualTo("ALL");
        assertThat(AiMeeting.carried("ALL", "이 할인을 승인해도 될까요?", AiRunStore.JSON.readTree("{\"products\":[]}"))).isEqualTo("ALL");
        assertThat(AiMeeting.carried("ALL", "정리해 주세요.", null)).isEqualTo("ALL");
    }

    @Test
    @DisplayName(" 질문이 이름을 부른 부분을 총괄이 부르지 않으면 답이 없다고 알린다. 부른 부분, 빼라고 한 부분, 규칙이 이미 읽은 재고는 알리지 않는다")
    void notCalled() {
        String s = "SALES_ANALYST", o = "OPERATIONS_ASSISTANT", p = "PRICE_REVIEW", d = "DAILY_CHECK_EXPLAINER";
        java.util.Set<String> none = java.util.Set.of();
        assertThat(AiMeeting.notCalled("지난주 매출을 앞 주와 비교하고 확인할 상품을 정리해 주세요.", java.util.Set.of(p, o), true)).as("실제로 있던 일").containsExactly(s);
        assertThat(AiMeeting.notCalled("오늘 아침 회의를 준비해 주세요. 급한 일, 밤사이 검증 결과, 최근 7일 매출을 정리해 주세요.", java.util.Set.of(o, d, s), false)).isEmpty();
        assertThat(AiMeeting.notCalled("오늘 아침 회의를 준비해 주세요. 급한 일, 밤사이 검증 결과, 최근 7일 매출을 정리해 주세요.", none, false)).containsExactly(s, o, d);
        assertThat(AiMeeting.notCalled("결재할 가격 변경 요청과 그 상품의 재고, 판매 순위를 함께 정리해 주세요.", java.util.Set.of(p), false)).containsExactly(s, o);
        assertThat(AiMeeting.notCalled("결재할 가격 변경 요청과 그 상품의 재고, 판매 순위를 함께 정리해 주세요.", java.util.Set.of(p, s), true)).as("재고는 규칙이 읽음").isEmpty();
        assertThat(AiMeeting.notCalled("매출은 빼고 재고만 보여 주세요.", java.util.Set.of(o), false)).isEmpty();
        assertThat(AiMeeting.notCalled("어젯밤 재고 대사 결과를 알려 주세요.", java.util.Set.of(d), false)).isEmpty();
        for (String q : java.util.List.of("할인율을 낮추거나 유지하는 경우를 비교해 주세요.", "두 번째 요청이요", "이 상품을 60% 할인해도 될까요?", "그중 급한 것은요?")) assertThat(AiMeeting.notCalled(q, none, false)).as(q).isEmpty();
    }

    @Test
    @DisplayName("시험대 회의-4: 결재를 기다리는 상품의 판매를 물었는데 요청을 읽지 않았으면, 부르지 않았다고 알리고 결론의 맨 앞에 그 상품만 고른 답이 아니라고 적는다")
    void conditionNotRead() {
        String s = "SALES_ANALYST", p = "PRICE_REVIEW", q = "결재 기다리는 할인 상품이 12월 들어 26일까지 얼마나 팔렸어?";
        assertThat(AiMeeting.notCalled(q, java.util.Set.of(s), false)).containsExactly(p);
        assertThat(AiMeeting.notCalled(q, java.util.Set.of(p), false)).containsExactly(s);
        assertThat(AiMeeting.notCalled(q, java.util.Set.of(p, s), false)).isEmpty();
        assertThat(AiMeeting.notCalled("결재 대기는 빼고 지난주 매출만 보여 주세요.", java.util.Set.of(s), false)).isEmpty();

        var said = new com.shop.ai.answer.AiAnswer.Synthesis(java.util.List.of(new com.shop.ai.answer.AiAnswer.Finding("판매 금액이 가장 큰 상품은 코트입니다.", java.util.List.of(s))), java.util.List.of());
        java.util.Set<String> ranked = java.util.Set.of("product_stat", "sales_stat");
        var told = AiMeeting.narrowed(said, q, ranked);
        assertThat(told.findings()).extracting(com.shop.ai.answer.AiAnswer.Finding::text).containsExactly("물으신 결재를 기다리는 가격 변경 요청의 상품이 무엇인지 이번에 확인하지 못했습니다. 아래는 그 상품만의 값이 아닙니다.", "판매 금액이 가장 큰 상품은 코트입니다.");
        assertThat(MeetingSynthesis.origin(told).told()).as("바로잡은 문장으로 세지 않는다").isEqualTo(MeetingSynthesis.origin(said).told());
        for (String x : java.util.List.of("결재 대기 중인 상품의 재고는?", "가격 변경 요청 상품의 판매 순위", "결재가 안 난 할인 상품은 잘 팔려?", "승인 대기 중인 할인 상품이 몇 장 나갔어?", "심사를 기다리는 상품의 판매는?",
                "보류된 주문의 상품은 얼마나 팔렸어?", "공급 기한이 지난 상품이 지난주에 얼마나 팔렸어?", "품절된 상품의 지난주 판매는?", "재고가 적은 상품은 얼마나 팔려?")) assertThat(AiMeeting.narrowed(said, x, ranked).findings()).as(x).hasSize(2);
        assertThat(AiMeeting.narrowed(said, q, java.util.Set.of("price_requests"))).as("요청을 읽었다").isSameAs(said);
        assertThat(AiMeeting.narrowed(said, "공급 기한이 지난 상품이 지난주에 얼마나 팔렸어?", java.util.Set.of("supply_deadlines"))).isSameAs(said);
        assertThat(AiMeeting.narrowed(said, "품절된 상품의 지난주 판매는?", java.util.Set.of("stock_search"))).isSameAs(said);
        for (String x : java.util.List.of("보류 주문과 잘 팔린 상품을 알려 주세요.", "공급 기한이랑 잘 팔린 상품은?", "품절 현황과 많이 팔린 상품", "품절과 인기 상품", "보류 및 인기 상품", "지난주 매출과 결재할 할인 요청을 같이 정리해 줘", "급한 주문이랑 할인 요청 알려줘", "가격 변경 요청한 뒤로 매출이 늘었어?",
                "결재 필요한 일 있어?", "품절이 아닌 상품 중 많이 팔린 것은?", "품절 안 된 상품의 판매는?", "재고가 부족하지 않은 상품의 판매는?", "품절되기 전에 많이 팔린 상품은?", "보류 없이 잘 나간 상품은?")) assertThat(AiMeeting.narrowed(said, x, ranked)).as("따로 물은 것이나 고른 것이 아닌 말: " + x).isSameAs(said);
        assertThat(AiMeeting.narrowed(said, "결재할 가격 변경 요청과 그 상품의 재고, 판매 순위를 함께 정리해 주세요.", ranked).findings()).as("그 상품은 요청의 상품이다").hasSize(2);
        for (String t : java.util.List.of("price_requests", "price_requests_review", "price_request")) assertThat(AiMeeting.narrowed(said, q, java.util.Set.of(t))).as(t).isSameAs(said);
        assertThat(AiMeeting.notCalled("30% 할인하면 얼마나 팔아야 손해가 없어?", java.util.Set.of("BUSINESS_SIMULATOR"), false)).isEmpty();
        var at = java.time.LocalDateTime.of(2026, 12, 28, 1, 0);
        java.util.function.Function<java.util.Map<String, Object>, com.shop.ai.tool.AiToolGate.Outcome> stock = args -> new com.shop.ai.tool.AiToolGate.Outcome("stock_search", null, args, null, null, null, at, java.util.List.of(), java.util.Map.of(), java.util.Map.of(), 0, false);
        assertThat(AiMeeting.looked(java.util.List.of(stock.apply(java.util.Map.of("styleNo", "MW26FWCT101"))))).as("아는 상품의 재고를 본 것").isEmpty();
        assertThat(AiMeeting.looked(java.util.List.of(stock.apply(java.util.Map.of("soldOutOnly", true))))).containsExactly("stock_search");
        var before = AiRunStore.JSON.readTree(AiRunStore.JSON.writeValueAsString(java.util.Map.of("synthesis", told)));
        assertThat(MeetingSynthesis.told(before)).as("알림은 총괄에게 주지 않는다").doesNotContain("확인하지 못했습니다").contains("코트");
        assertThat(MeetingSynthesis.before(before, at).rows().toString()).doesNotContain("확인하지 못했습니다");
        assertThat(MeetingSynthesis.noticed(before, said).findings()).as("다시 정리한 답에는 서버가 옮긴다").hasSize(2).first().extracting(com.shop.ai.answer.AiAnswer.Finding::writer).isEqualTo(MeetingSynthesis.NOTICE);
        assertThat(MeetingSynthesis.noticed(before, null)).isNull();
        for (String x : java.util.List.of("지난주 많이 팔린 상품은?", "결재 대기는 빼고 매출만", "할인 금액이 얼마야?", "결제 대기 주문은 몇 건?", "결제 승인이 안 된 주문의 상품은?", "이 할인을 승인할까요?", "보류 중인 주문은 몇 건이야?", "품절된 상품은 빼고 많이 팔린 것은?", "지난주 매출과 재고를 정리해 주세요."))
            assertThat(AiMeeting.narrowed(said, x, ranked)).as(x).isSameAs(said);
        assertThat(AiMeeting.narrowed(null, q, ranked)).isNull();
    }
}
