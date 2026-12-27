package com.shop.ai.run;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.shop.ai.answer.AiAnswer;
import com.shop.ai.answer.Ko;
import com.shop.ai.tool.AiToolGate.Outcome;






final class MeetingRanks {
    private MeetingRanks() {}

    private record Entry(String styleNo, String name, long rank) {}

    /** @param month 한 달을 통째로 조회했으면 그 달, 아니면 0 */
    private record Board(String basis, int month, List<Entry> entries) {
        boolean has(Set<String> nos, long from, long to) { return entries.stream().anyMatch(e -> nos.contains(e.styleNo()) && e.rank() >= from && e.rank() <= to); }

        Long rank(Set<String> nos) { return entries.stream().filter(e -> nos.contains(e.styleNo())).map(Entry::rank).findFirst().orElse(null); }
    }

    private record Mention(int start, int end, Set<String> nos) {}

    private static final char HOLE = '\u0001';
    private static final Pattern STYLE = Pattern.compile("MW[0-9]{2}[A-Z]{4}[0-9]{3}"), BY_SALES = Pattern.compile("판매 ?금액|판매액|매출|금액"), BY_QTY = Pattern.compile("판매 ?수량|수량|많이 ?팔"), MONTH = Pattern.compile("(?<![0-9])([0-9]{1,2})월(?! ?[0-9]+일)");
    private static final Pattern RANGE = Pattern.compile("(?<![0-9])([0-9]{1,3})위? ?(?:~|∼|-|부터|에서) ?([0-9]{1,3})위(?:까지)?(?! ?(?:로|으로) ?(?:오|올|내|바))"), MANY = Pattern.compile("(?<![0-9])([0-9]{1,3})위?(?:(?:, ?|·|와 ?|과 ?)[0-9]{1,3}위?)*(?:, ?|·|와 ?|과 ?)([0-9]{1,3})위"),
            PLACE = Pattern.compile("(?<![0-9])([0-9]{1,3})위(?!에서|안|권| ?이내|원회|치)"), NTH = Pattern.compile("(첫째|첫 ?번째|둘째|두 ?번째|셋째|세 ?번째|넷째|네 ?번째|다섯째|다섯 ?번째)(?=로|는|가|은|인|으로| 상품)"),
            TOP = Pattern.compile("(?:가장|제일) ?(?:많이|잘) ?팔(?:린|렸)|판매 ?(?:금액|수량|액)(?:이|은|도)? ?(?:가장|제일) ?(?:큰|많은|높은|컸|많았|높았|큽|많습|높습)|(?:가장|제일) ?(?:큰|많은|높은) ?판매"), NEXT = Pattern.compile("(?:그 ?)?다음(?:으로|은|이|에는)|뒤이어"), LISTED = Pattern.compile("순(?:입니다|으로|이며|이고|서)"),
            NOT_PRODUCT = Pattern.compile("^[^가-힣]{0,2}(?:것|상품)?(?:은|이|의)? ?(?:날|달|요일|주|분류|브랜드|컬러|색|사이즈|옵션|채널|상위|[0-9]+ ?(?:개|가지)|상품들)"), OPTION = Pattern.compile("^[^가-힣.]{0,3}[A-Za-z][A-Za-z ]* / "),
            STOCK_TOP = Pattern.compile("재고(?:가|는|량이)? ?(?:가장|제일) ?(?:적|많|부족|넉넉)|(?:가장|제일) ?재고(?:가|는)? ?(?:적|많|부족)"), BEST_DAY = Pattern.compile("(?:가장|제일) ?(높|많|큰|컸|낮|적)[^.]{0,8}?(?:날|일자)"), DATE = Pattern.compile("([0-9]{1,2})월 ?([0-9]{1,2})일");
    private static final Map<Character, Integer> ORD = Map.of('첫', 1, '둘', 2, '두', 2, '셋', 3, '세', 3, '넷', 4, '네', 4, '다', 5);

    /** 틀린 순위를 말한 첫 문장부터 뒤를 뺀 글. 뒤 문장은 앞 문장의 상품을 받아 말하기 쉬워 함께 뺀다. 남는 것이 없으면 빈 글 */
    static String kept(String text, Collection<Outcome> evidence) {
        List<Board> boards = null;
        List<String> out = new ArrayList<>();
        Set<String> last = null;
        String basis = null;
        for (String t : text.split("(?<=[.!?]) +")) {
            boolean money = BY_SALES.matcher(t).find(), qty = BY_QTY.matcher(t).find();
            if (money != qty) basis = money ? AiAnswer.BY_SALES : AiAnswer.BY_QTY;
            else if (money) basis = null;
            if (boards == null) boards = boards(evidence);
            List<Mention> said = mentions(t, boards);
            if (wrong(t, said, basis, last, boards, evidence)) break;
            if (!said.isEmpty()) last = said.getLast().nos();
            out.add(t);
        }
        return String.join(" ", out);
    }

