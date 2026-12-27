package com.shop.ai.run;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.shop.ai.answer.AiAnswer;
import com.shop.ai.answer.AiAnswer.Line;
import com.shop.ai.answer.AiAnswer.Lineup;
import com.shop.ai.answer.Ko;
import com.shop.ai.answer.MeetingWords.Goods;
import com.shop.ai.run.MeetingConflicts.Seen;
import tools.jackson.databind.JsonNode;

/**
 * 회의가 찾은 상품을 판매와 재고로 나란히 놓은 목록, 그리고 다음 회차가 "그중"이라고 할 때 그 목록을 조건으로 좁히는 일 (12-27 첫 블라인드).
 * 모두 서버가 한다: 앞 목록을 모델이 기억하거나 거르게 하면 빠지거나 다른 상품이 섞인다. 읽은 조건은 글에 그대로 적고, 읽지 못한 조건은 거르지 않았다고 적는다.
 */
final class MeetingList {
    private MeetingList() {}

    static final int MOST = 10;

    /** 앞에 나온 상품들을 가리키는 말. "그 가운데"처럼 앞을 가리키는 말이 있어야만 좁힌다: "재고 10장 이하 상품"은 새로 묻는 것이다 */
    private static final Pattern THOSE = Pattern.compile("(?:그|이|요|저) ?(?:중|가운데)|(?:그|이|저) ?(?:상품|제품|품목|옷|것|아이템|목록|리스트|표|결과)들?|(?:그|이|저)것들|(?:거|여)기(?:서|에서)|(?:아까|방금|앞(?:의|에서|서)?|위(?:의|에서)?|이전) ?[^.?!]{0,14}?(?:상품|제품|품목|목록|리스트|표|결과|것)");

    /** 여럿을 가리키는 말. 하나를 가리키는 말("그 상품")은 조건이 있을 때만 목록으로 본다: 상품 하나를 두고 이어 묻는 것일 수 있다 */
    private static final Pattern MANY = Pattern.compile("(?:그|이|요|저) ?(?:중|가운데)|들|목록|리스트|표|(?:거|여)기(?:서|에서)");
    private static final Pattern STYLE = Pattern.compile("MW[0-9A-Z]{6,}");

    /** 이번 질문이 앞 회차의 목록을 가리키면 그 상품들. 아니면 null */
    static List<String> carried(String now, JsonNode previous, Asked asked) {
        if (previous == null || STYLE.matcher(now).find()) return null;   // 품번을 적었으면 그 상품을 묻는 것이다
        Matcher m = THOSE.matcher(now);
        if (!m.find() || !asked.any() && !MANY.matcher(now).find()) return null;
        Set<String> l = new LinkedHashSet<>();
        previous.path("lineup").path("lines").forEach(x -> l.add(x.path("styleNo").asString("")));
        l.remove("");
        return l.isEmpty() ? null : List.copyOf(l);
    }

    // ---- 조건
    enum What { STOCK, LOWEST, SOLD }

    record Condition(What what, String op, long n) {
        boolean met(Line l) {
            Long v = value(l, what);
            return v != null && switch (op) { case "이하" -> v <= n; case "미만" -> v < n; case "이상" -> v >= n; default -> v > n; };
        }

        String text() { return name(what) + " " + Ko.n(n) + "개 " + op; }
    }

    /** @param order 재고나 판매의 차례로 놓으라는 말. 없으면 null @param first 차례의 앞 몇 개만. 없으면 null @param unread 숫자가 있는데 적용하지 못한 조건이 있는가 */
    record Asked(List<Condition> conditions, What order, boolean fewFirst, Integer first, boolean unread) {
        boolean any() { return !conditions.isEmpty() || order != null; }

        String text() {
            List<String> l = new ArrayList<>(conditions.stream().map(Condition::text).toList());
            if (order != null) l.add(Ko.subject(name(order)) + (fewFirst ? " 적은 것부터" : " 많은 것부터") + (first == null ? "" : " " + first + "개"));
            return String.join(", ", l);
        }
    }

