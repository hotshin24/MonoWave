package com.shop.ai.answer;

import com.shop.ai.tool.AiToolGate.Outcome;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * AI의 문장을 뺀 답에 서버가 붙이는 전체의 값. 표에는 나눈 줄만 있어, 물은 전체가 답 어디에도 없던 일이 있었다 (12-27 시험대 매출-2).
 * 줄을 모두 더한 값이 조회의 합계와 똑같은 칸만 전체라고 부른다: 평균이나 잘린 조회는 붙이지 않는다
 */
final class WholeSum {

    private WholeSum() {}

    /** @param text 지금까지의 답. 이미 말한 값은 다시 적지 않는다. @return 붙일 한 문장, 없으면 null */
    static String of(String text, Collection<Outcome> evidence, Map<String, String> labels) {
        List<String> said = new ArrayList<>();
        for (Outcome o : evidence) {
            if (!o.ok() || o.truncated() || o.rows().size() < 2) continue;
            for (String key : o.rows().getFirst().keySet()) {
                String unit = key.equals("discount") || key.matches(".*(?:Amt|[nN]etSales)") ? "원" : key.matches(".*Cnt") ? "건" : null;
                if (unit == null || labels.get(key) == null || !(o.summary().get(key) instanceof Number whole)) continue;
                BigDecimal sum = BigDecimal.ZERO, all = new BigDecimal(whole.toString());
                for (Map<String, Object> r : o.rows()) sum = r.get(key) instanceof Number n && sum != null ? sum.add(new BigDecimal(n.toString())) : null;
                String shown = String.format("%,d", all.toBigInteger());
                String line = labels.get(key) + " " + shown + unit;
                if (sum != null && sum.compareTo(all) == 0 && all.stripTrailingZeros().scale() <= 0 && !text.contains(shown) && !said.contains(line) && said.size() < 3) said.add(line);
            }
        }
        return said.isEmpty() ? null : "조회한 전체: " + String.join(", ", said) + ".";
    }
}