    private static boolean wrong(String t, List<Mention> said, String basis, Set<String> before, List<Board> all, Collection<Outcome> evidence) {
        if (STOCK_TOP.matcher(t).find()) return true;   // 총괄은 재고의 앞 몇 줄만 읽어 가장 적은 것을 알 수 없다. 서버의 목록이 따로 보인다
        StringBuilder masked = new StringBuilder(t);
        for (Mention m : said) for (int i = m.start(); i < m.end(); i++) masked.setCharAt(i, HOLE);
        String q = masked.toString();
        Matcher m = MONTH.matcher(q);
        List<Board> boards = all;
        if (m.find()) {
            int month = Integer.parseInt(m.group(1));
            List<Board> those = all.stream().filter(b -> b.month() == month).toList();
            if (!those.isEmpty()) boards = those;
        }
        List<Board> mine = basis == null ? boards : boards.stream().filter(b -> b.basis().equals(basis)).toList();

        m = BEST_DAY.matcher(q);
        if (m.find()) {
            if (m.group(1).equals("낮") || m.group(1).equals("적")) return true;
            Matcher d = DATE.matcher(q);
            boolean right = false, any = false;
            while (d.find()) {
                any = true;
                String day = String.format("-%02d-%02d", Integer.parseInt(d.group(1)), Integer.parseInt(d.group(2)));
                right |= evidence.stream().anyMatch(o -> o.tool().equals("sales_stat") && Objects.toString(o.summary().get("bestDate"), "").endsWith(day));
            }
            return any && !right;
        }
        for (Pattern p : List.of(RANGE, MANY)) {
            m = p.matcher(q);
            while (m.find()) {
                long from = Long.parseLong(m.group(1)), to = Long.parseLong(m.group(2));
                int end = m.end();
                List<Mention> after = said.stream().filter(x -> x.start() >= end).toList(), them = after.isEmpty() ? said : after;
                if (them.isEmpty() || !them.stream().allMatch(x -> mine.stream().anyMatch(b -> b.has(x.nos(), Math.min(from, to), Math.max(from, to))))) return true;
                q = q.substring(0, m.start()) + " ".repeat(m.end() - m.start()) + q.substring(m.end());
                m = p.matcher(q);
            }
        }
        m = PLACE.matcher(q);
        while (m.find()) if (!holds(Long.parseLong(m.group(1)), m.start(), m.end(), q, said, before, mine)) return true;
        m = NTH.matcher(q);
        while (m.find()) if (!said.isEmpty() && (BY_SALES.matcher(q).find() || BY_QTY.matcher(q).find() || q.contains("팔")) && !holds(ORD.get(m.group(1).charAt(0)), m.start(), m.end(), q, said, before, mine)) return true;
        m = TOP.matcher(q);
        while (m.find()) {
            Mention x = near(m.start(), m.end(), true, said);
            if (x == null || NOT_PRODUCT.matcher(q.substring(m.end())).find() || q.contains("옵션") || OPTION.matcher(t.substring(x.end())).find()) continue;
            if (mine.stream().noneMatch(b -> b.has(x.nos(), 1, 1))) return true;
        }
        m = NEXT.matcher(q);
        while (m.find()) {
            int at = m.start(), end = m.end();
            Mention x = said.stream().filter(k -> k.start() >= end && k.start() <= end + 15).findFirst().orElse(null);
            Set<String> prev = said.stream().filter(k -> k.end() <= at).reduce((a, b) -> b).map(Mention::nos).orElse(before);
            if (x == null || prev == null) continue;
            if (mine.stream().noneMatch(b -> b.rank(prev) != null && b.has(x.nos(), b.rank(prev) + 1, b.rank(prev) + 1))) return true;
        }
        m = LISTED.matcher(q);
        if (m.find()) {
            int at = m.start();
            List<Mention> l = said.stream().filter(k -> k.end() <= at).toList();
            if (l.size() > 1 && mine.stream().noneMatch(b -> {
                long was = 0;
                for (Mention x : l) {
                    Long n = b.rank(x.nos());
                    if (n == null || n <= was) return false;
                    was = n;
                }
                return true;
            })) return true;
        }
        return false;
    }