    private static final String NUM = "([0-9][0-9,]*)", UNIT = " ?(?:장|개|벌|켤레|점)?(?:이|가|은|는|을|를|도|보다|밖에)? ?", OP = "(이하|미만|이상|초과|넘|적|많|안 ?(?:되|돼|남)|못 ?되)";
    private static final Pattern STOCK_N = Pattern.compile("(?:재고|남은|남아|남았)(?:(?!팔|판매)[^0-9.?!]){0,14}" + NUM + UNIT + OP), N_STOCK = Pattern.compile(NUM + UNIT + OP + "(?:(?!팔|판매)[^0-9.?!,]){0,6}(?:남|재고)"),
            SOLD_N = Pattern.compile("(?:팔린|팔렸|판매)(?:(?!재고|남)[^0-9.?!]){0,14}" + NUM + UNIT + OP), N_SOLD = Pattern.compile(NUM + UNIT + OP + "(?:(?!재고|남)[^0-9.?!,]){0,6}(?:팔|판매)");
    private static final Pattern BY_OPTION = Pattern.compile("사이즈|옵션|컬러|색상"), NONE_LEFT = Pattern.compile("품절|재고(?:가|는|도)? ?(?:하나도 |전혀 |아예 )?없|(?:하나|한 ?장)도 ?(?:안|없|남지)|다 ?팔린"),
            FEW = Pattern.compile("재고(?:가|는|도)? ?(?:얼마 ?)?(?:적|부족|모자|없어 ?가|간당|빠듯|안 ?남)|(?:거의|얼마) ?(?:안 ?남|없)|곧 ?(?:떨어|품절|동)"), PLENTY = Pattern.compile("재고(?:가|는|도)? ?(?:충분|넉넉|여유|많|남아)"),
            LEAST = Pattern.compile("재고(?:가|는)? ?(?:가장|제일|젤) ?(적|많)|(?:가장|제일|젤) ?재고(?:가|는)? ?(적|많)|재고(?:가|는)? ?(적|많)은 ?(?:순|것부터|거부터)"), MOST_SOLD = Pattern.compile("(?:가장|제일|젤) ?(많이|적게|안) ?팔린|(많이|적게|안) ?팔린 ?(?:순|것부터|거부터)"),
            FIRST = Pattern.compile("([0-9]{1,2}|한|두|세|네|다섯|하나|둘|셋|넷) ?(?:개|가지|상품)?만"), OTHER = Pattern.compile("[0-9][0-9,.]* ?(?:%|퍼센트|프로|원|만 ?원|천 ?원|억)|(?:반품|취소|할인|가격|매출|마진)[^.?!]{0,12}[0-9]+[^.?!]{0,6}(?:이하|미만|이상|초과|넘)");
    private static final Map<String, Integer> COUNT = Map.of("한", 1, "하나", 1, "두", 2, "둘", 2, "세", 3, "셋", 3, "네", 4, "넷", 4, "다섯", 5);

    /** @param low 옵션의 재고가 적다고 보는 수. 화면의 "남은 수량" 정책값과 같다 */
    static Asked asked(String now, int low) {
        String q = now.replaceAll("MW[0-9A-Z]{6,}", " ").replaceAll("\\s+", " ");
        What stock = BY_OPTION.matcher(q).find() ? What.LOWEST : What.STOCK;
        Set<Condition> l = new LinkedHashSet<>();
        for (Pattern p : List.of(STOCK_N, N_STOCK)) each(p, q, stock, l);
        for (Pattern p : List.of(SOLD_N, N_SOLD)) each(p, q, What.SOLD, l);
        What order = null;
        boolean few = true;
        Matcher m = LEAST.matcher(q);
        if (m.find()) {
            order = What.STOCK;
            few = java.util.stream.IntStream.rangeClosed(1, 3).mapToObj(m::group).anyMatch("적"::equals);
        } else if ((m = MOST_SOLD.matcher(q)).find()) {
            order = What.SOLD;
            few = !"많이".equals(m.group(1) == null ? m.group(2) : m.group(1));
        }
        boolean aboutStock = l.stream().anyMatch(c -> c.what() != What.SOLD) || order == What.STOCK;
        if (!aboutStock && NONE_LEFT.matcher(q).find()) l.add(new Condition(What.LOWEST, "이하", 0));
        else if (!aboutStock && FEW.matcher(q).find()) l.add(new Condition(What.LOWEST, "이하", low));
        else if (!aboutStock && PLENTY.matcher(q).find()) l.add(new Condition(What.LOWEST, "초과", low));
        Integer first = null;
        if (order != null) {
            m = FIRST.matcher(q);
            first = m.find() ? (Integer) COUNT.getOrDefault(m.group(1), m.group(1).matches("[0-9]+") ? Integer.valueOf(m.group(1)) : 1) : null;
        }
        return new Asked(List.copyOf(l), order, few, first, OTHER.matcher(q).find());
    }

    private static void each(Pattern p, String q, What what, Set<Condition> out) {
        Matcher m = p.matcher(q);
        while (m.find()) {
            String n = m.group(1).replace(",", ""), op = m.group(2).replace(" ", "");
            if (n.isEmpty() || n.length() > 9) continue;
            out.add(new Condition(what, switch (op) { case "이하", "미만", "이상", "초과" -> op; case "넘", "많" -> "초과"; default -> "미만"; }, Long.parseLong(n)));
        }
    }

