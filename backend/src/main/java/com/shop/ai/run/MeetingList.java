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

    /** 앞에 나온 상품들을 가리키는 말. 이런 말이 있어야만 좁힌다: "재고 10장 이하 상품"은 새로 묻는 것이다. "이 중요한", "이 표현"은 가리키는 말이 아니다 */
    private static final String END = "(?=[ ,.?!]|$|(?:에서|에|의|은|는|을|를|이|가|도|만)(?:[ ,.?!]|$))";
    private static final String THE_MANY = "(?<![가-힣])(?:(?:그|이|요) ?(?:중|가운데)" + END + "|(?:그|이|저) ?(?:상품|제품|품목|옷|아이템)들" + END + "|(?:그|이|저)것들" + END + "|(?:그|이|위|앞) ?(?:의 )?(?:목록|리스트|표)" + END + "|(?:거|여)기(?:서|에서)" + END + "|(?:아까|방금|앞에서|앞의|위의|이전) ?[^.?!0-9]{0,10}?(?:상품들|제품들|품목들|목록|리스트|표)" + END + ")";
    private static final String THE_ONE = "(?<![가-힣])(?:그|이) ?(?:상품|제품|품목|옷)" + END;
    /** 여럿을 가리키는 말, 하나일 수도 있는 말. 하나일 수도 있는 말("그 상품")은 조건이 있을 때만 목록으로 본다 */
    private static final Pattern MANY = Pattern.compile(THE_MANY), ONE = Pattern.compile(THE_ONE);
    /** "그 상품들 말고", "그중에 없는": 앞 목록이 아닌 것을 묻는다 */
    private static final Pattern NOT_THOSE = Pattern.compile("(?:" + THE_MANY + "|" + THE_ONE + ")(?:에서|에|의|은|는|을|를|이|가)? ?(?:말고|빼고|빼면|제외|외에|이외|아닌|아니|없는|없던|안 ?나온)");
    private static final Pattern STYLE = Pattern.compile("MW[0-9A-Z]{6,}");

    /** 이번 질문이 앞 회차의 목록을 가리키면 그 상품들. 아니면 null */
    static List<String> carried(String now, JsonNode previous, Asked asked) {
        if (previous == null || STYLE.matcher(now).find()) return null;   // 품번을 적었으면 그 상품을 묻는 것이다
        if (NOT_THOSE.matcher(now).find() || !MANY.matcher(now).find() && !(asked.any() && ONE.matcher(now).find())) return null;
        // "100장 넘게 팔린 상품 보여 줘. 그중 …"의 그중은 앞 회의가 아니라 바로 앞의 말이다
        Matcher m = POINTS.matcher(now);
        if (m.find() && java.util.Arrays.stream(now.substring(0, m.start()).split("[\\s,.?!~]+")).anyMatch(w -> !w.isEmpty() && !LEAD.matcher(w).matches())) return null;
        Set<String> l = new LinkedHashSet<>();
        previous.path("lineup").path("lines").forEach(x -> l.add(x.path("styleNo").asString("")));
        l.remove("");
        return l.isEmpty() ? null : List.copyOf(l);
    }

    // ---- 조건
    enum What { STOCK, LOWEST, SOLD }

    /** 이번 질문이 말한 기간이 앞 목록의 판매 기간인가. 기간을 말하지 않았으면 null을 받아 거짓이고, 그때는 글에 기간의 말이 있는지로 정한다 */
    static boolean same(com.shop.ai.answer.Periods.Asked period, JsonNode previous) {
        JsonNode u = previous == null ? null : previous.path("lineup");
        return period != null && u != null && String.valueOf(period.from()).equals(u.path("from").asString("")) && String.valueOf(period.to()).equals(u.path("to").asString(""));
    }

    record Condition(What what, String op, long n) {
        boolean met(Line l) {
            Long v = value(l, what);
            return v != null && switch (op) { case "이하" -> v <= n; case "미만" -> v < n; case "이상" -> v >= n; default -> v > n; };
        }

        String text() { return name(what) + " " + Ko.n(n) + "개 " + op; }
    }

    /** @param order 재고나 판매의 차례로 놓으라는 말. 없으면 null @param first 차례의 앞 몇 개만. 없으면 null @param unread 재고나 판매의 조건으로 보이는데 뜻을 확실히 읽지 못했는가. 그러면 조건이 하나도 없다: 반은 읽고 반은 빠뜨린 목록을 보이지 않는다 */
    record Asked(List<Condition> conditions, What order, boolean fewFirst, Integer first, boolean unread) {
        boolean any() { return !conditions.isEmpty() || order != null; }

        String text() {
            List<String> l = new ArrayList<>(conditions.stream().map(Condition::text).toList());
            if (order != null) l.add(Ko.subject(name(order)) + (fewFirst ? " 적은 것부터" : " 많은 것부터") + (first == null ? "" : " " + first + "개"));
            return String.join(", ", l);
        }
    }

    // 정해 둔 모양의 말만 조건으로 읽고 그 자리를 지운다. 지우고 남은 말이 모두 아는 말일 때만 거른다. 위험한 말을 찾는 방식은 끝이 없다: "이하는 됐고", "이하의 반대", "입고 예정 재고"
    private static final String N = "(?<![0-9,.~-])([0-9]{1,3}(?:,[0-9]{3})+|[0-9]{1,7})(?![0-9,.~-]) ?(?:장|개|벌|켤레|점)?",
            OP = "(?: ?(이하|미만|이상|초과)(?:인|로|이고|이면서|이며|만큼|의)?|(?:을|를|이|가)? ?(넘)(?:게|는|은)|보다 ?(적|많)(?:은|게|이|고)|(?:도|이|가)? ?(?:채 )?(안 ?되|안 ?돼|못 ?되)(?:는|게)?)(?=[ ,.?!]|$)";
    private static final Pattern STOCK_N = Pattern.compile("재고(?:량|수량| 수량)?(?:이|가|은|는|도)? ?(?:지금 |현재 |총 |모두 )?" + N + OP + "(?: ?남(?:은|아 ?있는))?"), N_LEFT = Pattern.compile(N + OP + " ?남(?:은|아 ?있는)"),
            SOLD_N = Pattern.compile("(?:(?:판매 ?수량|판매량|팔린 ?(?:수량|수|게|건|것))(?:이|가|은|는|도)?|판매(?!가)) ?" + N + OP + "(?: ?팔린)?"), N_SOLD = Pattern.compile(N + OP + " ?팔(?:린|렸는데|렸고|리고|렸지만)");
    private static final Pattern BY_OPTION = Pattern.compile("사이즈|옵션"), NONE_LEFT = Pattern.compile("품절(?:된|인|난)|재고(?:가|는)? ?(?:하나도 |전혀 )?(?:없는|0인)"), FEW = Pattern.compile("재고(?:가|는)? ?(?:얼마 )?(?:적은|부족한|모자란|안 남은)(?! ?(?:순|것부터|거부터))|(?:얼마|거의) 안 남은"), PLENTY = Pattern.compile("재고(?:가|는)? ?(?:충분한|넉넉한|여유 ?있는|많은)(?! ?(?:순|것부터|거부터))"),
            LEAST = Pattern.compile("재고(?:가|는)? ?(?:가장|제일) (적|많)은(?: ?(?:순|것부터|순서)(?:으로|대로)?)?|재고(?:가|는)? ?(적|많)은 ?(?:순|것부터|순서)(?:으로|대로)?"), MOST_SOLD = Pattern.compile("(?:가장|제일) (많이|적게) 팔린(?: ?(?:순|것부터|순서)(?:으로|대로)?)?|(많이|적게) 팔린 ?(?:순|것부터|순서)(?:으로|대로)?"),
            FIRST = Pattern.compile("(?<![0-9가-힣])([0-9]{1,2}|한|두|세|네|다섯) ?(?:개|가지)만"), TIME = Pattern.compile("(?:이번|지난|저번|다음) ?(?:주|달|해)(?:에|의)?|오늘|어제|그제|최근|올해|작년|주말|평일|동안|하루|[0-9]+ ?(?:년|월|일|주|시간)");
    /** 가리키는 말의 앞에 와도 되는 말. 다른 말이 있으면 바로 앞의 말을 가리키는 것으로 본다: "코트를 보여 줘. 그중 …" */
    private static final Pattern LEAD = Pattern.compile("그럼|그러면|그렇다면|다시|아까|방금|이제|이번엔|이번에는|혹시|네|응|좋아요?|자|그래요?|고마워요?|알겠어요?|오케이");

    /** 조건을 바꾸지 않는 말. 여기에 없는 말이 하나라도 남으면 거르지 않는다 */
    private static final Pattern PLAIN = Pattern.compile("(?:것|거|건|게|걸|상품|제품|품목)(?:들)?(?:만|은|는|을|를|이|가|도|들만)?|만|인|이고|그리고|하고|(?:보여|추려|골라|알려|뽑아|찾아)(?:주세요|줘요?|줄래요?|주실래요)?|줘요?|주세요|줄래요?|있어요?|있나요?|있는|있을까요?|뭐야|뭐예요|뭐가|뭔가요|무엇인가요|어떤|어느|좀|다시|그럼|그러면|한번|지금|현재|가운데|중|중에|중에서|팔린|남은|재고|재고가|재고도|재고를|사이즈가|사이즈도|옵션이|옵션도");
    /** 조건으로 보이는 말. 이것이 있는데 읽지 못했을 때만 읽지 못했다고 적는다 */
    private static final Pattern LIKE = Pattern.compile("이하|미만|이상|초과|넘[는게은지]|품절|부족|모자|넉넉|충분|적은|적게|많은|많이|상위|하위|없는|장|벌|켤레"), WHY = Pattern.compile("이유|원인|왜|어떻게|설명");
    private static final Pattern POINTS = Pattern.compile("(?:" + THE_MANY + "|" + THE_ONE + ")(?:에서|에|의|은|는|을|를|이|가|도|만)?");
    private static final Pattern ABOUT = Pattern.compile("재고|남은|남아|남았|품절|팔[린리렸]|판매");
    private static final Map<String, Integer> COUNT = Map.of("한", 1, "두", 2, "세", 3, "네", 4, "다섯", 5);

    /**
     * @param low 옵션의 재고가 적다고 보는 수. 화면의 "남은 수량" 정책값과 같다
     * @param samePeriod 이번 질문이 말한 기간이 앞 목록의 판매 기간과 같은가. 다른 기간을 말했으면 앞 기간의 판매로 거르지 않는다
     */
    static Asked asked(String now, int low, boolean samePeriod) {
        String q = STYLE.matcher(now).replaceAll(" ").replaceAll("\\s+", " ").strip();
        boolean about = ABOUT.matcher(q).find() && LIKE.matcher(q).find() && !WHY.matcher(q).find();
        if (samePeriod) q = TIME.matcher(q).replaceAll(" ");
        else if (TIME.matcher(q).find()) return new Asked(List.of(), null, false, null, about);
        What stock = BY_OPTION.matcher(q).find() ? What.LOWEST : What.STOCK, order = null;
        List<Condition> l = new ArrayList<>();
        boolean few = true;
        q = each(STOCK_N, q, stock, l);
        q = each(SOLD_N, q, What.SOLD, l);
        q = each(N_LEFT, q, stock, l);
        q = each(N_SOLD, q, What.SOLD, l);
        Matcher m = LEAST.matcher(q);
        if (m.find()) {
            order = What.STOCK;
            few = "적".equals(m.group(1) == null ? m.group(2) : m.group(1));
            q = cut(q, m);
        }
        m = MOST_SOLD.matcher(q);
        if (m.find()) {
            if (order != null) return new Asked(List.of(), null, false, null, true);   // 차례를 둘 말했다
            order = What.SOLD;
            few = "적게".equals(m.group(1) == null ? m.group(2) : m.group(1));
            q = cut(q, m);
        }
        for (Map.Entry<Pattern, Condition> w : List.of(Map.entry(NONE_LEFT, new Condition(stock, "이하", 0)), Map.entry(FEW, new Condition(What.LOWEST, "이하", low)), Map.entry(PLENTY, new Condition(What.LOWEST, "초과", low)))) {
            m = w.getKey().matcher(q);
            if (m.find()) { l.add(w.getValue()); q = cut(q, m); }
        }
        Integer first = null;
        m = FIRST.matcher(q);
        if (order != null && m.find()) {
            first = COUNT.containsKey(m.group(1)) ? COUNT.get(m.group(1)) : Integer.valueOf(m.group(1));
            q = cut(q, m);
        }
        boolean plain = java.util.Arrays.stream(POINTS.matcher(q).replaceAll(" ").split("[ ,.?!~]+")).filter(w -> !w.isEmpty()).allMatch(w -> PLAIN.matcher(w).matches());
        // "3장 이상인 사이즈가 있는"은 가장 적은 옵션이 아니라 가장 많은 옵션의 일이라 이 목록의 값으로는 고를 수 없다. 한 값에 조건을 둘 걸었어도 거르지 않는다
        boolean many = stock == What.LOWEST && l.stream().anyMatch(c -> c.what() == What.LOWEST && c.n() > 0 && (c.op().equals("이상") || c.op().equals("초과")));
        // 거른 뒤 셋인지 셋을 뽑은 뒤 거르는지, 사이즈의 판매인지 상품의 판매인지에 따라 답이 다르다
        boolean twoWays = first != null && !l.isEmpty() || stock == What.LOWEST && l.stream().anyMatch(c -> c.what() == What.SOLD);
        if (!plain || many || twoWays || stock == What.LOWEST && order == What.STOCK || l.stream().map(Condition::what).distinct().count() < l.size() || Integer.valueOf(0).equals(first)) return new Asked(List.of(), null, false, null, about);
        return new Asked(List.copyOf(l), order, few, first, false);
    }

    private static String cut(String q, Matcher m) { return q.substring(0, m.start()) + " " + q.substring(m.end()); }

    private static String each(Pattern p, String q, What what, List<Condition> out) {
        Matcher m = p.matcher(q);
        while (m.find()) {
            String op = java.util.stream.IntStream.rangeClosed(2, 5).mapToObj(m::group).filter(Objects::nonNull).findFirst().orElseThrow().replace(" ", "");
            out.add(new Condition(what, switch (op) { case "이하", "미만", "이상", "초과" -> op; case "넘", "많" -> "초과"; default -> "미만"; }, Long.parseLong(m.group(1).replace(",", ""))));
            q = cut(q, m);
            m = p.matcher(q);
        }
        return q;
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

    private static List<String> in(List<Seen> seen, String tool) { return MeetingConflicts.of(seen, tool).stream().flatMap(s -> s.rows().stream()).map(r -> r.get("styleNo")).filter(Objects::nonNull).map(Object::toString).toList(); }

    private static List<String> order(Seen s) { return s.rows().stream().filter(r -> r.get("styleNo") != null && MeetingConflicts.place(r) != null).sorted(Comparator.comparingLong(r -> Ko.num(MeetingConflicts.place(r)))).map(r -> r.get("styleNo").toString()).toList(); }

    /** 순위가 있는 상품 통계 하나. 기간이 다른 둘의 값을 한 줄에 섞지 않는다. 앞 목록이 있으면 그 상품이 모두 든 것이어야 한다 */
    private static Seen sales(List<Seen> seen, List<String> all) {
        return MeetingConflicts.of(seen, "product_stat").stream().filter(s -> { List<String> l = order(s); return !l.isEmpty() && (all == null || l.containsAll(all)); }).findFirst().orElse(null);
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
        // 같은 기간의 판매를 다른 차례나 다른 범위로 나중에 다시 읽었으면 판매 수량과 금액은 그 값이다. 순위는 그 순위를 세운 조회의 것만 쓴다
        if (now != null) MeetingConflicts.of(seen, "product_stat").stream().filter(s -> now.period() != null && now.period().equals(s.period()) && now.at() != null && s.at() != null && s.at().isAfter(now.at())).sorted(Comparator.comparing(Seen::at)).flatMap(s -> s.rows().stream())
                .filter(r -> r.get("styleNo") != null && r.get("soldQty") != null && sold.containsKey(r.get("styleNo").toString())).forEach(r -> sold.computeIfPresent(r.get("styleNo").toString(), (k, v) -> {
                    Map<String, Object> m = new LinkedHashMap<>(v);
                    m.put("soldQty", r.get("soldQty"));
                    if (r.get("salesAmt") != null) m.put("salesAmt", r.get("salesAmt"));
                    return m;
                }));
        // 앞 목록의 상품을 이번에 다 읽지 못했어도, 읽은 상품은 같은 기간이면 이번 값이다
        Map<String, Map<String, Object>> again = new LinkedHashMap<>();
        if (was != null) MeetingConflicts.of(seen, "product_stat").stream().filter(s -> s.period() != null && s.period().equals(was.path("from").asString("") + " ~ " + was.path("to").asString(""))).sorted(Comparator.comparing(Seen::at, Comparator.nullsFirst(Comparator.naturalOrder())))
                .flatMap(s -> s.rows().stream()).filter(r -> r.get("styleNo") != null && r.get("soldQty") != null).forEach(r -> again.put(r.get("styleNo").toString(), r));
        List<Line> l = new ArrayList<>();
        String readAt = null;
        for (String no : nos) {
            AiAnswer.Stock k = MeetingConflicts.stock(seen, no);
            if (k != null) readAt = k.readAt();
            Map<String, Object> r = sold.getOrDefault(no, Map.of());
            JsonNode w = was == null ? null : was.path("lines").valueStream().filter(x -> no.equals(x.path("styleNo").asString(""))).findFirst().orElse(null);
            String name = goods.apply(no).name() != null ? goods.apply(no).name() : r.get("name") != null ? r.get("name").toString() : w != null ? w.path("name").asString(null) : null;
            l.add(new Line(no, name, w != null ? number(w, "rank") : r.isEmpty() ? null : number(MeetingConflicts.place(r)), again.containsKey(no) ? number(again.get(no).get("soldQty")) : w != null ? number(w, "soldQty") : number(r.get("soldQty")), again.containsKey(no) && again.get(no).get("salesAmt") != null ? number(again.get(no).get("salesAmt")) : w != null ? number(w, "salesAmt") : number(r.get("salesAmt")),
                    k == null ? null : k.totalQty(), k == null || k.options().isEmpty() ? null : k.options().getFirst()));
        }
        String from = was != null ? was.path("from").asString(null) : now == null || now.period() == null ? null : now.period().split(" ~ ")[0], to = was != null ? was.path("to").asString(null) : now == null || now.period() == null ? null : now.period().split(" ~ ")[1];
        String rankBy = was != null ? was.path("rankBy").asString(null) : now == null ? null : now.rows().stream().anyMatch(r -> r.get("rank") != null) ? AiAnswer.BY_SALES : AiAnswer.BY_QTY;
        String category = was != null ? was.path("category").asString(null) : now == null ? null : MeetingConflicts.category(now);
        boolean stock = l.stream().anyMatch(x -> x.stockQty() != null);
        if (carried == null) {
            // 판매와 재고가 다 있을 때만 화면에 보인다. 하나뿐이면 도우미의 표와 같다. 다음 회차가 가리킬 수 있게 목록은 남긴다
            boolean both = stock && l.stream().filter(x -> x.stockQty() != null && x.soldQty() != null).count() >= 1;
            long unread = l.stream().filter(x -> x.stockQty() == null).count();
            return new Lineup(both ? "상품 " + l.size() + "개의 판매와 재고를 나란히 놓았습니다." + basis(from, to) + (unread == 0 ? "" : " " + unread + "개는 재고를 다 읽지 못해 비워 두었습니다.") : null, l, from, to, rankBy, readAt, category);
        }
        List<Line> kept = new ArrayList<>(l);
        Predicate<Line> unknown = x -> asked.conditions().stream().anyMatch(c -> value(x, c.what()) == null) || asked.order() != null && value(x, asked.order()) == null;
        long lost = l.stream().filter(unknown).count();
        kept.removeIf(unknown.or(x -> asked.conditions().stream().anyMatch(c -> !c.met(x))));
        if (asked.order() != null) kept.sort(asked.fewFirst() ? Comparator.comparing(x -> value(x, asked.order())) : Comparator.comparing((Line x) -> value(x, asked.order())).reversed());
        if (asked.first() != null && asked.first() < kept.size()) kept = new ArrayList<>(kept.subList(0, asked.first()));
        String text = "앞 회의에서 나온 상품 " + l.size() + "개", read = stock ? "의 지금 재고를 다시 읽었습니다." : "입니다. 지금 재고는 읽지 못했습니다.";    
        if (asked.unread()) text += read + " 물은 조건은 뜻을 확실히 읽지 못해 거르지 않고 모두 보입니다.";
        else if (!asked.any()) text += read + " 조건으로 좁히지는 않았습니다.";
        else if (lost == l.size()) text += "를 조건으로 좁히지 못했습니다. 조건에 쓸 값을 읽지 못했습니다.";
        else text += " 가운데 조건에 맞는 것은 " + (kept.isEmpty() ? "없습니다." : kept.size() + "개입니다.") + " 적용한 조건: " + asked.text() + "." + (lost == 0 ? "" : " 값을 읽지 못한 " + lost + "개는 넣지 않았습니다.");
        return new Lineup(text + (stock ? basis(from, to) : ""), List.copyOf(kept), from, to, rankBy, readAt, category);
    }

    private static String basis(String from, String to) { return from == null || to == null ? "" : " 판매는 " + from + " ~ " + to + ", 재고는 지금 주문할 수 있는 수입니다."; }

    private static Long number(Object v) { return v instanceof Number n ? (Long) n.longValue() : null; }

    private static Long number(JsonNode n, String key) { return n.path(key).isNumber() ? (Long) n.path(key).asLong() : null; }

    static final String PICKED = "Public demo assistant. Use only the supplied example data. Keep the documented JSON response schema and permitted tools. If evidence is missing, say it is unknown.";

    /** 총괄이 모을 때 읽는 줄. 상품명이 들어 있으므로 질문 자리가 아니라 자료 자리에만 넣는다 (표식 시험이 잡음). 보이지 않는 목록이면 null */
    static Map<String, Object> told(Lineup u) { return u == null || u.text() == null ? null : Map.of("text", u.text(), "lines", u.lines()); }

    static List<Map<String, Object>> rows(Lineup u) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (u == null || u.text() == null) return out;
        Map<String, Object> cnt = new LinkedHashMap<>();
        cnt.put("lineupCnt", u.lines().size());
        out.add(cnt);
        for (Line x : u.lines()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("styleNo", x.styleNo());
            if (x.name() != null) m.put("name", x.name());
            if (x.rank() != null) {
                m.put("rank", x.rank());
                if (u.rankBy() != null) m.put("rankBy", u.rankBy());
                if (u.category() != null) m.put("rankCategory", u.category());
                if (u.from() != null && u.to() != null) { m.put("from", u.from()); m.put("to", u.to()); }
            }
            if (x.soldQty() != null) m.put("soldQty", x.soldQty());
            if (x.salesAmt() != null) m.put("salesAmt", x.salesAmt());
            if (x.stockQty() != null) m.put("orderableQty", x.stockQty());
            if (x.low() != null) out.add(Map.of("styleNo", x.styleNo(), "color", x.low().color(), "size", x.low().size(), "orderableQty", x.low().qty()));
            out.add(m);
        }
        return out;
    }
}