    /** "2위는 A", "2위인 A", "2위 상품은 A"는 뒤의 상품, "A는 2위입니다", "A가 2위로"는 앞의 상품 */
    private static boolean holds(long n, int start, int end, String q, List<Mention> said, Set<String> before, List<Board> mine) {
        boolean after = Pattern.compile("^(?:는|은|가|인|이 |의)? ?(?:상품|제품)?(?:은|는|인)? ?[" + HOLE + "]|^(?:는|은|인|가) ").matcher(q.substring(end)).find();
        Mention x = near(start, end, after, said);
        Set<String> nos = x != null ? x.nos() : after ? null : before;
        return nos != null && mine.stream().anyMatch(b -> b.has(nos, n, n));
    }

    private static Mention near(int start, int end, boolean after, List<Mention> said) {
        Mention next = said.stream().filter(x -> x.start() >= end).findFirst().orElse(null), prev = said.stream().filter(x -> x.end() <= start).reduce((a, b) -> b).orElse(null);
        return after ? next != null ? next : prev : prev != null ? prev : next;
    }

    /** 글에 나온 상품. 품번이 있으면 품번으로, 이름뿐이면 그 이름의 상품 모두로 본다: 이름이 같은 상품이 여럿이다 */
    private static List<Mention> mentions(String t, List<Board> boards) {
        List<Mention> l = new ArrayList<>();
        StringBuilder rest = new StringBuilder(t);
        Matcher m = STYLE.matcher(t);
        while (m.find()) add(l, rest, m.start(), m.end(), Set.of(m.group()));
        List<Entry> named = boards.stream().flatMap(b -> b.entries().stream()).filter(e -> e.name() != null && e.name().length() > 2).toList();
        for (String name : named.stream().map(Entry::name).distinct().sorted(Comparator.comparingInt(String::length).reversed()).toList())
            for (int i = rest.indexOf(name); i >= 0; i = rest.indexOf(name, i + 1)) {
                int from = i, end = i + name.length();
                Mention no = l.stream().filter(x -> x.start() >= end && x.start() <= end + 2 && x.nos().size() == 1).findFirst().orElse(null);
                Set<String> nos = new HashSet<>();
                if (no != null) nos.addAll(no.nos());
                else named.stream().filter(e -> e.name().equals(name)).forEach(e -> nos.add(e.styleNo()));
                if (no != null) l.remove(no);
                add(l, rest, from, no != null ? no.end() : end, nos);
            }
        l.sort(Comparator.comparingInt(Mention::start));
        return l;
    }

    private static void add(List<Mention> l, StringBuilder rest, int start, int end, Set<String> nos) {
        l.add(new Mention(start, end, nos));
        for (int i = start; i < end; i++) rest.setCharAt(i, HOLE);
    }

    private static List<Board> boards(Collection<Outcome> evidence) {
        List<Board> l = new ArrayList<>();
        for (Outcome o : evidence) {
            if (o.tool().equals("product_stat")) {
                MeetingConflicts.Seen s = MeetingConflicts.seen("", o);
                List<Entry> e = s.rows().stream().filter(r -> r.get("styleNo") != null && MeetingConflicts.place(r) != null).map(r -> new Entry(r.get("styleNo").toString(), Objects.toString(r.get("name"), null), Ko.num(MeetingConflicts.place(r)))).toList();
                int month = month(s.period());
                if (!e.isEmpty()) l.add(new Board(s.rows().stream().anyMatch(r -> r.get("rank") != null) ? AiAnswer.BY_SALES : AiAnswer.BY_QTY, month, e));
                for (Map.Entry<String, String> k : Map.of("topBySales", AiAnswer.BY_SALES, "topByQty", AiAnswer.BY_QTY).entrySet())
                    if (o.summary().get(k.getKey()) instanceof Map<?, ?> x && x.get("styleNo") != null) l.add(new Board(k.getValue(), month, List.of(new Entry(x.get("styleNo").toString(), Objects.toString(x.get("name"), null), 1))));
            } else if (o.tool().equals("meeting_facts")) for (Map<String, Object> r : o.rows()) if (r.get("styleNo") != null && r.get("rank") instanceof Number n)
                l.add(new Board(AiAnswer.BY_QTY.equals(r.get("rankBy")) ? AiAnswer.BY_QTY : AiAnswer.BY_SALES, 0, List.of(new Entry(r.get("styleNo").toString(), Objects.toString(r.get("styleNm"), null), n.longValue()))));
        }
        return l;
    }

    private static int month(String period) {
        if (period == null) return 0;
        String[] p = period.split(" ~ ");
        return p.length == 2 && p[0].length() >= 7 && p[1].length() >= 7 && p[0].substring(0, 7).equals(p[1].substring(0, 7)) ? Integer.parseInt(p[0].substring(5, 7)) : 0;
    }
}
