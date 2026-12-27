package com.shop.ai.run;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.shop.ai.tool.AiToolGate.Outcome;

/** 종합이 말한 순위를 조회한 순위와 맞댄다. 자료는 실제 회의13의 11월 순위다 */
class MeetingRanksTest {
    private static Map<String, Object> row(long rank, String no, String name, long qty, long amt) {
        Map<String, Object> m = new LinkedHashMap<>(Map.of("styleNo", no, "name", name, "soldQty", qty, "salesAmt", amt));
        if (rank > 0) m.put("rank", rank);
        return m;
    }

    private static Outcome read(String tool, List<Map<String, Object>> rows, Map<String, Object> cond, Map<String, Object> summary) { return new Outcome(tool, null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 22, 0), rows, summary, cond, 2092, true); }

    private static final List<Outcome> READ = List.of(
            read("product_stat", List.of(row(1, "MW26SSJK118", "Curved Hem Cropped Biker Jacket", 124, 234_360_000), row(2, "MW26SSJK105", "Curved Hem Cropped Biker Jacket In Khaki", 115, 217_350_000), row(3, "MW26SSOP105", "Tuxedo Drape Silk Dress In Off White", 125, 211_250_000),
                    row(4, "MW26SSSB101", "Loafer Bag In Brown", 141, 204_450_000), row(5, "MW26SSBT101", "Chelsea Loafer Boots In Mustard", 254, 200_660_000)), Map.of("from", "2026-11-01", "to", "2026-11-30"), Map.of("topByQty", Map.of("styleNo", "MW26SSBT101", "name", "Chelsea Loafer Boots In Mustard"))),
            read("sales_stat", List.of(), Map.of("from", "2026-11-01", "to", "2026-11-30"), Map.of("bestDate", "2026-11-02")));

    @ParameterizedTest
    @ValueSource(strings = {
            "11월 판매 금액 2위는 Chelsea Loafer Boots In Mustard로 200,660,000원입니다.", "Chelsea Loafer Boots In Mustard(MW26SSBT101)는 판매 금액 2위입니다.", "11월 판매 금액이 가장 큰 상품은 Loafer Bag In Brown입니다.", "판매 금액은 Curved Hem Cropped Biker Jacket(MW26SSJK118)이 가장 크고, 다음으로 Chelsea Loafer Boots In Mustard가 큽니다.",
            "판매 금액 둘째는 Loafer Bag In Brown입니다.", "판매 금액 2위 상품인 Loafer Bag In Brown의 재고를 확인하세요.", "판매 수량 1위는 Curved Hem Cropped Biker Jacket입니다.", "판매 금액은 Loafer Bag In Brown, Tuxedo Drape Silk Dress In Off White 순입니다.", "판매 금액 1위와 2위는 MW26SSJK118과 MW26SSBT101입니다.",
            "판매 금액 7위는 MW26FWCT999입니다.", "판매 금액 2위는 처음 보는 가방입니다.", "순매출이 가장 높았던 날은 11월 9일입니다.", "재고가 가장 적은 상품은 Loafer Bag In Brown입니다."})
    @DisplayName("순위표와 다르거나 맞춰 볼 수 없는 순위는 버린다")
    void wrong(String t) { assertThat(MeetingRanks.kept(t, READ)).isEmpty(); }

    @ParameterizedTest
    @ValueSource(strings = {
            "11월 판매 금액 1위는 Curved Hem Cropped Biker Jacket(MW26SSJK118)으로 234,360,000원입니다.", "Chelsea Loafer Boots In Mustard는 판매 금액 5위입니다.", "가장 많이 팔린 상품은 Chelsea Loafer Boots In Mustard로 254켤레입니다.", "판매 수량 1위는 Chelsea Loafer Boots In Mustard이고 판매 금액으로는 5위입니다.",
            "판매 금액 1~3위는 MW26SSJK118, MW26SSJK105, MW26SSOP105입니다.", "판매 금액은 MW26SSJK118, MW26SSJK105 순입니다.", "판매 금액 1위는 MW26SSJK118이고, 다음으로 MW26SSJK105가 큽니다.", "순매출이 가장 높았던 날은 11월 2일입니다.", "가장 많이 팔린 옵션은 MW26SSSB101 Brown / FREE입니다.",
            "재고를 먼저 확인하고, 다음으로 가격을 봅니다.", "첫째, MW26SSSB101의 재고를 확인하세요.", "11월 순매출은 64,257,617,080원입니다."})
    @DisplayName("맞는 순위와 순위가 아닌 말은 둔다")
    void right(String t) { assertThat(MeetingRanks.kept(t, READ)).isEqualTo(t); }

    @Test
    @DisplayName("회의13: 틀린 문장부터 빼고 앞의 맞는 문장은 둔다. 순위 자료가 없으면 순위를 말할 수 없다")
    void cut() {
        String first = "11월 판매 금액 1위는 Curved Hem Cropped Biker Jacket(MW26SSJK118)으로 234,360,000원입니다.";
        assertThat(MeetingRanks.kept(first + " 2위는 Chelsea Loafer Boots In Mustard로 200,660,000원입니다. 이 상품의 재고를 확인하세요.", READ)).isEqualTo(first);
        assertThat(MeetingRanks.kept(first, List.of())).isEmpty();
        assertThat(MeetingRanks.kept("순매출은 1원입니다.", List.of())).isEqualTo("순매출은 1원입니다.");
    }
}
