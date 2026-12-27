package com.shop.ai.answer;

import com.shop.ai.search.ProductSearch;
import com.shop.ai.search.SearchState;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

/** 모델 종류와 상품 건수에 관계없이 적용 조건이 없으면 다시 묻는다. */
class FinderNoConditionsTest {
    private static final ProductSearch.Hit HIT = new ProductSearch.Hit("STYLE1", "Coat", BigDecimal.TEN, 0, null,
            List.of(), List.of(), "", "", false, false);
    private static ProductSearch.Result result(SearchState state, int total, List<String> missing) {
        return new ProductSearch.Result(state, List.of(), total, total, total == 0 ? List.of() : List.of(HIT),
                true, 0, List.of(), List.of(), Map.of(), missing, null, List.of());
    }

    @Test void unrecognizedUmbrellasDoNotMakeEveryStyleAMatch() {
        var found = result(SearchState.EMPTY, 239, List.of());
        assertThat(ShopTalk.result(found)).contains("What are you looking for?").doesNotContain("239", "styles that match");
        assertThat(FinderWords.say("Do you sell umbrellas?", found, null, null, Map.of()).text())
                .contains("What are you looking for?").doesNotContain("239", "styles that match");
    }

    @Test void emptyCatalogStillAsksForConditions() {
        assertThat(ShopTalk.result(result(SearchState.EMPTY, 0, List.of())))
                .contains("What are you looking for?").doesNotContain("matches all of your conditions");
    }

    @Test void modelTextCannotClaimAnUnfilteredMatch() {
        assertThat(ShopTalk.kept("We found 239 styles that match.", "Do you sell umbrellas?", List.of(),
                result(SearchState.EMPTY, 239, List.of()))).contains("What are you looking for?").doesNotContain("239");
    }

    @Test void missingWordPriceIsDisclosedAlongsideClarification() {
        var found = result(SearchState.EMPTY, 239, List.of("Price written in words (please use digits)"));
        assertThat(FinderWords.say("two million won at most", found, null, null, Map.of()).text())
                .contains("What are you looking for?", "We couldn't apply: Price written in words")
                .doesNotContain("conditions we could apply");
    }

    @Test void appliedPriceKeepsTheExistingMatchCount() {
        var state = SearchState.EMPTY.set(SearchState.Kind.MAX_PRICE, List.of("2000000"), true, SearchState.Source.MESSAGE);
        assertThat(ShopTalk.result(result(state, 239, List.of()))).contains("We found 239 styles that match.");
    }
}
