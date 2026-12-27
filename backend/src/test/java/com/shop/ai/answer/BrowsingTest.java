package com.shop.ai.answer;

import com.shop.ai.search.ProductSearch;
import com.shop.ai.search.SearchAnswer;
import com.shop.ai.search.SearchState;
import com.shop.ai.search.SearchState.Condition;
import com.shop.ai.search.SearchState.Kind;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** : 조건 없이 찾은 답. 알아듣지 못한 말이면 상품, 건수, 단추까지 빼고 되묻고, 그냥 둘러보는 말이면 전처럼 상품을 보인다 */
class BrowsingTest {

    private static final AiAnswerReader.Rules FINDER = new AiAnswerReader.Rules(List.of(), Map.of(), Map.of(), Map.of(), false).forFinder();
    private static final ProductSearch.Hit COAT = new ProductSearch.Hit("MW26FWCT101", "Wool Coat", BigDecimal.valueOf(199_000), 0, "BK", List.of("Black"), List.of("M"), "Main: 90% Wool", "", false, false);

    /** 실제 실행에서 답을 읽는 곳이 받는 글에는 이런 앞글이 붙는다. 고객이 쓴 글로 잘못 보면 둘러보는 말도 되묻는다 */
    private static final String PROMPT = "[앞선 질문] umbrellas\n[지금 2026-12-27 09:00 KST]\nCategories: OUTER/COAT Coats\n";

    private static ProductSearch.Result result(SearchState s, List<Condition> removed) {
        return new ProductSearch.Result(s, List.of(), 239, 239, List.of(COAT), true, 0, List.of(), List.of(), Map.of(), List.of(), null, removed);
    }

    private static AiAnswer answer(String asked, ProductSearch.Result r) { return answer(asked, null, r); }

    private static AiAnswer answer(String asked, String noFilter, ProductSearch.Result r) {
        Outcome o = new Outcome("find_products", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 9, 0), List.of(Map.of("styleNo", "MW26FWCT101", "styleNm", "Wool Coat")), Map.of(), Map.of(), 239, true, new SearchAnswer.Turn(r, asked, noFilter), null);
        return AiAnswerReader.read("{\"text\":\"We found 239 styles.\",\"checkPoints\":[],\"tables\":[],\"products\":[{\"styleNo\":\"MW26FWCT101\",\"why\":\"\"}],\"choices\":{\"question\":\"Which size?\",\"options\":[{\"kind\":\"SIZE\",\"value\":\"M\"},{\"kind\":\"SIZE\",\"value\":\"L\"}]}}", PROMPT + asked, Map.of("r1", o), FINDER);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Do you sell umbrellas?", "umbrellas", "Do you have new umbrellas?", "Show me something for my dog", "What is the weather today?", "우산 있어요?", "새 우산 보여 주세요", "볼캡 있나요?", "주얼리 추천해 주세요", "옷걸이 있어요?", "asdf"})
    @DisplayName("알아듣지 못한 말: 되묻고, 상품 카드와 건수와 단추가 함께 빠진다")
    void unclear(String asked) {
        AiAnswer a = answer(asked, result(SearchState.EMPTY, List.of()));
        assertThat(a.text()).isEqualTo(ShopKo.say(asked, FinderWords.HELP));   // 고객이 쓴 언어로
        assertThat(a.products()).isEmpty();
        assertThat(a.search()).isNull();
        assertThat(a.choices()).isNull();
        assertThat(a.toString()).doesNotContain("239");
    }

    @ParameterizedTest
    @ValueSource(strings = {"What's new?", "What’s new this week?", "Show me new arrivals", "Show me something nice", "anything", "I'm just browsing", "What do you recommend?", "Show me the cheapest first", "best sellers please", "신상품 보여 주세요", "요즘 인기 있는 옷 추천해 주세요", "그냥 구경만 할게요 뭐 있어요?", "아무거나 보여줘"})
    @DisplayName("둘러보는 말: 상품과 건수를 보이고, 맞는 상품이라고 하지는 않는다")
    void browsing(String asked) {
        AiAnswer a = answer(asked, result(SearchState.EMPTY, List.of()));
        assertThat(a.products()).extracting(AiAnswer.Product::styleNo).containsExactly("MW26FWCT101");
        assertThat(a.search().totalCount()).isEqualTo(239);
        assertThat(a.text()).startsWith(ShopKo.korean(asked) ? "저희 상품 가운데 일부입니다." : "Here are some of our styles.").doesNotContain("match", "맞는");
    }

    @Test
    @DisplayName("뜻은 모델이 읽는다: 낱말표에 없는 말도 모델이 둘러본다고 읽으면 상품을 보이고, 팔지 않는 것이라고 읽으면 되묻는다. 조건이 있으면 모델의 말로 바뀌지 않는다")
    void modelReads() {
        AiAnswer trip = answer("다음 주에 여행 가는데 편하게 입을 만한 옷 추천해 줘", "BROWSE", result(SearchState.EMPTY, List.of()));
        assertThat(trip.products()).hasSize(1);
        assertThat(trip.text()).doesNotContain("match");
        AiAnswer no = answer("anything like an umbrella", "NOT_SOLD", result(SearchState.EMPTY, List.of()));
        assertThat(no.products()).isEmpty();
        assertThat(no.search()).isNull();
        assertThat(no.text()).isEqualTo(FinderWords.NOT_SOLD);
        assertThat(answer("우산 같은 거", "NOT_SOLD", result(SearchState.EMPTY, List.of())).text()).startsWith("그 상품의 분류는 저희에게 없습니다.").doesNotContain("239");
        assertThat(answer("What's new?", "UNCLEAR", result(SearchState.EMPTY, List.of())).products()).isEmpty();
        assertThat(answer("a coat", "NOT_SOLD", result(SearchState.EMPTY.set(Kind.CATEGORY, List.of("OUTER/COAT"), true), List.of())).products()).hasSize(1);
    }

    @Test
    @DisplayName("조건을 빼 달라고 했거나 무엇은 싫다고 한 말은 알아들은 말이다")
    void understood() {
        assertThat(answer("forget the navy", result(SearchState.EMPTY, List.of(new Condition(Kind.COLOR, "NAVY", true)))).products()).hasSize(1);
        assertThat(answer("no wool", result(new SearchState(List.of(), List.of(), List.of(), List.of(), null, List.of("MATERIAL=WOOL")), List.of())).products()).hasSize(1);
        assertThat(answer("a coat", result(SearchState.EMPTY.set(Kind.CATEGORY, List.of("OUTER/COAT"), true), List.of())).text()).startsWith("We found 239 styles that match.");
    }
}
