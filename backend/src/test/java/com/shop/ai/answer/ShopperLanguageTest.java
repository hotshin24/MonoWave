package com.shop.ai.answer;

import com.shop.ai.answer.AiAnswerReader.Rules;
import com.shop.ai.search.ProductSearch.Hit;
import com.shop.ai.search.ProductSearch.Result;
import com.shop.ai.search.SearchAnswer;
import com.shop.ai.search.SearchState;
import com.shop.ai.search.SearchState.Kind;
import com.shop.ai.search.SearchState.Source;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 고객이 쓴 글에서 마지막 답까지: 서버가 쓰는 글은 고객의 언어이고, 단추의 글자와 상품 이름은 화면의 말(영어) 그대로다 */
class ShopperLanguageTest {

    private static final Rules FINDER = new Rules(List.of(), Map.of(), Map.of(), Map.of(), false).forFinder();
    private static final Hit COAT = new Hit("MW26FWCT101", "Wool Coat", BigDecimal.valueOf(199_000), 0, "BK", List.of("Black"), List.of("M", "L"), "Main: 90% Wool", "", false, false);
    private static final String NOW = "[지금 2026-12-27 09:00 KST]\n", KO = "[앞선 질문] 검정 코트 보여 주세요\n[앞선 답] 조건에 맞는 상품이 하나 있습니다.\n", EN = "[앞선 질문] show me black coats\n[앞선 답] Here is the one style that matches.\n";
    private static final String RAW = "{\"text\":\"The model wrote this.\",\"checkPoints\":[],\"tables\":[],\"products\":[{\"styleNo\":\"MW26FWCT101\",\"why\":\"\"}],\"imageFeatures\":{\"type\":\"COAT\",\"color\":\"BLACK\",\"fit\":null,\"pattern\":null},"
            + "\"choices\":{\"question\":\"Which size?\",\"options\":[{\"kind\":\"SIZE\",\"value\":\"M\"},{\"kind\":\"SIZE\",\"value\":\"L\"}]}}";

    private static AiAnswer answer(Rules rules, String before, String said, String shownToModel) {
        SearchState s = SearchState.EMPTY.set(Kind.CATEGORY, List.of("OUTER/COAT"), true, Source.MESSAGE).set(Kind.COLOR, List.of("BLACK"), true, Source.MESSAGE);
        Result r = new Result(s, List.of(), 1, 1, List.of(COAT), true, 0, List.of(), List.of(), Map.of("OUTER/COAT", "Coats"), List.of(), null, List.of());
        Outcome o = new Outcome("find_products", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 9, 0), List.of(Map.of("styleNo", "MW26FWCT101", "styleNm", "Wool Coat")), Map.of(), Map.of(), 1, false, new SearchAnswer.Turn(r, said), null);
        return AiAnswerReader.read(RAW, before + NOW + shownToModel, Map.of("r1", o), rules);
    }

    private static Rules photo(boolean sent) { return new Rules(List.of(), Map.of(), Map.of(), Map.of(), false, false, false, true, sent); }

    private static void labelsStayEnglish(AiAnswer a) { if (a.choices() != null) assertThat(a.choices().options()).extracting(SearchAnswer.Button::label).containsExactly("Size M", "Size L"); }

    @Test
    @DisplayName("상품 찾기: 글, 까닭, 되묻는 말이 고객의 언어다. 앞 대화의 언어가 달라도 이번에 쓴 글을 따른다")
    void finder() {
        AiAnswer ko = answer(FINDER, EN, "검정 코트", "검정 코트"), en = answer(FINDER, KO, "black coats", "black coats");
        assertThat(ko.text()).isEqualTo("조건에 맞는 상품이 하나 있습니다.");
        assertThat(ko.products()).extracting(AiAnswer.Product::why).containsExactly("맞는 조건: 코트, 블랙");
        assertThat(ko.choices().question()).isEqualTo("무엇을 바꿔 볼까요?");
        assertThat(en.text()).isEqualTo("Here is the one style that matches.");
        assertThat(en.products()).extracting(AiAnswer.Product::why).containsExactly("Matches: Coats, Black");
        assertThat(en.choices().question()).isEqualTo("What would you like to change?");
        labelsStayEnglish(ko);
        labelsStayEnglish(en);
    }

    @Test
    @DisplayName("단추만 누른 답은 마지막으로 쓴 글의 언어다. 쓴 글이 없는 대화면 영어다")
    void button() {
        assertThat(answer(FINDER, KO, "", "Size M").text()).isEqualTo("조건에 맞는 상품이 하나 있습니다.");
        assertThat(answer(FINDER, KO, "", "Size M").products()).extracting(AiAnswer.Product::why).containsExactly("맞는 조건: 코트, 블랙");
        assertThat(answer(FINDER, KO + EN, "", "Size M").text()).isEqualTo("Here is the one style that matches.");
        assertThat(answer(FINDER, "", "", "Size M").text()).isEqualTo("Here is the one style that matches.");
    }

    @Test
    @DisplayName("사진 찾기: 사진과 함께 쓴 글, 사진 뒤에 이어 쓴 글의 언어. 글 없이 사진만 보내면 영어다")
    void photos() {
        AiAnswer ko = answer(photo(true), "", "비슷한 거 찾아 주세요", "비슷한 거 찾아 주세요");
        assertThat(ko.text()).startsWith("저희 상품 가운데 비슷한 것입니다.").doesNotContain("model");
        assertThat(ko.products()).extracting(AiAnswer.Product::why).containsExactly("블랙 색상이 있습니다.");
        labelsStayEnglish(ko);
        assertThat(answer(photo(false), KO, "더 싼 거", "더 싼 거").text()).isEqualTo("조건에 맞는 상품입니다.");
        assertThat(answer(photo(false), KO, "", "Size M").text()).isEqualTo("조건에 맞는 상품입니다.");
        AiAnswer en = answer(photo(true), "", "find something like this", "find something like this");
        assertThat(en.text()).isEqualTo(PhotoWords.SIMILAR);
        assertThat(en.products()).extracting(AiAnswer.Product::why).containsExactly("Available in black.");
        assertThat(answer(photo(true), "", "", "").text()).isEqualTo(PhotoWords.SIMILAR);
    }
}
