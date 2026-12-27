package com.shop.ai.answer;

import com.shop.ai.answer.AiAnswerReader.Rules;
import com.shop.ai.search.ProductSearch;
import com.shop.ai.search.SearchState;
import com.shop.ai.search.SearchState.Kind;
import com.shop.ai.search.SearchState.Source;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 사진 검색의 답에는 모델의 글이 하나도 나가지 않는다 : 글, 상품의 까닭, 표 제목, 확인할 점, 물음 */
class PhotoWordsTest {

    private static final String MARK = "It's that jacket on a slender frame";

    private static AiAnswer read(boolean sent, String features) {
        Outcome o = new Outcome("product_info", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 25, 10, 0), List.of(Map.of("styleNo", "MW26FWCT101", "styleNm", "Coat")), Map.of(), Map.of(), 1, false);
        String raw = "{\"text\":\"" + MARK + "\",\"products\":[{\"styleNo\":\"MW26FWCT101\",\"why\":\"" + MARK + "\"}],\"checkPoints\":[\"" + MARK + "\"],\"tables\":[{\"ref\":\"r1\",\"title\":\"" + MARK + "\",\"columns\":[\"styleNm\"],\"rows\":[0]}],"
                + "\"choices\":{\"question\":\"" + MARK + "\",\"options\":[{\"kind\":\"TEXT\",\"value\":\"" + MARK + "\"},{\"kind\":\"TEXT\",\"value\":\"Another one\"}]},\"imageFeatures\":" + features + "}";
        return AiAnswerReader.read(raw, "", Map.of("r1", o), new Rules(List.of(), Map.of(), Map.of(), Map.of(), false, false, false, true, sent));
    }

    @Test
    @DisplayName("사진을 보낸 답과 이어 물은 답 모두")
    void noModelWords() {
        for (boolean sent : new boolean[]{true, false}) {
            AiAnswer a = read(sent, "{\"type\":\"COAT\",\"color\":\"BLACK\",\"fit\":null,\"pattern\":null}");
            assertThat(a.toString()).as("사진 " + sent).doesNotContain(MARK);
            assertThat(a.text()).isEqualTo(sent ? PhotoWords.SIMILAR : PhotoWords.FOUND);
            assertThat(a.products()).hasSize(1);
        }
        AiAnswer unclear = read(true, "null");
        assertThat(unclear.toString()).doesNotContain(MARK);
        assertThat(unclear.products()).isEmpty();
    }

    private static String line(String type, String color, String category, String... colors) {
        SearchState s = SearchState.EMPTY;
        if (category != null) s = s.set(Kind.CATEGORY, List.of(category), true);
        if (colors.length > 0) s = s.set(Kind.COLOR, List.of(colors), true);
        return PhotoWords.line(new AiAnswer.ImageFeatures(type, color, null, null), new ProductSearch.Result(s, List.of(), 1, 0, List.of(), true, 0, List.of(), List.of(), Map.of(), List.of(), null, List.of()));
    }

    @Test
    @DisplayName("HX-14: 사진에서 읽은 종류나 색과 다른 조건으로 찾았으면 비슷하다고 하지 않는다. 상위나 하위 분류, 읽지 못한 것, 여러 색은 어긋난 것이 아니다")
    void notSimilar() {
        for (String l : List.of(line("COAT", "BLACK", "OUTER/COAT", "BLACK"), line("COAT", "BLACK", "OUTER"), line("COAT", "BLACK", "OUTER/COAT/TRENCH"), line("COAT", "BLACK", null), line(null, "BLACK", "BAG/TOTE", "BLACK"), line("COAT", null, "OUTER/COAT", "RED"),
                line("COAT", "MULTI", "OUTER/COAT", "RED"), line("COAT", "NAVY", "OUTER/COAT", "BLACK", "NAVY"))) assertThat(l).isEqualTo(PhotoWords.SIMILAR);
        for (String l : List.of(line("HAT", "BLACK", "OUTER/COAT", "BLACK"), line("SNEAKERS", null, "SHOES/BOOTS"), line("COAT", "RED", "OUTER/COAT", "BLACK"))) assertThat(l).isEqualTo(PhotoWords.DIFFERENT).doesNotContain("similar");
        for (String type : PhotoWords.TYPES) assertThat(line(type, null, "OUTER/NONE")).as(type + "의 분류").isEqualTo(PhotoWords.DIFFERENT);
    }

    @Test
    @DisplayName("HX-50: 고객이 말한 조건을 빼고 찾았으면 조건에 맞는 상품이라고 하지 않는다. 사진에서 읽은 조건만 뺐으면 비슷한 상품이라고 한다")
    void relaxedIsNotAMatch() {
        for (Source from : Source.values()) {
            ProductSearch.Result r = new ProductSearch.Result(SearchState.EMPTY, List.of(new SearchState.Condition(Kind.SIZE, "XXL", false, from)), 1, 0, List.of(), true, 0, List.of(), List.of(), Map.of(), List.of(), null, List.of());
            assertThat(PhotoWords.found(r)).as("이어 물음 " + from).isEqualTo(PhotoWords.CLOSEST).doesNotContain("match your filters");
            boolean said = from == Source.MESSAGE || from == Source.CHOICE;
            assertThat(PhotoWords.line(new AiAnswer.ImageFeatures("COAT", "BLACK", null, null), r)).as("사진과 함께 " + from).isEqualTo(said ? PhotoWords.CLOSEST : PhotoWords.SIMILAR);
        }
        assertThat(PhotoWords.found(null)).isEqualTo(PhotoWords.FOUND);
    }

    @Test
    @DisplayName("우리말로 물으면 우리말로. 서버의 문장은 하나도 빠짐없이 옮겨져 있고, 글이 없으면 영어다")
    void korean() {
        for (String l : List.of(PhotoWords.UNCLEAR, PhotoWords.SIMILAR, PhotoWords.NONE, PhotoWords.FOUND, PhotoWords.TABLE, PhotoWords.CLOSEST, PhotoWords.DIFFERENT)) {
            assertThat(ShopKo.say("이거랑 비슷한 거", l)).as(l).matches("(?s).*[가-힣].*").doesNotMatch("(?s).*[A-Za-z].*");
            assertThat(ShopKo.say("", l)).isEqualTo(l);
        }
        assertThat(PhotoWords.found(null, "더 싼 거")).isEqualTo("조건에 맞는 상품입니다.");
        assertThat(PhotoWords.line(null, null, "비슷한 거")).startsWith("저희 상품 가운데 비슷한 것입니다.");
        ProductSearch.Result black = new ProductSearch.Result(SearchState.EMPTY.set(Kind.COLOR, List.of("BLACK"), true), List.of(), 1, 0, List.of(), true, 0, List.of(), List.of(), Map.of(), List.of(), null, List.of());
        AiAnswer.ImageFeatures seen = new AiAnswer.ImageFeatures("COAT", "BLACK", null, null);
        assertThat(PhotoWords.reason(seen, "BK", black, "비슷한 거")).isEqualTo("블랙 색상이 있습니다.");
        assertThat(PhotoWords.reason(seen, "BK", black, "")).isEqualTo("Available in black.");
        assertThat(PhotoWords.reason(seen, null, black, "비슷한 거")).isEmpty();
    }
}
