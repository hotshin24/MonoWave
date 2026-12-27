package com.shop.ai.search;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

/** 해석하지 못한 글자 금액을 기존 미적용 조건 안내에 싣는다. 금액을 추정하지 않는다. */
class StatedWordPriceNoticeTest {
    @Test void wordBudgetIsNotSilentlyDropped() {
        var stated = new Said("I'm looking for a coat for my wife, two million won at most.", List::of).stated();
        assertThat(stated.values(SearchState.Kind.MAX_PRICE)).isEmpty();
        assertThat(stated.notes(SearchState.EMPTY, Map.of())).contains("Price written in words (please use digits)");
    }

    @Test void earlierBudgetDoesNotHideANewUnreadBudget() {
        var stated = new Said("two million won at most", List::of).stated();
        var old = SearchState.EMPTY.set(SearchState.Kind.MAX_PRICE, List.of("1000000"), true, SearchState.Source.MESSAGE);
        assertThat(stated.notes(old, Map.of())).contains("Price written in words (please use digits)");
    }

    @Test void numericAndAlreadySupportedWordBudgetsHaveNoUnreadWarning() {
        for (String text : List.of("2 million won at most", "under 200,000 won", "up to a million won", "under half a million won")) {
            assertThat(new Said(text, List::of).stated().notes(SearchState.EMPTY, Map.of()))
                    .as(text).doesNotContain("Price written in words (please use digits)");
        }
    }

    @Test void followerCountIsNotAWordPrice() {
        assertThat(new Said("a coat for someone with two million followers", List::of).stated().notes(SearchState.EMPTY, Map.of()))
                .doesNotContain("Price written in words (please use digits)");
    }
}
