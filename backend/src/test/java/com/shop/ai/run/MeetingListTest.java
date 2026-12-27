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

    private static MeetingList.Asked asked(String q) { return MeetingList.asked(q, 5); }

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
        assertThat(of(List.of(stock(A, 0, 40), stock(B, 30, 170), stock(C, 3, 5)), those, p, "그 상품들 재고가 가장 적은 것부터 2개만").lines()).extracting(AiAnswer.Line::styleNo).containsExactly(C, A);
        assertThat(of(List.of(stock(A, 0, 40), stock(B, 30, 170), stock(C, 3, 5)), those, p, "그 목록에서 10만 원 이상인 것").text()).contains("좁히지는 않았습니다", "금액, 비율");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "그중 재고가 10장 이하인 상품|STOCK 이하 10", "그중 재고 10개도 안 되는 것|STOCK 미만 10", "거기서 사이즈별로 재고가 3장 이하로 남은 게 있는 상품|LOWEST 이하 3", "그중에 100장 넘게 팔렸는데 재고가 20장 미만인 것|STOCK 미만 20,SOLD 초과 100",
            "그 상품들 가운데 팔린 것 중 재고가 10장 이하|STOCK 이하 10", "이 중에서 품절된 사이즈가 있는 상품|LOWEST 이하 0", "그중 재고가 적은 것만|LOWEST 이하 5", "그중 재고가 넉넉한 상품만|LOWEST 초과 5", "그중 1,000장 이상 남은 것|STOCK 이상 1000", "그중 많이 팔린 이유가 뭐야|"})
    @DisplayName("숫자가 붙은 말을 재고와 판매로 나눠 읽는다. 읽지 못하면 조건이 없는 것이다")
    void conditions(String q, String expected) {
        List<String> l = new ArrayList<>();
        asked(q).conditions().forEach(c -> l.add(c.what() + " " + c.op() + " " + c.n()));
        assertThat(String.join(",", l)).isEqualTo(expected == null ? "" : expected);
    }

    @Test
    @DisplayName("앞을 가리키지 않았거나, 품번을 적었거나, 상품 하나를 두고 이어 물었으면 앞 목록을 쓰지 않는다")
    void notCarried() {
        JsonNode p = previous(of(ALL, null, null, "x"));
        for (String q : List.of("재고가 10장 이하인 상품 보여 줘", "그 상품 할인해도 돼?", A + " 그중 재고 10장 이하", "이번 주 매출은?")) assertThat(MeetingList.carried(q, p, asked(q))).as(q).isNull();
        assertThat(MeetingList.carried("그중 재고 적은 것", null, asked("그중 재고 적은 것"))).isNull();
        assertThat(MeetingList.carried("그 상품 중 재고 적은 것", previous(null), asked("재고 적은 것"))).isNull();
    }

    @Test
    @DisplayName("상품이 나오지 않은 회차가 사이에 있어도 앞 목록을 잊지 않는다. 총괄이 읽는 줄의 숫자는 검사의 근거에도 있다")
    void keptAcrossTurns() {
        Lineup u = of(ALL, null, null, "x");
        JsonNode sales = previous(null);
        assertThat(AiRunService.lastMeeting(List.of(sales, previous(u))).path("lineup").path("lines").size()).isEqualTo(3);
        assertThat(MeetingList.told(u)).contains(A, "135장 판매", "재고 40장", "Black / M 0장");
        assertThat(MeetingSynthesis.facts(List.of(), u, AT).rows()).anySatisfy(r -> assertThat(r).containsEntry("styleNo", A).containsEntry("soldQty", 135L).containsEntry("orderableQty", 40L));
        assertThat(MeetingList.told(null)).isEmpty();
    }
}
