package com.shop.ai.answer;

import com.shop.ai.tool.AiToolGate.Outcome;
import com.shop.stat.DataBreaks;

import java.util.Collection;
import java.util.List;

/** 자료의 경계 안내({@link DataBreaks})를 모델이 빠뜨려도 서버가 답에 붙인다 */
public final class DataNotes {

    private DataNotes() {}

    public static List<String> of(Collection<Outcome> evidence) {
        return evidence.stream().filter(Outcome::ok).map(o -> o.conditions().get(DataBreaks.CONDITION)).filter(String.class::isInstance).map(String.class::cast).distinct().toList();
    }

    public static AiAnswer add(AiAnswer a, Collection<Outcome> evidence) {
        if (a == null) return null;
        String text = a.text() == null ? "" : a.text();
        List<String> more = of(evidence).stream().filter(n -> !text.contains(n)).toList();
        return more.isEmpty() ? a : a.withText((text.isBlank() ? "" : text + "\n") + "자료 안내: " + String.join(" ", more));
    }
}
