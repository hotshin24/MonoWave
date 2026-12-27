package com.shop.ai.answer;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * 자료와 어긋난 문장만 빼고 나머지를 보인다 (자연어 시연). 검사를 느슨하게 하지 않는다: 남은 문장은 모두 같은 검사를 지난 것이다.
 * 뺀 문장에 기대는 말이 남아 뜻이 바뀌지 않게 이어진 문장도 함께 뺀다. 뺀 것이 앞의 말을 제한하는 문장("다만 …")이면 그 문단을 통째로 뺀다: 결론만 남으면 거꾸로 읽힌다.
 */
final class Sentences {

    private Sentences() {}

    /** @param removed 뺀 문장의 수. 이어져서 뺀 것도 센다 */
    record Kept(String text, int removed) {
        String notice() { return removed == 1 ? "확인하지 못한 문장 하나를 뺐습니다." : "확인하지 못한 문장 " + removed + "개를 뺐습니다."; }
    }

    /** 앞 문장에 기대는 문장의 처음 */
    private static final Pattern LEANS = Pattern.compile("^(?:[-*•] ?)?(?:이는|이것|이 때문|이때|이처럼|이렇게|이런|이러한|이를|이 (?:중|가운데|값|수|상품|요청|주문|작업|차이|기간|금액|비율)|그중|그 (?:중|가운데|결과|때문|다음|뒤|밖|값|수|상품|요청|주문|차이|금액)|그래서|그러므로|그러면|그렇|그런데|그러나|그래도|그리고|따라서|때문에|하지만|반면|반대로|다만|단,|즉|결국|특히|또한?[ ,]|같은 |해당 |둘 |두 (?:값|상품|기간)|나머지|여기|위 |앞의 |이보다|그보다|이 외|그 외)"),
    /** 앞의 말을 좁히거나 뒤집는 문장 */
    LIMITS = Pattern.compile("^(?:[-*•] ?)?(?:다만|단,|하지만|그러나|그런데|그래도|반면|반대로)|(?:제외|예외)(?:하|입|이)|아직 |주의"),
    /** 뒤의 말에 조건을 다는 문장 */
    PREMISE = Pattern.compile("(?:경우|기준|가정|조건|한해)(?:에|이|입|으|로|만|는|은|[ ,.]|$)|(?:하|이|으)?면[ ,]");

    private static final Pattern NUMBERED = Pattern.compile("^[0-9]{1,2}[.)]$"), SPLIT = Pattern.compile("(?<=[.!?。])\\s+"), LEAD = Pattern.compile("(?:다음과 같습니다[.:]?|아래와 같습니다[.:]?|:)$");

    static Kept keep(String text, Predicate<String> ok) {
        List<String> out = new ArrayList<>();
        int removed = 0;
        boolean dropped = false;   // 바로 앞의 말이 빠졌는가. 줄을 넘어서도 이어진다
        for (String line : text.split("\\n")) {
            if (line.isBlank()) {
                out.add("");
                continue;
            }
            List<String> all = sentences(line), kept = new ArrayList<>();
            boolean whole = false, rest = false;
            for (String s : all) {
                boolean bad = !ok.test(s);
                if (rest || bad || dropped && LEANS.matcher(s).find()) {
                    removed++;
                    dropped = true;
                    if (bad && LIMITS.matcher(s).find()) whole = true;
                    if (bad && PREMISE.matcher(s).find()) rest = true;
                } else {
                    kept.add(s);
                    dropped = false;
                }
            }
            if (whole) {
                removed += kept.size();
                kept.clear();
                dropped = true;
                // 앞 줄을 제한하던 말이면 그 앞 줄도 뺀다
                if (LIMITS.matcher(all.getFirst()).find() && !ok.test(all.getFirst())) while (!out.isEmpty()) {
                    String before = out.removeLast();
                    if (before.isBlank()) continue;
                    removed += sentences(before).size();
                    break;
                }
            }
            if (!kept.isEmpty()) out.add(String.join(" ", kept));
        }
        // 뒤에 올 것이 모두 빠진 머리말
        if (removed > 0) for (int i = out.size() - 1; i >= 0; i--) if (LEAD.matcher(out.get(i).strip()).find() && (i + 1 == out.size() || out.get(i + 1).isBlank())) {
            out.remove(i);
            removed++;
        }
        return new Kept(String.join("\n", out).replaceAll("\\n{3,}", "\n\n").strip(), removed);
    }

    /** "1. 코트는 …"의 번호는 다음 글과 한 문장이다 */
    private static List<String> sentences(String line) {
        List<String> out = new ArrayList<>();
        String number = "";
        for (String s : SPLIT.split(line.strip())) {
            if (NUMBERED.matcher(s).matches()) number = s + " ";
            else {
                out.add(number + s);
                number = "";
            }
        }
        if (!number.isEmpty()) out.add(number.strip());
        return out;
    }
}
