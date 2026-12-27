package com.shop.ai.run;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.shop.ai.answer.AiAnswer;
import com.shop.ai.answer.AiAnswer.Lineup;
import com.shop.ai.answer.MeetingWords.Goods;
import com.shop.ai.run.MeetingConflicts.Seen;
import tools.jackson.databind.JsonNode;

/** 판매와 재고를 나란히 놓은 목록, 앞 목록을 조건으로 좁히기 */
class MeetingListTest {
    private static final String A = "MW26FWCT901", B = "MW26FWCT902", C = "MW26FWCT903";
    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 27, 20, 40);

    private static Seen sales() {
        return new Seen("매출 분석", "product_stat", List.of(Map.of("styleNo", A, "name", "Coat", "rank", 1L, "soldQty", 135L, "salesAmt", 900L), Map.of("styleNo", B, "name", "Jacket", "rank", 2L, "soldQty", 109L, "salesAmt", 800L), Map.of("styleNo", C, "name", "Jeans", "rank", 3L, "soldQty", 94L, "salesAmt", 700L)), true, "2026-12-14 ~ 2026-12-20", AT, Map.of());
    }

    private static Seen stock(String no, long small, long rest) {
        return new Seen("운영 도우미", "stock_search", List.of(Map.of("styleNo", no, "color", "Black", "size", "M", "orderableQty", small), Map.of("styleNo", no, "color", "Black", "size", "L", "orderableQty", rest)), true, null, AT, Map.of());
    }

    private static final List<Seen> ALL = List.of(sales(), stock(A, 0, 40), stock(B, 30, 170), stock(C, 3, 5));

    private static MeetingList.Asked asked(String q) { return MeetingList.asked(q, 5, false); }

    private static Lineup of(List<Seen> seen, List<String> carried, JsonNode previous, String q) { return MeetingList.of(seen, carried, previous, asked(q), no -> Goods.UNKNOWN); }

    private static JsonNode previous(Lineup u) { return AiRunStore.JSON.valueToTree(new AiAnswer.Meeting(List.of(), List.of(), List.of(), List.of()).withLineup(u)); }

    @Test
    @DisplayName("잘 팔린 상품마다 판매와 재고를 한 줄에 놓는다. 재고가 없으면 화면에 보이지 않지만 다음 회차가 가리킬 목록은 남는다")
    void sideBySide() {
        Lineup u = of(ALL, null, null, "지난주에 잘 팔린 상품과 재고를 같이 보여 줘");
        assertThat(u.text()).contains("상품 3개의 판매와 재고", "2026-12-14 ~ 2026-12-20");
        assertThat(u.lines()).extracting(AiAnswer.Line::styleNo).containsExactly(A, B, C);
        assertThat(u.lines().getFirst()).satisfies(l -> assertThat(l.rank() + " " + l.soldQty() + " " + l.stockQty() + " " + l.low().size() + " " + l.low().qty()).isEqualTo("1 135 40 M 0"));
        Lineup only = of(List.of(sales()), null, null, "지난주 순위");
        assertThat(only.text()).isNull();
        assertThat(only.lines()).hasSize(3);
        assertThat(of(List.of(), null, null, "x")).isNull();
        assertThat(of(List.of(sales(), stock(A, 1, 1)), null, null, "x").text()).contains("2개는 재고를 다 읽지 못해");
    }

    @Test
    @DisplayName("이어 물은 조건은 서버가 앞 목록에만 적용한다. 판매는 앞에서 읽은 기간의 값, 재고는 지금 값이고 적용한 조건을 글에 적는다")
    void narrowed() {
        JsonNode p = previous(of(List.of(sales()), null, null, "x"));
        String q = "그중에서 재고가 50장 이하인 것만 보여 줘";
        List<String> those = MeetingList.carried(q, p, asked(q));
        assertThat(those).containsExactly(A, B, C);
        Lineup u = of(List.of(stock(A, 0, 40), stock(B, 30, 170), stock(C, 3, 5)), those, p, q);
        assertThat(u.lines()).extracting(AiAnswer.Line::styleNo).containsExactly(A, C);
        assertThat(u.lines().getLast().soldQty()).isEqualTo(94);
        assertThat(u.text()).contains("상품 3개 가운데 조건에 맞는 것은 2개", "적용한 조건: 모든 옵션을 더한 재고 50개 이하", "2026-12-14 ~ 2026-12-20");
        String again = "그 가운데 100장 넘게 팔린 건?";
        assertThat(of(List.of(stock(A, 0, 40), stock(C, 3, 5)), MeetingList.carried(again, previous(u), asked(again)), previous(u), again).lines()).extracting(AiAnswer.Line::styleNo).as("좁힌 목록을 다시 좁힌다").containsExactly(A);
        assertThat(of(List.of(stock(A, 0, 40)), those, p, q).text()).contains("값을 읽지 못한 2개는 넣지 않았습니다");
        assertThat(of(List.of(), those, p, q).text()).contains("좁히지 못했습니다");
        assertThat(of(List.of(stock(A, 0, 40), stock(B, 30, 170), stock(C, 3, 5)), those, p, "그중 재고 1장 미만인 상품").text()).contains("없습니다");
        assertThat(of(List.of(stock(A, 0, 40), stock(B, 30, 170), stock(C, 3, 5)), those, p, "그 상품들 재고가 가장 적은 순으로 2개만").lines()).extracting(AiAnswer.Line::styleNo).containsExactly(C, A);
        assertThat(of(List.of(stock(A, 0, 40), stock(B, 30, 170), stock(C, 3, 5)), those, p, "그 목록에서 재고 10장을 넘지 않는 것").text()).contains("거르지 않고 모두 보입니다").doesNotContain("적용한 조건");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "그중 재고가 10장 이하인 상품|STOCK 이하 10", "그중 재고 10개도 안 되는 것|STOCK 미만 10", "거기서 재고가 3장 이하 남은 사이즈가 있는 상품|LOWEST 이하 3", "그중에 100장 넘게 팔렸는데 재고가 20장 미만인 것|STOCK 미만 20,SOLD 초과 100",
            "그 상품들 가운데 팔린 것 중 재고가 10장 이하|STOCK 이하 10", "이 중에서 품절된 사이즈가 있는 상품|LOWEST 이하 0", "그중 품절된 상품|STOCK 이하 0", "그중 재고가 없는 상품만|STOCK 이하 0", "그중 재고가 적은 것만|LOWEST 이하 5", "그중 재고가 넉넉한 상품만|LOWEST 초과 5", "그중 1,000장 이상 남은 것|STOCK 이상 1000", "그중 판매 100장 이상 재고 10장 이하|STOCK 이하 10,SOLD 이상 100", "그중 재고가 10장보다 적은 것|STOCK 미만 10"})
    @DisplayName("정해 둔 모양의 말만 재고와 판매의 조건으로 읽는다")
    void conditions(String q, String expected) {
        List<String> l = new ArrayList<>();
        asked(q).conditions().forEach(c -> l.add(c.what() + " " + c.op() + " " + c.n()));
        assertThat(String.join(",", l)).isEqualTo(expected == null ? "" : expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "그중 재고가 10장을 넘지 않는 것", "그중 재고 10장 이하가 아닌 것", "그중 재고 10장 이하는 빼고", "그중 재고가 부족하지 않은 것", "그중 품절 아닌 것만", "그중 어제보다 재고가 10장 이상 줄어든 것", "그중 이번 주에 50장 이상 팔린 것", "그중 재고 10~30장인 것",
            "그중 재고가 열 장 이하인 것", "그중 재고가 1천 장 이상인 것", "그중 판매 상위 3개", "그중 재고 10장 이하 또는 100장 이상 팔린 것", "그중 재고가 10장 이하로 줄어든 것", "그중 재고가 평균 이하인 것", "그중 재고 10장 이상 재고 5장 이하", "그중 많이 팔리지 않은 것 중 재고 많은 것", "그중 M 사이즈 재고 10장 이하", "그중 검정색 재고 3장 이하", "그중 이천 창고 재고 10장 이하", "그중 예약 재고가 10장 이상인 것", "그중 재고가 10장밖에 안 남은 것", "그중 재고보다 판매가 100장 이상 많은 것", "그중 재고 10장 이하인 상품을 뺀 나머지", "그중 재고 10장 이하인 것은 됐고 나머지 보여 줘", "그중 재고 10장 이하인 건 숨겨 줘", "그중 재고 10장 이하인 건 무시해", "그중 재고 10장 이하인 건 필요없어", "그중 재고 10장 이하 외 나머지", "그중 재고 10장 이하 제거", "그중 재고 10장 이하의 반대",
            "그중 입고 예정 재고가 10장 이하", "그중 불량 재고 10장 이하", "그중 안전 재고 10장 이하", "그중 블랙 재고 10장 이하", "그중 부산 재고 10장 이하", "그중 L 재고 10장 이하", "그중 사이즈 전부 재고 10장 이하", "그중 재고가 3장 이상인 사이즈가 있는 상품", "그중 판매가 100,000 이하인 것", "그중 크리스마스에 10장 넘게 팔린 것", "그중 월요일에 10장 넘게 팔린 것", "그중 재고 10장 이하인 코트만", "그중 재고가 가장 적은 사이즈가 뭐야", "그중 품절된 적 있는 상품", "그중 재고 많은 컬러", "그중 가장 많이 팔린 것 3개만 재고 10장 이하", "그중 100장 넘게 팔린 사이즈가 있는 상품"})
    @DisplayName("부정, 제외, 또는, 견줌, 다른 기간, 읽지 못한 수가 있으면 하나도 거르지 않고 읽지 못했다고 한다 ")
    void notSure(String q) {
        assertThat(asked(q)).satisfies(a -> assertThat(a.conditions() + "" + a.order() + a.first()).isEqualTo("[]nullnull")).satisfies(a -> assertThat(a.unread()).isTrue());
    }

    @Test
    @DisplayName("까닭을 묻는 말은 조건이 아니다. 거르지 않고, 조건을 읽지 못했다고도 하지 않는다")
    void why() {
        for (String q : List.of("그중 재고가 적은 이유", "그중 많이 팔린 이유가 뭐야?", "그 상품들 재고 알려 줘")) assertThat(asked(q)).as(q).satisfies(a -> assertThat(a.any() || a.unread()).isFalse());
        for (String q : List.of("그럼 그중에서 재고가 10장 이하인 것만 다시 보여 주세요", "그중에 재고 10장 이하인 게 있어?", "그 목록에서 재고 10장 이하인 상품만 추려 줘")) assertThat(asked(q).conditions()).as(q).hasSize(1);
    }

    @Test
    @DisplayName("앞 목록과 같은 기간을 다시 말한 것은 다른 기간이 아니다")
    void samePeriod() {
        assertThat(MeetingList.asked("그중 지난주에 100장 넘게 팔린 것", 5, true).conditions()).hasSize(1);
        assertThat(MeetingList.asked("그중 지난주에 100장 넘게 팔린 것", 5, false).unread()).isTrue();
    }

    @Test
    @DisplayName("앞을 가리키지 않았거나, 품번을 적었거나, 상품 하나를 두고 이어 물었으면 앞 목록을 쓰지 않는다")
    void notCarried() {
        JsonNode p = previous(of(ALL, null, null, "x"));
        for (String q : List.of("재고가 10장 이하인 상품 보여 줘", "그 상품 할인해도 돼?", A + " 그중 재고 10장 이하", "이번 주 매출은?", "그 상품들 말고 재고 10장 이하인 것", "그중에 없는 상품 가운데 재고 10장 이하", "이 중요한 상품의 재고가 적은 것", "이 표현이 맞아? 재고가 적은 것", "100장 넘게 팔린 상품 보여 줘. 그중 재고 10장 이하인 것", "이번에 할인 요청한 것들, 그중 재고가 적은 것", "코트를 보여 줘. 그중 재고 10장 이하인 것")) assertThat(MeetingList.carried(q, p, asked(q))).as(q).isNull();
        assertThat(MeetingList.carried("그럼 다시, 그중 재고가 적은 것", p, asked("그중 재고가 적은 것"))).isNotNull();
        assertThat(of(List.of(), List.of(A), p, "그중 재고 10장 이하의 반대").text()).contains("재고는 읽지 못했습니다").doesNotContain("다시 읽었습니다", "지금 주문할 수 있는");
        assertThat(MeetingList.carried("그중 재고 적은 것", null, asked("그중 재고 적은 것"))).isNull();
        assertThat(MeetingList.carried("그 상품 중 재고 적은 것", previous(null), asked("재고 적은 것"))).isNull();
    }

    private static Seen again(int minute, boolean complete, String scope, Object... styleQty) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = 0; i < styleQty.length; i += 2) rows.add(Map.of("styleNo", styleQty[i], "name", "x", "rank", (long) i / 2 + 1, "soldQty", ((Integer) styleQty[i + 1]).longValue(), "salesAmt", 100L));
        return new Seen("매출 분석", "product_stat", rows, complete, "2026-12-14 ~ 2026-12-20", AT.plusMinutes(minute), Map.of("scope", scope));
    }

    @Test
    @DisplayName("다시 불러 같은 범위의 판매를 새로 읽었으면 나중 값으로 놓고 거른다. 앞 목록의 상품은 그대로다 ")
    void newestReading() {
        List<Seen> stocks = List.of(stock(A, 0, 40), stock(B, 30, 170), stock(C, 3, 5));
        java.util.function.Function<List<Seen>, List<Seen>> with = l -> java.util.stream.Stream.concat(l.stream(), stocks.stream()).toList();
        Seen first = again(0, false, "a", A, 135, B, 109, C, 94), second = again(1, false, "a", A, 150, B, 90, C, 120);
        for (List<Seen> l : List.of(List.of(first, second), List.of(second, first)))
            assertThat(of(with.apply(l), null, null, "x").lines()).extracting(AiAnswer.Line::soldQty).as("읽은 차례가 아니라 시각").containsExactly(150L, 90L, 120L);
        JsonNode p = previous(of(List.of(first), null, null, "x"));
        String q = "그중 판매 수량이 100장 이상인 것";
        assertThat(of(with.apply(List.of(first, second)), List.of(A, B, C), p, q).lines()).extracting(AiAnswer.Line::styleNo).containsExactly(A, C);
        assertThat(of(with.apply(List.of(first, again(1, false, "a", B, 80))), List.of(A, B, C), p, q).lines()).extracting(AiAnswer.Line::styleNo).as("나중 것이 일부만 읽었으면 그 줄만 바꾼다").containsExactly(A);
        assertThat(of(with.apply(List.of(again(1, false, "a", B, 80))), List.of(A, B, C), p, q).lines()).extracting(AiAnswer.Line::styleNo).as("이번에 B만 읽었으면 B는 이번 값, 나머지는 앞 목록의 값").containsExactly(A);
        assertThat(of(with.apply(List.of(first, again(1, true, "a"))), null, null, "x").lines()).as("빈 답은 읽은 판매를 지우지 않는다").hasSize(3);
        assertThat(of(with.apply(List.of(first, again(1, false, "아우터만", A, 140))), null, null, "x").lines()).as("범위가 다르면 상품과 순위는 처음 것, 판매 수는 같은 기간의 나중 값").satisfies(l -> {
            assertThat(l).extracting(AiAnswer.Line::styleNo).containsExactly(A, B, C);
            assertThat(l.getFirst().soldQty()).isEqualTo(140);
        });
        assertThat(MeetingConflicts.rankings(List.of(first, second))).singleElement().satisfies(k -> assertThat(k.rows().getFirst().soldQty()).isEqualTo(150));
        assertThat(MeetingConflicts.rankOf(List.of(first, second), A)).hasSize(1);
    }

    @Test
    @DisplayName("상품이 나오지 않은 회차가 사이에 있어도 앞 목록을 잊지 않는다. 총괄이 읽는 줄의 숫자는 검사의 근거에도 있다")
    void keptAcrossTurns() {
        Lineup u = of(ALL, null, null, "x");
        JsonNode sales = previous(null);
        assertThat(AiRunService.lastMeeting(List.of(sales, previous(u))).path("lineup").path("lines").size()).isEqualTo(3);
assertThat(AiRunStore.JSON.writeValueAsString(MeetingList.told(u))).contains(A, "\"soldQty\":135", "\"stockQty\":40");
        assertThat(MeetingSynthesis.facts(List.of(), u, AT).rows()).anySatisfy(r -> assertThat(r).containsEntry("styleNo", A).containsEntry("soldQty", 135L).containsEntry("orderableQty", 40L));
        assertThat(MeetingList.told(null)).isNull();
    }
}
