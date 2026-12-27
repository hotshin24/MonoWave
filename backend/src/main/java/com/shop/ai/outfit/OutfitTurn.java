package com.shop.ai.outfit;

import com.shop.ai.engine.Picks;
import com.shop.ai.search.SearchAnswer.Choices;

import java.util.List;
import java.util.Map;

/**
 * 코디 도구가 답 검사로 넘기는 것. 모델은 묶음 번호만 고른다. offer는 묶음이 없을 때 서버가 만든 단추
 *
 * @param first 이번 호출이 새로 준 첫 묶음의 번호. 새 묶음을 못 만들었으면 null (sets에는 같은 실행의 앞 묶음이 남아 있을 수 있다)
 */
public record OutfitTurn(OutfitState state, Map<String, List<OutfitState.Item>> sets, Choices offer, String said, String first) implements Picks {
    public OutfitTurn(OutfitState state, Map<String, List<OutfitState.Item>> sets, Choices offer, String said) { this(state, sets, offer, said, sets.isEmpty() ? null : sets.keySet().iterator().next()); }

    public OutfitTurn(OutfitState state, Map<String, List<OutfitState.Item>> sets, Choices offer) { this(state, sets, offer, null); }

    @Override public String pickKey() { return first == null ? null : "outfitSet"; }
}