    private static String name(What w) { return switch (w) { case STOCK -> "모든 옵션을 더한 재고"; case LOWEST -> "가장 적은 옵션의 재고"; case SOLD -> "판매 수량"; }; }

    private static Long value(Line l, What w) { return switch (w) { case STOCK -> l.stockQty(); case LOWEST -> l.low() == null ? null : (Long) l.low().qty(); case SOLD -> l.soldQty(); }; }

    // ---- 목록

    /** 나란히 놓을 상품. 앞 목록을 가리켰으면 그것이고, 아니면 판매 순위 → 팔린 수량보다 재고가 적은 것 → 결재를 기다리는 요청의 상품 → 재고를 읽은 상품 */
    static List<String> styles(List<Seen> seen, List<String> carried) {
        if (carried != null) return carried.stream().limit(MOST).toList();
        for (List<String> l : List.of(sales(seen, null) == null ? List.<String>of() : order(sales(seen, null)), in(seen, "selling_short"), List.copyOf(MeetingConflicts.requested(seen)), in(seen, "stock_search"))) if (!l.isEmpty()) return l.stream().distinct().limit(MOST).toList();
        return List.of();
    }

    private static List<String> in(List<Seen> seen, String tool) { return seen.stream().filter(s -> s.tool().equals(tool)).flatMap(s -> s.rows().stream()).map(r -> r.get("styleNo")).filter(Objects::nonNull).map(Object::toString).toList(); }

    private static List<String> order(Seen s) { return s.rows().stream().filter(r -> r.get("styleNo") != null && MeetingConflicts.place(r) != null).sorted(Comparator.comparingLong(r -> Ko.num(MeetingConflicts.place(r)))).map(r -> r.get("styleNo").toString()).toList(); }

    /** 순위가 있는 상품 통계 하나. 기간이 다른 둘의 값을 한 줄에 섞지 않는다. 앞 목록이 있으면 그 상품이 모두 든 것이어야 한다 */
    private static Seen sales(List<Seen> seen, List<String> all) {
        return seen.stream().filter(s -> s.tool().equals("product_stat")).filter(s -> { List<String> l = order(s); return !l.isEmpty() && (all == null || l.containsAll(all)); }).findFirst().orElse(null);
    }

