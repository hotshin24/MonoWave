package com.shop.ai.answer;

import com.shop.ai.tool.AiToolGate.Outcome;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;






public final class SalesParts {

    private static final Map<String, String[]> WORDS = Map.of("orderPart", new String[]{"주문 수가 늘어", "주문 수가 줄어"}, "perOrderPart", new String[]{"주문당 결제 금액이 커져", "주문당 결제 금액이 작아져"},
            "cancelPart", new String[]{"취소·환불이 줄어", "취소·환불이 늘어"});
    private static final List<String> KEYS = List.of("orderPart", "perOrderPart", "cancelPart");

    /** 없으면 "주문 수가 늘어"가 원인의 답으로 읽힌다 */
    static final String NOT_WHY = "계산으로 나눈 것이고, 그렇게 된 까닭은 이 자료에 없습니다.";

    private SalesParts() {}

    /** @return 몫을 적은 문장. 견주지 않았거나 몫의 합이 차이와 다르면 null */
    public static String line(Outcome o) {
        Map<String, Object> s = o.summary();
        if (!o.ok() || !o.tool().equals("sales_stat") || !(s.get("netSalesDiff") instanceof Number) || KEYS.stream().anyMatch(k -> !(s.get(k) instanceof Number))) return null;
        if (o.conditions().get(com.shop.stat.DataBreaks.CONDITION) != null) return null;   // 자료를 만든 방법이 달라 생긴 차이는 나누어 풀지 않는다
        long diff = Ko.num(s.get("netSalesDiff"));
        if (diff == 0 || KEYS.stream().mapToLong(k -> Ko.num(s.get(k))).sum() != diff) return null;
        List<String> l = new ArrayList<>();
        for (String k : KEYS) {
            long n = Ko.num(s.get(k));
            if (n != 0) l.add(WORDS.get(k)[n > 0 ? 0 : 1] + " " + (n > 0 ? "+" : "-") + Ko.won(Math.abs(n)));
        }
        return "순매출의 차이를 나누면 " + String.join(", ", l) + "입니다. " + NOT_WHY;
    }

    /** 글이 순매출의 차이를 말했는데 그 몫을 다 적지 않았으면 붙인다 */
    public static String add(String text, Collection<Outcome> evidence) {
        if (text == null) return null;
        for (Outcome o : evidence) {
            String line = line(o);
            String said = text;
            if (line != null && says(said, o, "netSalesDiff") && !said.contains(line) && !KEYS.stream().allMatch(k -> Ko.num(o.summary().get(k)) == 0 || says(said, o, k))) text = said.stripTrailing() + " " + line;
        }
        return text;
    }

    private static boolean says(String text, Outcome o, String key) {
        return java.util.regex.Pattern.compile("(?<![0-9,])" + Ko.n(Math.abs(Ko.num(o.summary().get(key)))) + "(?![0-9,])").matcher(text).find();
    }

    public static AiAnswer add(AiAnswer a, Collection<Outcome> evidence) {
        String t = a == null ? null : add(a.text(), evidence);
        return t == null || t.equals(a.text()) ? a : a.withText(t);
    }

    /** 회의의 종합: 차이를 말한 줄에 붙인다. 어느 줄에든 몫이 이미 있으면 그대로다 */
    public static AiAnswer.Synthesis add(AiAnswer.Synthesis s, Collection<Outcome> evidence) {
        if (s == null) return null;
        String whole = String.join(" ", s.findings().stream().map(AiAnswer.Finding::text).toList());
        if (add(whole, evidence).equals(whole)) return s;
        List<AiAnswer.Finding> l = new ArrayList<>();
        boolean done = false;
        for (AiAnswer.Finding f : s.findings()) {
            String t = done ? f.text() : add(f.text(), evidence);
            done |= !t.equals(f.text());
            l.add(new AiAnswer.Finding(t, f.agents()));
        }
        return new AiAnswer.Synthesis(List.copyOf(l), s.actions());
    }
}
