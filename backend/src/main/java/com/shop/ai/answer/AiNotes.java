package com.shop.ai.answer;

import com.shop.ai.tool.AiToolGate.Outcome;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 상품 찾기, 사진, 음성의 "AI의 말": 서버의 문장과 상품 카드는 그대로 두고, 모델이 쓴 글에서 {@link AiNote}가 남긴 의견만 따로 싣는다.
 * 보인 상품이 없거나, 조회나 화면 동작이 실패했거나, 사진을 알아보지 못했으면 싣지 않는다
 */
public final class AiNotes {

    private AiNotes() {}

    /** @param raw 모델의 마지막 답(JSON) @param read 이번에 부른 도구의 결과 모두 */
    public static AiAnswer add(AiAnswer a, String raw, Collection<Outcome> read) {
        if (a == null || a.products().isEmpty() || !a.missingParts().isEmpty() || PhotoWords.UNCLEAR.equals(a.text()) || ShopKo.say("가", PhotoWords.UNCLEAR).equals(a.text()) || read.stream().anyMatch(o -> !o.ok())) return a;
        Set<String> shown = a.products().stream().map(AiAnswer.Product::styleNo).collect(Collectors.toSet());
        // 화면에 보인 상품의 글만 근거로 본다: 이름을 대지 않은 문장은 보인 상품 모두를 말하는 것으로 읽힌다
        List<Outcome> seen = read.stream().map(o -> new Outcome(o.tool(), null, o.args(), o.freeTextChars(), o.warehouses(), o.brands(), o.asOf(),
                o.rows().stream().filter(r -> shown.contains(Objects.toString(r.get("styleNo"), ""))).toList(), Map.of(), Map.of(), 0, o.truncated())).toList();
        String text;
        try {
            text = AiAnswerReader.JSON.readTree(raw.strip().replaceAll("^```(?:json)?\\s*|\\s*```$", "")).path("text").asString("");
        } catch (RuntimeException e) {
            return a;
        }
        String kept = AiNote.kept(text, seen);
        return kept.isBlank() || a.text().contains(kept) ? a : a.withNote(kept);
    }
}
