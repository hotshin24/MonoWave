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
            "판매 금액 7위는 MW26FWCT999입니다.", "판매 금액 2위는 처음 보는 가방입니다.", "순매출이 가장 높았던 날은 11월 9일입니다.", "재고가 가장 적은 상품은 Loafer Bag In Brown입니다.", "판매 금액 1위는 MW26SSJK118이고 MW26SSBT101이 두드러집니다."})
    @DisplayName("순위표와 다르거나 맞춰 볼 수 없는 순위는 버린다")
    void wrong(String t) { assertThat(MeetingRanks.kept(t, READ)).isEmpty(); }

    @ParameterizedTest
    @ValueSource(strings = {
            "11월 판매 금액 1위는 Curved Hem Cropped Biker Jacket(MW26SSJK118)으로 234,360,000원입니다.", "Chelsea Loafer Boots In Mustard는 판매 금액 5위입니다.", "가장 많이 팔린 상품은 Chelsea Loafer Boots In Mustard로 254켤레입니다.", "판매 수량 1위는 Chelsea Loafer Boots In Mustard이고 판매 금액으로는 5위입니다.",
            "판매 금액 1~3위는 MW26SSJK118, MW26SSJK105, MW26SSOP105입니다.", "판매 금액은 MW26SSJK118, MW26SSJK105 순입니다.", "판매 금액 1위는 MW26SSJK118이고, 다음으로 MW26SSJK105가 큽니다.", "순매출이 가장 높았던 날은 11월 2일입니다.", "가장 많이 팔린 옵션은 MW26SSSB101 Brown / FREE입니다.",
            "재고를 먼저 확인하고, 다음으로 가격을 봅니다.", "첫째, MW26SSSB101의 재고를 확인하세요.", "11월 순매출은 64,257,617,080원입니다."})
    @DisplayName("맞는 순위와 순위가 아닌 말은 둔다")
    void right(String t) { assertThat(MeetingRanks.kept(t, READ)).isEqualTo(t); }

    @ParameterizedTest
    @ValueSource(strings = {
            "판매 금액 두 번째로 큰 상품은 Chelsea Loafer Boots In Mustard입니다.",
            "Chelsea Loafer Boots In Mustard가 판매 금액 2등입니다.",
            "2번째로 많이 팔린 상품은 Loafer Bag In Brown입니다.",
            "Chelsea Loafer Boots In Mustard가 11월 매출을 이끌었습니다.",
            "11월 매출 1등 상품은 Loafer Bag In Brown입니다.",
            "최다 판매 상품은 Loafer Bag In Brown입니다.",
            "11월 베스트셀러는 Loafer Bag In Brown입니다.",
            "Loafer Bag In Brown가 가장 잘 나갔습니다.",
            "Loafer Bag In Brown의 판매 금액이 최고입니다.",
            "Loafer Bag In Brown가 매출이 가장 큽니다.",
            "매출이 가장 큰 상품은 Loafer Bag In Brown입니다.",
            "Loafer Bag In Brown는 Tuxedo Drape Silk Dress In Off White보다 판매 금액이 큽니다.",
            "Chelsea Loafer Boots In Mustard가 Loafer Bag In Brown보다 많은 매출을 냈습니다.",
            "판매 금액 상위 3개는 Curved Hem Cropped Biker Jacket, Loafer Bag In Brown, Chelsea Loafer Boots In Mustard입니다.",
            "판매 금액 상위 두 상품은 MW26SSJK118과 Chelsea Loafer Boots In Mustard입니다.",
            "가장 많이 판매된 상품은 Loafer Bag In Brown입니다.",
            "판매량 1위는 Loafer Bag In Brown입니다.",
            "판매량이 가장 많은 상품은 Loafer Bag In Brown입니다.",
            "Loafer Bag In Brown가 판매량 1위입니다.",
            "판매 금액 1위 MW26SSJK118에 이어 Chelsea Loafer Boots In Mustard가 많이 팔렸습니다.",
            "Curved Hem Cropped Biker Jacket(MW26SSJK118) 다음은 Chelsea Loafer Boots In Mustard입니다.",
            "Chelsea Loafer Boots In Mustard는 판매 금액 TOP 3 안에 듭니다.",
            "Chelsea Loafer Boots In Mustard는 판매 금액 3위 안에 듭니다.",
            "Chelsea Loafer Boots In Mustard는 판매 금액 상위권 2위권입니다.",
            "판매 금액 이위는 Chelsea Loafer Boots In Mustard입니다.",
            "판매 금액 1위는 Chelsea Loafer Boots In Mustard, 5위는 MW26SSJK118입니다.",
            "판매 금액 1위 Chelsea Loafer Boots In Mustard입니다.",
            "판매 금액 1위인 MW26SSJK118과 2위인 Chelsea Loafer Boots In Mustard를 함께 보세요.",
            "판매 금액 순위는 MW26SSJK118 → Chelsea Loafer Boots In Mustard입니다.",
            "Curved Hem Cropped Biker Jacket가 판매 금액 1위와 2위를 차지했습니다. 그다음은 Loafer Bag In Brown입니다.",
            "Loafer Bag In Brown가 가장 많이 팔린 상품입니다.",
            "가장 많은 금액을 판 상품은 Loafer Bag In Brown입니다.",
            "판매가 가장 활발한 상품은 Loafer Bag In Brown입니다.",
            "재고가 제일 빠듯한 상품은 Loafer Bag In Brown입니다.",
            "재고가 가장 낮은 상품은 Loafer Bag In Brown입니다.",
            "판매 수량 1위는 MW26SSJK118입니다.",
            "최하위는 Curved Hem Cropped Biker Jacket입니다.",
            "10월 판매 금액 1위는 MW26SSJK118입니다.",
            "지난해 판매 금액 1위는 MW26SSJK118입니다.",
            "최근 7일 판매 금액 1위는 MW26SSJK118입니다.",
            "올해 가장 많이 팔린 상품은 Chelsea Loafer Boots In Mustard입니다.",
            "11월 판매 금액이 가장 적은 상품은 Chelsea Loafer Boots In Mustard입니다."})
    @DisplayName("틀리기 쉬운 말: 틀린 순위, 다른 기간, 확인할 수 없는 견줌은 두지 않는다")
    void broken(String t) { assertThat(MeetingRanks.kept(t, READ)).isEmpty(); }

    @ParameterizedTest
    @ValueSource(strings = {
            "판매 금액 1위는 MW26SSJK118, 2위는 MW26SSJK105입니다.",
            "판매 금액 4위 Loafer Bag In Brown와 5위 Chelsea Loafer Boots In Mustard의 재고를 보세요.",
            "판매 수량 1위 상품(Chelsea Loafer Boots In Mustard)의 재고를 보세요.",
            "가장 많이 팔린 Chelsea Loafer Boots In Mustard는 판매 금액 5위입니다.",
            "판매 금액 3위 안에는 Tuxedo Drape Silk Dress In Off White가 있습니다.",
            "판매 금액 1위인 MW26SSJK118은 재고가 넉넉합니다.",
            "11월 판매 금액 1위는 MW26SSJK118입니다."})
    @DisplayName("30번이 넣은 참말은 둔다")
    void trueOnes(String t) { assertThat(MeetingRanks.kept(t, READ)).isEqualTo(t); }

    @Test
    @DisplayName("틀린 순위의 자리에는 서버의 순위표를 넣는다. 기준과 기간을 적고, 맞춰 볼 표가 없으면 확인하지 못했다고 한다 ")
    void repaired() {
        assertThat(MeetingRanks.fix("11월 판매 금액 2위는 Chelsea Loafer Boots In Mustard입니다.", READ).server()).isEqualTo("판매 금액 순위(2026-11-01 ~ 2026-11-30): 1위 Curved Hem Cropped Biker Jacket(MW26SSJK118) 234,360,000원, 2위 Curved Hem Cropped Biker Jacket In Khaki(MW26SSJK105) 217,350,000원, 3위 Tuxedo Drape Silk Dress In Off White(MW26SSOP105) 211,250,000원.");
        assertThat(MeetingRanks.fix("판매 수량 1위는 MW26SSJK118입니다.", READ).server()).startsWith("판매 수량 순위(2026-11-01 ~ 2026-11-30): 1위 Chelsea Loafer Boots In Mustard(MW26SSBT101)");
        for (String t : List.of("10월 판매 금액 1위는 MW26SSJK118입니다.", "작년 판매 금액 1위는 MW26SSJK118입니다.")) assertThat(MeetingRanks.fix(t, READ).server()).isEqualTo(MeetingRanks.UNKNOWN);
        assertThat(MeetingRanks.fix("11월 판매 금액 1위는 MW26SSJK118입니다.", READ).server()).isNull();
        assertThat(MeetingRanks.fix("순매출이 가장 높았던 날은 11월 9일입니다.", List.of(read("sales_stat", List.of(), Map.of("from", "2026-11-01", "to", "2026-11-30"), Map.of("bestDate", "2026-11-02", "bestNetSales", 2_239_304_400L)))).server()).contains("2026-11-02", "2,239,304,400원");
    }

    private static final String B = "Chelsea Loafer Boots In Mustard", G = "Loafer Bag In Brown";

    private static Outcome month(int m, String category, int minute, Object... rows) {
        List<Map<String, Object>> l = new java.util.ArrayList<>();
        for (int i = 0; i < rows.length; i += 4) l.add(row(i / 4 + 1, (String) rows[i], (String) rows[i + 1], (Integer) rows[i + 2], (Integer) rows[i + 3]));
        Map<String, Object> c = new java.util.HashMap<>(Map.of("from", "2026-" + m + "-01", "to", "2026-" + m + (m == 11 ? "-30" : "-31")));
        if (category != null) c.put("category", category);
        return new Outcome("product_stat", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 22, minute), l, Map.of(), c, l.size(), false);
    }

    private static final Outcome NOV = month(11, null, 0, "MW26SSJK118", "Biker Jacket", 124, 234_360_000, "MW26SSSB101", G, 141, 204_450_000, "MW26SSBT101", B, 254, 200_660_000),
            OCT = month(10, null, 0, "MW26SSSB101", G, 300, 400_000_000, "MW26SSBT101", B, 290, 390_000_000, "MW26SSOP105", "Silk Dress", 3, 9, "MW26SSJK118", "Biker Jacket", 1, 8);

    @Test
    @DisplayName("서버가 넣는 순위표: 물은 달, 틀린 자리의 기준, 가장 나중에 읽은 값, 그 분류 ")
    void rightTable() {
        assertThat(MeetingRanks.fix("판매 금액 1위는 " + B + "입니다.", "11월에 잘 팔린 상품은?", List.of(NOV, OCT)).server()).contains("2026-11-01 ~ 2026-11-30");
        assertThat(MeetingRanks.fix("판매 금액 1위는 " + B + "입니다.", "10월에 잘 팔린 상품은?", List.of(NOV, OCT)).server()).contains("2026-10-01 ~ 2026-10-31");
        assertThat(MeetingRanks.fix("판매 금액 1위는 " + G + "입니다.", "11월에 잘 팔린 상품은?", List.of(NOV, OCT)).server()).as("10월의 1위를 물은 11월의 1위로 읽게 두지 않는다").contains("2026-11-01");
        assertThat(MeetingRanks.fix("11월 판매 수량 1위는 " + G + "이고 판매 금액은 204,450,000원입니다.", READ).server()).startsWith("판매 수량 순위");
        for (String t : List.of("10월과 11월 모두 판매 금액 1위는 " + G + "입니다.", "10월보다 11월에 " + G + "가 더 팔려 판매 금액 1위입니다.")) assertThat(MeetingRanks.kept(t, List.of(NOV, OCT))).as(t).isEmpty();
        assertThat(MeetingRanks.kept("10월과 11월 모두 판매 금액 1위는 " + G + "입니다.", List.of(OCT))).as("한 달은 읽지 않았다").isEmpty();
        Outcome again = month(11, null, 5, "MW26SSJK105", "Khaki Jacket", 140, 264_600_000, "MW26SSJK118", "Biker Jacket", 124, 234_360_000);
        assertThat(MeetingRanks.kept("11월 판매 금액 1위는 MW26SSJK118입니다.", List.of(NOV, again))).isEmpty();
        assertThat(MeetingRanks.fix("11월 판매 금액 1위는 MW26SSJK118입니다.", List.of(NOV, again)).server()).contains("1위 Khaki Jacket(MW26SSJK105)", "2위 Biker Jacket(MW26SSJK118)");
        Outcome bag = month(11, "가방", 0, "MW26SSSB101", G, 141, 204_450_000), told = read("meeting_facts", List.of(Map.of("styleNo", "MW26SSSB101", "name", G, "rank", 1L, "rankBy", "SALES_AMT", "from", "2026-11-01", "to", "2026-11-30")), Map.of(), Map.of());
        assertThat(MeetingRanks.fix("11월 판매 금액 1위는 " + G + "입니다.", List.of(bag, told))).isEqualTo(new MeetingRanks.Fixed("", MeetingRanks.UNKNOWN));
        assertThat(MeetingRanks.kept("11월 가방 판매 금액 1위는 " + G + "입니다.", List.of(bag, told))).isNotEmpty();
        Outcome before = read("previous_meeting", List.of(Map.of("styleNo", "MW26SSSB101", "name", G, "rank", 1L, "rankBy", "SALES_AMT", "from", "2026-11-01", "to", "2026-11-30", "rankCategory", "가방")), Map.of(), Map.of());
        assertThat(MeetingRanks.kept("11월 판매 금액 1위는 " + G + "입니다.", List.of(before))).isEmpty();
    }

    @Test
    @DisplayName("차례와 달: 각각은 하나씩, 두 달은 달마다 맞춰 본다 ")
    void eachOne() {
        assertThat(MeetingRanks.kept("11월 판매 금액 1위와 2위는 각각 MW26SSJK105와 MW26SSJK118입니다.", READ)).isEmpty();
        assertThat(MeetingRanks.kept("11월 판매 금액 1위와 2위는 각각 MW26SSJK118과 MW26SSJK105입니다.", READ)).isNotEmpty();
        List<Outcome> two = List.of(NOV, OCT);
        assertThat(MeetingRanks.kept("10월에는 MW26SSJK118이 판매 금액 1위였고 11월에는 MW26SSSB101이 판매 금액 1위입니다.", two)).isEmpty();
        assertThat(MeetingRanks.kept("10월에는 MW26SSSB101이 판매 금액 1위였고 11월에는 MW26SSJK118이 판매 금액 1위입니다.", two)).isNotEmpty();
        assertThat(MeetingRanks.kept("두 달 모두 판매 금액 1위는 MW26SSSB101입니다.", two)).isEmpty();
        assertThat(MeetingRanks.kept("10월과 11월 모두 순매출이 늘었습니다.", List.of(NOV))).as("순위를 말하지 않았다").isNotEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"MW26SSSB101 재고를 최소 30개로 채우세요.", "가장 많이 팔린 MW26SSBT101의 재고 부족이 가장 급합니다.", "11월 판매 금액 4위 MW26SSSB101의 재고를 최우선으로 확인하세요."})
    @DisplayName("순위가 아닌 말은 둔다")
    void notRank(String t) { assertThat(MeetingRanks.kept(t, READ)).isEqualTo(t); }

    @Test
    @DisplayName("분류를 좁혀 읽은 순위는 그 분류를 말한 문장에만 쓴다")
    void category() {
        List<Outcome> outer = List.of(read("product_stat", List.of(row(1, "MW26SSJK118", "Biker Jacket", 124, 234_360_000), row(2, "MW26SSJK105", "Khaki Jacket", 115, 217_350_000)), Map.of("from", "2026-11-01", "to", "2026-11-30", "category", "아우터"), Map.of()));
        assertThat(MeetingRanks.kept("11월 판매 금액 1위는 MW26SSJK118입니다.", outer)).isEmpty();
        assertThat(MeetingRanks.kept("11월 아우터 판매 금액 1위는 MW26SSJK118입니다.", outer)).isNotEmpty();
        assertThat(MeetingRanks.kept("11월 신발 중 판매 금액 1위는 MW26SSJK118입니다.", READ)).isEmpty();
    }

    @Test
    @DisplayName("회의13: 틀린 문장부터 빼고 앞의 맞는 문장은 둔다. 순위 자료가 없으면 순위를 말할 수 없다")
    void cut() {
        String first = "11월 판매 금액 1위는 Curved Hem Cropped Biker Jacket(MW26SSJK118)으로 234,360,000원입니다.";
        assertThat(MeetingRanks.kept(first + " 2위는 Chelsea Loafer Boots In Mustard로 200,660,000원입니다. 이 상품의 재고를 확인하세요.", READ)).isEqualTo(first);
        assertThat(MeetingRanks.kept(first, List.of())).isEmpty();
        assertThat(MeetingRanks.kept("순매출은 1원입니다.", List.of())).isEqualTo("순매출은 1원입니다.");
    }
}
