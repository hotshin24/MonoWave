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






public final class ZeroStatus {

    /** 도구가 안내(note)에 적는 말. 숫자를 넣지 않는다 */
    public static final String NONE = "건이 없는 것: ";
    private static final Pattern ZERO = Pattern.compile("(?<![0-9,.])0 ?건");
    private static final int NEAR = 20;

    private ZeroStatus() {}

    /** 확인된 "0건"을 지운 글 */
    static String known(String s, Collection<Outcome> evidence) {
        if (!ZERO.matcher(s).find()) return s;
        Set<String> some = new HashSet<>(), none = new HashSet<>();
        for (Outcome o : evidence) if (o.ok()) {
            for (var r : o.rows()) for (String k : List.of("status", "reason")) if (r.get(k) instanceof String name) some.add(name);
            String note = Objects.toString(o.conditions().get("note"), "");
            int at = note.indexOf(NONE);
            if (at >= 0) none.addAll(List.of(note.substring(at + NONE.length()).replaceAll("[.]$", "").split(", ")));
        }
        none.removeAll(some);   // 다른 기간이나 다른 도구의 줄에 있으면 어느 쪽의 말인지 모른다
        if (none.isEmpty()) return s;
        Set<String> all = new HashSet<>(some);
        all.addAll(none);
        // 긴 이름을 먼저 본다: "결제 완료"를 "완료"로 읽지 않는다
        Pattern names = Pattern.compile(all.stream().sorted(Comparator.comparingInt(String::length).reversed()).map(Pattern::quote).collect(java.util.stream.Collectors.joining("|")));
        return ZERO.matcher(s).replaceAll(z -> {
            String before = s.substring(Math.max(0, z.start() - NEAR), z.start()), last = null;
            Matcher m = names.matcher(before);
            int end = 0;
            while (m.find()) {
                last = m.group();
                end = m.end();
            }
            // 이름과 0건 사이에 다른 수나 쉼표가 있으면 다른 것의 0건이다
            return Matcher.quoteReplacement(last != null && none.contains(last) && !before.substring(end).matches(".*[0-9,.].*") ? "없음" : z.group());
        });
    }
}
