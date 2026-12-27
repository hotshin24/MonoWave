package com.shop.ai.answer;

import com.shop.ai.answer.AiAnswer.Table;
import com.shop.ai.tool.AiToolGate.Outcome;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 두 기간을 견준 매출의 표: 기간마다 한 줄, 첫 칸은 기간, 이른 기간이 위.
 * 날짜·주·달로 나눈 매출의 줄은 이번 기간의 것뿐이라, 모델이 그 줄로 "10월과 11월 비교" 표를 만들면 한 달만 보인다 (12-27 실제 답).
 * 값은 같은 조회의 summary와 조회 조건의 날짜에서만 온다.
 */
final class PeriodTable {

    static final String PERIOD = "기간";
    /** 이번 기간의 칸 → 앞 기간의 칸. 할인은 차이만 있다 */
    private static final Map<String, String> BEFORE = Map.of("netSales", "previousNetSales", "orderCnt", "previousOrderCnt", "paidAmt", "previousPaidAmt", "canceled", "previousCanceled",
            "perOrderAmt", "previousPerOrderAmt", "dailyNetSales", "previousDailyNetSales");
    private static final List<String> USUAL = List.of("netSales", "orderCnt", "paidAmt", "canceled");
    /** 줄이 시간으로 나뉜 것: 앞 기간의 줄이 없다 */
    private static final Set<String> BY_TIME = Set.of("주", "달");

    private PeriodTable() {}

    /**
     * @param cols 모델이 고른 칸
     * @param rows 모델이 고른 줄 수
     * @return 대신 보일 표. 견준 것이 아니거나, 모델의 표가 기간 안의 흐름을 보이는 것이면 null
     */
    static Table instead(Outcome o, Collection<String> cols, int rows, String title, Map<String, String> labels) {
        if (!o.tool().equals("sales_stat") || !BY_TIME.contains(String.valueOf(o.conditions().get("groupBy"))) && o.conditions().get("groupBy") != null) return null;
        if (rows > 1 && (cols.contains("date") || cols.contains("segment")) && !title.contains("비교")) return null;
        BigDecimal now = number(o, "netSales"), before = number(o, "previousNetSales"), diff = number(o, "netSalesDiff");
        // 끝나지 않은 오늘이 든 합계는 앞 기간과 견준 값이 아니다. 두 줄로 나란히 두면 견주게 된다
        if (now == null || before == null || diff == null || now.subtract(before).compareTo(diff) != 0) return null;
        Object from = o.conditions().get("from"), to = o.conditions().get("to"), previousFrom = o.conditions().get("previousFrom"), previousTo = o.conditions().get("previousTo");
        if (from == null || to == null || previousFrom == null || previousTo == null) return null;
        LinkedHashSet<String> keys = new LinkedHashSet<>(cols);
        keys.removeIf(k -> previous(o, k) == null);
        if (keys.size() < 2) USUAL.stream().filter(k -> previous(o, k) != null).forEach(keys::add);
        List<String> names = new ArrayList<>(List.of(PERIOD)), a = new ArrayList<>(List.of(name(from, to))), b = new ArrayList<>(List.of(name(previousFrom, previousTo)));
        for (String k : keys) {
            names.add(labels.getOrDefault(k, k));
            a.add(number(o, k).toPlainString());
            b.add(previous(o, k).toPlainString());
        }
        return new Table(title, names, from.toString().compareTo(previousFrom.toString()) < 0 ? List.of(a, b) : List.of(b, a));
    }

    /** 앞 기간의 값. 두 기간의 값이 모두 있을 때만 */
    private static BigDecimal previous(Outcome o, String key) {
        BigDecimal now = number(o, key);
        if (now == null) return null;
        if (!key.equals("discount")) return BEFORE.containsKey(key) ? number(o, BEFORE.get(key)) : null;
        BigDecimal diff = number(o, "discountDiff");
        return diff == null ? null : now.subtract(diff);
    }

    private static BigDecimal number(Outcome o, String key) { return o.summary().get(key) instanceof Number n ? new BigDecimal(n.toString()) : null; }

    private static String name(Object from, Object to) { return from.equals(to) ? from.toString() : from + " ~ " + to; }
}