    /**
     * @param carried 앞 목록을 가리켰으면 그 상품들, 아니면 null
     * @return 놓을 것이 없으면 null
     */
    static Lineup of(List<Seen> seen, List<String> carried, JsonNode previous, Asked asked, Function<String, Goods> goods) {
        List<String> nos = styles(seen, carried);
        if (nos.isEmpty()) return null;
        Seen now = sales(seen, carried == null ? null : nos);
        JsonNode was = carried == null || now != null ? null : previous.path("lineup");
        Map<String, Map<String, Object>> sold = new LinkedHashMap<>();
        if (now != null) now.rows().stream().filter(r -> r.get("styleNo") != null).forEach(r -> sold.putIfAbsent(r.get("styleNo").toString(), r));
        List<Line> l = new ArrayList<>();
        String readAt = null;
        for (String no : nos) {
            AiAnswer.Stock k = MeetingConflicts.stock(seen, no);
            if (k != null) readAt = k.readAt();
            Map<String, Object> r = sold.getOrDefault(no, Map.of());
            JsonNode w = was == null ? null : was.path("lines").valueStream().filter(x -> no.equals(x.path("styleNo").asString(""))).findFirst().orElse(null);
            String name = goods.apply(no).name() != null ? goods.apply(no).name() : r.get("name") != null ? r.get("name").toString() : w != null ? w.path("name").asString(null) : null;
            l.add(new Line(no, name, w != null ? number(w, "rank") : r.isEmpty() ? null : number(MeetingConflicts.place(r)), w != null ? number(w, "soldQty") : number(r.get("soldQty")), w != null ? number(w, "salesAmt") : number(r.get("salesAmt")),
                    k == null ? null : k.totalQty(), k == null || k.options().isEmpty() ? null : k.options().getFirst()));
        }
        String from = was != null ? was.path("from").asString(null) : now == null || now.period() == null ? null : now.period().split(" ~ ")[0], to = was != null ? was.path("to").asString(null) : now == null || now.period() == null ? null : now.period().split(" ~ ")[1];
        String rankBy = was != null ? was.path("rankBy").asString(null) : now == null ? null : now.rows().stream().anyMatch(r -> r.get("rank") != null) ? AiAnswer.BY_SALES : AiAnswer.BY_QTY;
        boolean stock = l.stream().anyMatch(x -> x.stockQty() != null);
        if (carried == null) {
            // 판매와 재고가 다 있을 때만 화면에 보인다. 하나뿐이면 도우미의 표와 같다. 다음 회차가 가리킬 수 있게 목록은 남긴다
            boolean both = stock && l.stream().filter(x -> x.stockQty() != null && x.soldQty() != null).count() >= 1;
            long unread = l.stream().filter(x -> x.stockQty() == null).count();
            return new Lineup(both ? "상품 " + l.size() + "개의 판매와 재고를 나란히 놓았습니다." + basis(from, to) + (unread == 0 ? "" : " " + unread + "개는 재고를 다 읽지 못해 비워 두었습니다.") : null, l, from, to, rankBy, readAt);
        }
        List<Line> kept = new ArrayList<>(l);
        Predicate<Line> unknown = x -> asked.conditions().stream().anyMatch(c -> value(x, c.what()) == null) || asked.order() != null && value(x, asked.order()) == null;
        long lost = l.stream().filter(unknown).count();
        kept.removeIf(unknown.or(x -> asked.conditions().stream().anyMatch(c -> !c.met(x))));
        if (asked.order() != null) kept.sort(asked.fewFirst() ? Comparator.comparing(x -> value(x, asked.order())) : Comparator.comparing((Line x) -> value(x, asked.order())).reversed());
        if (asked.first() != null && asked.first() < kept.size()) kept = new ArrayList<>(kept.subList(0, asked.first()));
        String text = "앞 회의에서 나온 상품 " + l.size() + "개";
        if (!asked.any()) text += "의 지금 재고를 다시 읽었습니다. 조건으로 좁히지는 않았습니다.";
        else if (lost == l.size()) text += "를 조건으로 좁히지 못했습니다. 조건에 쓸 값을 읽지 못했습니다.";
        else text += " 가운데 조건에 맞는 것은 " + (kept.isEmpty() ? "없습니다." : kept.size() + "개입니다.") + " 적용한 조건: " + asked.text() + "." + (lost == 0 ? "" : " 값을 읽지 못한 " + lost + "개는 넣지 않았습니다.");
        if (asked.unread()) text += " 금액, 비율, 반품 같은 다른 숫자의 조건은 이 목록에 적용하지 않았습니다.";
        return new Lineup(text + basis(from, to), List.copyOf(kept), from, to, rankBy, readAt);
    }

    private static String basis(String from, String to) { return from == null || to == null ? "" : " 판매는 " + from + " ~ " + to + ", 재고는 지금 주문할 수 있는 수입니다."; }

    private static Long number(Object v) { return v instanceof Number n ? (Long) n.longValue() : null; }

    private static Long number(JsonNode n, String key) { return n.path(key).isNumber() ? (Long) n.path(key).asLong() : null; }

    /** 총괄이 모을 때 읽는 줄. 서버가 고른 것과 다른 상품을 들지 않게 글도 함께 준다 */
    static String told(Lineup u) {
        return u == null || u.text() == null ? "" : "\n[서버가 정리한 상품 목록. 이 목록과 다르게 고르지 않는다] " + u.text() + u.lines().stream().map(x -> "\n- " + x.styleNo() + (x.name() == null ? "" : " " + x.name()) + (x.rank() == null ? "" : ", 판매 순위 " + x.rank() + "위") + (x.soldQty() == null ? "" : ", " + x.soldQty() + "장 판매")
                + (x.stockQty() == null ? "" : ", 재고 " + x.stockQty() + "장") + (x.low() == null ? "" : ", 가장 적은 옵션 " + x.low().color() + " / " + x.low().size() + " " + x.low().qty() + "장")).collect(Collectors.joining());
    }

    static List<Map<String, Object>> rows(Lineup u) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (u == null || u.text() == null) return out;
        Map<String, Object> cnt = new LinkedHashMap<>();
        cnt.put("lineupCnt", u.lines().size());
        out.add(cnt);
        for (Line x : u.lines()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("styleNo", x.styleNo());
            if (x.rank() != null) m.put("rank", x.rank());
            if (x.soldQty() != null) m.put("soldQty", x.soldQty());
            if (x.salesAmt() != null) m.put("salesAmt", x.salesAmt());
            if (x.stockQty() != null) m.put("orderableQty", x.stockQty());
            if (x.low() != null) out.add(Map.of("styleNo", x.styleNo(), "color", x.low().color(), "size", x.low().size(), "orderableQty", x.low().qty()));
            out.add(m);
        }
        return out;
    }
}
