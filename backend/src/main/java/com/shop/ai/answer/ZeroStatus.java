package com.shop.ai.answer;

import com.shop.ai.tool.AiToolGate.Outcome;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 건이 있는 상태를 "0건"이라고 한 문장. 0건인 상태도 줄로 주면서(운영-3) 0이 자료에 있는 수가 되어, 어느 상태의 0인지를 여기서 본다 */
final class ZeroStatus {

    private static final Pattern ZERO = Pattern.compile("(?<![0-9,.])0 ?건");
    private static final int NEAR = 20;

    private ZeroStatus() {}

    static boolean wrong(String s, Collection<Outcome> evidence) {
        if (!ZERO.matcher(s).find()) return false;
        Set<String> some = new HashSet<>(), none = new HashSet<>();
        for (Outcome o : evidence) if (o.ok()) {
            for (var r : o.rows()) if (r.get("status") instanceof String name && r.get("count") instanceof Number n) (n.longValue() > 0 ? some : none).add(name);
            String note = Objects.toString(o.conditions().get("note"), "");
            int at = note.indexOf("0건인 것: ");
            if (at >= 0) none.addAll(List.of(note.substring(at + 7).replaceAll("[.]$", "").split(", ")));
        }
        some.removeAll(none);   // 기간이 다른 조회에서는 0건일 수 있다
        if (some.isEmpty()) return false;
        Set<String> all = new HashSet<>(some);
        all.addAll(none);
        // 긴 이름을 먼저 본다: "결제 완료"를 "완료"로 읽지 않는다
        Pattern names = Pattern.compile(all.stream().sorted(Comparator.comparingInt(String::length).reversed()).map(Pattern::quote).collect(java.util.stream.Collectors.joining("|")));
        Matcher z = ZERO.matcher(s);
        while (z.find()) {
            String before = s.substring(Math.max(0, z.start() - NEAR), z.start()), last = null;
            Matcher m = names.matcher(before);
            int end = 0;
            while (m.find()) {
                last = m.group();
                end = m.end();
            }
            if (last != null && some.contains(last) && !before.substring(end).matches(".*[0-9,.].*")) return true;   // 사이에 다른 수나 쉼표가 있으면 다른 것의 0건이다
        }
        return false;
    }
}
