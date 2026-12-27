package com.shop.ai.run;

import java.time.LocalDate;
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
import com.shop.ai.answer.Periods;
import com.shop.ai.tool.AiToolGate.Outcome;







final class MeetingRanks {
    private MeetingRanks() {}

    /** @param text 남은 글. 없으면 빈 글 @param server 틀린 문장의 자리에 서버가 쓴 글. 틀린 것이 없으면 null */
    record Fixed(String text, String server) {}

    private record Entry(String styleNo, String name, long rank, Long qty, Long amt) {}

    private record Board(String basis, String category, LocalDate from, LocalDate to, List<Entry> entries) {
        boolean has(Set<String> nos, long a, long b) { return entries.stream().anyMatch(e -> nos.contains(e.styleNo()) && e.rank() >= a && e.rank() <= b); }

        Long rank(Set<String> nos) { return entries.stream().filter(e -> nos.contains(e.styleNo())).map(Entry::rank).findFirst().orElse(null); }
    }

    private record Mention(int start, int end, Set<String> nos) {}

    private static final char HOLE = '\u0001';
    private static final String AMOUNT = "판매 ?금액|판매액|매출액?", COUNT = "판매 ?수량|판매량", MOST = "(?:가장|제일) ?";
    private static final Pattern STYLE = Pattern.compile("MW[0-9]{2}[A-Z]{4}[0-9]{3}"), BASIS = Pattern.compile("(" + AMOUNT + "|금액)|(" + COUNT + "|수량|많이 ?(?:팔|판매))"), MONTH = Pattern.compile("(?<![0-9])(?:([0-9]{4})년 ?)?([0-9]{1,2})월(?! ?[0-9]+일)"),
            OTHER_TIME = Pattern.compile("올해|금년|작년|지난해|재작년|내년|분기|상반기|하반기|[0-9]{4}년(?! ?[0-9]+월)|[0-9]+월 ?[0-9]+일|연말|연초|주말|평일|요일|(?:봄|여름|가을|겨울)(?:에|철)|최근|요즘|지난 ?[0-9]");
    private static final Pattern RANGE = Pattern.compile("(?<![0-9])([0-9]{1,3})위? ?(?:~|∼|-|부터) ?([0-9]{1,3})위(?:까지)?"), MANY = Pattern.compile("(?<![0-9])([0-9]{1,3})위?(?:(?:, ?|·|와 ?|과 ?)[0-9]{1,3}위?)*(?:, ?|·|와 ?|과 ?)([0-9]{1,3})위"),
            WITHIN = Pattern.compile("(?<![0-9])([0-9]{1,3})위 ?(?:안|이내)|상위 ?([0-9]{1,3}) ?(?:개|위)|TOP ?([0-9]{1,3})"), PLACE = Pattern.compile("(?<![0-9])([0-9]{1,3})위(?!에서|안| ?안에| ?이내|까지|부터|권|원회|치)"),
            NTH = Pattern.compile("(첫째|첫 ?번째|둘째|두 ?번째|셋째|세 ?번째|넷째|네 ?번째|다섯째|다섯 ?번째)(?=로|는|가|은|인|으로| 상품)"),
            TOP = Pattern.compile("(" + MOST + "(?:많이|잘) ?(?:팔린|판매된)|(?:" + AMOUNT + "|" + COUNT + ")(?:이|은|도)? ?" + MOST + "(?:큰|많은|높은)|" + MOST + "(?:큰|많은|높은) ?(?:판매|매출))|(" + MOST + "(?:많이|잘) ?(?:팔렸|팔리|판매됐|판매되)|(?:" + AMOUNT + "|" + COUNT + ")(?:이|은|도)? ?" + MOST + "(?:컸|큽|크고|크며|많았|많습|많고|높았|높습|높고))"),
            NEXT = Pattern.compile("(?:그 ?)?다음(?:으로|은|이|에는)|뒤이어|에 ?이어서?|→"), LISTED = Pattern.compile("순(?:입니다|으로|이며|이고|서)"),
            NOT_PRODUCT = Pattern.compile("^ ?(?:날|달|요일|주|분류|브랜드|컬러|색|사이즈|옵션|채널|상위|[0-9]+ ?(?:개|가지)|상품들)"), OPTION = Pattern.compile("^[^가-힣.]{0,3}[A-Za-z][A-Za-z ]* / "),
            STOCK_TOP = Pattern.compile("재고(?:가|는|량이)? ?(?:가장|제일)|(?:가장|제일) ?재고"), BEST_DAY = Pattern.compile("(?:가장|제일) ?(높|많|큰|컸|낮|적)[^.]{0,8}?(?:날|일자)"), DATE = Pattern.compile("([0-9]{1,2})월 ?([0-9]{1,2})일");
    /** 확인한 말을 지우고도 남은 견주는 말. 상품이 있는 문장에 이것이 남으면 확인하지 못한 순위다 */
    private static final Pattern LEFT = Pattern.compile("(?:가장|제일)(?! ?(?:먼저|최근|급|시급|중요|우선|서둘))|최고|최다|최하|최저|최[대소](?! ?[0-9])|으뜸|선두|상위|하위|TOP|top|[0-9] ?등(?!급|록)|(?<![가-힣])[일이삼사오]위|번째|[0-9]위|" + HOLE + "[)가-힣 ]{0,3}보다|→|이어서?(?= )|베스트|이끌|견인|주도|잘 ?나[가갔]|효자|돋보|두드러|압도|독보|단연|순(?:입니다|으로|이며|이고|서)");
    private static final Map<Character, Integer> ORD = Map.of('첫', 1, '둘', 2, '두', 2, '셋', 3, '세', 3, '넷', 4, '네', 4, '다', 5);
    private static final Pattern MONTHLY = Pattern.compile("(?:두|세|네) ?달|매달|달마다|연속|내내"), PER_MONTH = Pattern.compile("(?<=[가-힣](?:고|며|만|데|나))[ ,]+(?=(?:[0-9]{4}년 ?)?[0-9]{1,2}월|지난 ?달|저번 ?달|이번 ?달|전달)"), THAN = Pattern.compile("(?:[0-9]{4}년 ?)?[0-9]{1,2}월(?:에|의|에는)?(?: ?(?:판매|매출|판매량))? ?(?:보다|에 ?비해|대비)");
    static final String UNKNOWN = "말하려던 순위는 조회한 자료로 확인하지 못했습니다.";

    /** 틀린 순위를 말한 첫 문장부터 뒤를 뺀 글. 뒤 문장은 앞 문장의 상품을 받아 말하기 쉬워 함께 뺀다 */
    static Fixed fix(String text, Collection<Outcome> evidence) { return fix(text, "", evidence); }

    /** @param question 물은 글. 문장이 기간을 말하지 않았으면 물은 기간의 표를 쓴다 */
    static Fixed fix(String text, String question, Collection<Outcome> evidence) {
        List<Board> all = null;
        List<String> out = new ArrayList<>();
        Set<String> last = null;
        String basis = null;
        List<Board> then = null;
        for (String t : text.split("(?<=[.!?]) +")) {
            if (all == null) all = boards(evidence);
            LocalDate today = evidence.stream().map(Outcome::asOf).filter(Objects::nonNull).map(java.time.LocalDateTime::toLocalDate).max(Comparator.naturalOrder()).orElse(null);
            List<Board> now = period(t, all, today), asked = now == null && then == null ? period(question, all, today) : null;
            List<Board> mine = category(t, now != null ? now : then != null ? then : asked != null && !asked.isEmpty() ? asked : all);
            List<Mention> said = mentions(t, all);
            // "10월에는 A가 1위였고 11월에는 B가 1위": 마디마다 그 달의 표로 본다
            String[] parts = PER_MONTH.split(t);
            if (parts.length > 1) {
                Fixed bad = java.util.Arrays.stream(parts).map(x -> fix(x, question, evidence)).filter(x -> x.server() != null).findFirst().orElse(null);
                if (bad != null) return new Fixed(String.join(" ", out), bad.server());
                if (now != null) then = now;
                if (!said.isEmpty()) last = said.getLast().nos();
                out.add(t);
                continue;
            }
            Matcher b = BASIS.matcher(t);
            String own = null;
            while (b.find()) own = b.group(1) != null ? AiAnswer.BY_SALES : AiAnswer.BY_QTY;
            String was = basis;
            if (own != null) basis = own;
            String day = bestDay(t, evidence);
            if (day != null && day.isEmpty()) { out.add(t); continue; }
            if (day != null) return new Fixed(String.join(" ", out), day);
            if (STOCK_TOP.matcher(t).find()) return new Fixed(String.join(" ", out), "");
            String[] at = {basis};
            // 달이 둘이면 달마다 맞아야 한다. 읽지 않은 달의 순위는 확인할 수 없다
            List<Board> them = mine;
            boolean each = now == null && MONTHLY.matcher(t).find();
            if (each) them = category(t, all);
            List<LocalDate> months = now == null && !each ? List.of() : them.stream().map(Board::from).distinct().toList();
            boolean many = months.size() > 1 || now != null && MONTH.matcher(THAN.matcher(t).replaceAll(" ")).results().map(x -> x.group(2)).distinct().count() > 1, bad = false;
            if (many && now != null && MONTH.matcher(THAN.matcher(t).replaceAll(" ")).results().map(x -> x.group(2)).distinct().count() > now.stream().map(Board::from).distinct().count()) bad = wrong(t, said, was, last, List.of(), at);
            if (many) for (LocalDate m : months) if (!bad) bad = wrong(t, said, was, last, them.stream().filter(x -> Objects.equals(m, x.from())).toList(), at);
            if (bad || !many && wrong(t, said, was, last, mine, at)) return new Fixed(String.join(" ", out), table(t, at[0], them));
            if (now != null) then = now;
            if (!said.isEmpty()) last = said.getLast().nos();
            out.add(t);
        }
        return new Fixed(String.join(" ", out), null);
    }

    static String kept(String text, Collection<Outcome> evidence) { return fix(text, evidence).text(); }

    /** 매출이 가장 높았던 날. 그 말이 없으면 null, 맞으면 빈 글, 틀리면 서버가 구한 날 */
    private static String bestDay(String t, Collection<Outcome> evidence) {
        Matcher m = BEST_DAY.matcher(t);
        if (!m.find()) return null;
        Matcher d = DATE.matcher(t);
        boolean any = false, high = !m.group(1).equals("낮") && !m.group(1).equals("적");
        while (d.find()) {
            any = true;
            String day = String.format("-%02d-%02d", Integer.parseInt(d.group(1)), Integer.parseInt(d.group(2)));
            if (high && evidence.stream().anyMatch(o -> o.tool().equals("sales_stat") && Objects.toString(o.summary().get("bestDate"), "").endsWith(day))) return "";
        }
        if (high && !any) return "";
        Outcome o = evidence.stream().filter(x -> x.tool().equals("sales_stat") && x.summary().get("bestDate") != null && x.summary().get("bestNetSales") instanceof Number).reduce((a, b) -> b).orElse(null);
        return o == null ? UNKNOWN : (o.conditions().get("from") == null ? "조회한 기간" : o.conditions().get("from") + " ~ " + o.conditions().get("to")) + "에 순매출이 가장 높았던 날은 " + o.summary().get("bestDate") + "이고 " + Ko.won(o.summary().get("bestNetSales")) + "입니다.";
    }

    /** @param at 틀린 자리의 기준을 적어 준다 */
    private static boolean wrong(String t, List<Mention> said, String carried, Set<String> before, List<Board> boards, String[] at) {
        StringBuilder masked = new StringBuilder(t);
        for (Mention m : said) for (int i = m.start(); i < m.end(); i++) masked.setCharAt(i, HOLE);
        String q = masked.toString();
        for (Pattern p : List.of(RANGE, MANY, WITHIN)) {
            Matcher m = p.matcher(q);
            while (m.find()) {
                at[0] = basis(q, m.start(), carried);
                boolean within = p == WITHIN;
                long a = within ? 1 : Long.parseLong(m.group(1)), b = Long.parseLong(!within ? m.group(2) : m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3));
                int end = m.end();
                List<Mention> after = said.stream().filter(x -> x.start() >= end).toList(), them = after.isEmpty() ? said : after;
                List<Board> mine = of(boards, basis(q, m.start(), carried));
                List<Long> each = p == MANY ? Pattern.compile("[0-9]+").matcher(m.group()).results().map(x -> Long.parseLong(x.group())).toList() : p == RANGE && b - a > 0 && b - a < 9 && q.matches(".*(?:각각|차례|순(?:입|으|이|서)).*") ? java.util.stream.LongStream.rangeClosed(a, b).boxed().toList() : List.of();
                // 순위와 상품의 수가 같으면 차례대로 하나씩이다: "1위와 2위는 각각 A와 B"
                if (each.size() == them.size() && mine.stream().noneMatch(k -> java.util.stream.IntStream.range(0, each.size()).allMatch(i -> k.has(them.get(i).nos(), each.get(i), each.get(i))))) return true;
                if (them.isEmpty() || p == MANY && them.size() < 2 || !them.stream().allMatch(x -> mine.stream().anyMatch(k -> k.has(x.nos(), Math.min(a, b), Math.max(a, b))))) return true;
                q = blank(q, m);
                m = p.matcher(q);
            }
        }
        Matcher m = PLACE.matcher(q);
        while (m.find()) {
            at[0] = basis(q, m.start(), carried);
            if (!holds(Long.parseLong(m.group(1)), m.start(), m.end(), q, said, before, of(boards, basis(q, m.start(), carried)))) return true;
            q = blank(q, m);
            m = PLACE.matcher(q);
        }
        m = NTH.matcher(q);
        boolean sale = BASIS.matcher(q).find() || q.contains("팔");
        while (m.find()) {
            if (!said.isEmpty() && sale && !holds(ORD.get(m.group(1).charAt(0)), m.start(), m.end(), q, said, before, of(boards, basis(q, m.start(), carried)))) return true;
            q = blank(q, m);
            m = NTH.matcher(q);
        }
        m = TOP.matcher(q);
        while (m.find()) {
            boolean adjective = m.group(1) != null, product = Pattern.compile("^ ?(?:상품|제품|것)(?:은|는) ").matcher(q.substring(m.end())).find();
            if (!NOT_PRODUCT.matcher(q.substring(m.end())).find() && !q.contains("옵션")) {
                Mention x = near(m.start(), m.end(), adjective, said);
                String by = m.group().contains("잘") ? null : BASIS.matcher(m.group()).find() ? basis(m.group(), m.group().length(), null) : null;
                at[0] = by != null ? by : at[0];
                if (x == null && product) return true;   // 조회한 상품이 아닌 이름
                boolean option = x != null && OPTION.matcher(t.substring(x.end())).find();
                if (x != null && !option && of(boards, by).stream().noneMatch(b -> b.has(x.nos(), 1, 1))) return true;
            }
            q = blank(q, m);
            m = TOP.matcher(q);
        }
        m = NEXT.matcher(q);
        while (m.find()) {
            int here = m.start(), end = m.end();
            Mention x = said.stream().filter(k -> k.start() >= end && k.start() <= end + 15).findFirst().orElse(null);
            Set<String> prev = said.stream().filter(k -> k.end() <= here).reduce((a, b) -> b).map(Mention::nos).orElse(before);
            if (x != null && prev != null && of(boards, basis(q, m.start(), carried)).stream().noneMatch(b -> b.rank(prev) != null && b.has(x.nos(), b.rank(prev) + 1, b.rank(prev) + 1))) return true;
            q = blank(q, m);
            m = NEXT.matcher(q);
        }
        m = LISTED.matcher(q);
        if (m.find()) {
            int here = m.start();
            List<Mention> l = said.stream().filter(k -> k.end() <= here).toList();
            if (l.size() > 1) {
                if (of(boards, basis(q, m.start(), carried)).stream().noneMatch(b -> {
                    long was = 0;
                    for (Mention x : l) {
                        Long n = b.rank(x.nos());
                        if (n == null || n <= was) return false;
                        was = n;
                    }
                    return true;
                })) return true;
                q = blank(q, m);
            }
        }
        return !said.isEmpty() && !q.contains("옵션") && LEFT.matcher(q).find();
    }

    private static String blank(String q, Matcher m) { return q.substring(0, m.start()) + " ".repeat(m.end() - m.start()) + q.substring(m.end()); }

    private static List<Board> of(List<Board> l, String basis) { return basis == null ? l : l.stream().filter(b -> b.basis().equals(basis)).toList(); }

    /** 그 자리에서 가장 가까운 앞의 기준. 없으면 문장의 첫 기준, 그것도 없으면 앞 문장의 기준 */
    private static String basis(String q, int at, String carried) {
        Matcher m = BASIS.matcher(q);
        String first = null, near = null;
        while (m.find()) {
            String b = m.group(1) != null ? AiAnswer.BY_SALES : AiAnswer.BY_QTY;
            if (first == null) first = b;
            if (m.start() < at) near = b;
        }
        return near != null ? near : first != null ? first : carried;
    }

    /** "2위는 A", "2위인 A", "2위 상품은 A"는 뒤의 상품, "A는 2위입니다", "A가 2위로"는 앞의 상품 */
    private static boolean holds(long n, int start, int end, String q, List<Mention> said, Set<String> before, List<Board> mine) {
        boolean after = Pattern.compile("^(?:는|은|가|인)? ?(?:상품|제품)?(?:은|는|인|\\()? ?" + HOLE + "|^(?:는|은|인|가) ").matcher(q.substring(end)).find();
        Mention x = near(start, end, after, said);
        Set<String> nos = x != null ? x.nos() : after ? null : before;
        return nos != null && mine.stream().anyMatch(b -> b.has(nos, n, n));
    }

    private static Mention near(int start, int end, boolean after, List<Mention> said) {
        Mention next = said.stream().filter(x -> x.start() >= end).findFirst().orElse(null), prev = said.stream().filter(x -> x.end() <= start).reduce((a, b) -> b).orElse(null);
        if (after) return next != null && (next.start() - end <= 12 || prev == null) ? next : prev;
        return prev != null ? prev : next;
    }

    /** 문장이 말한 기간의 순위표. 기간을 말하지 않았으면 null, 그 기간을 조회하지 않았거나 읽을 수 없으면 빈 목록 */
    private static List<Board> period(String t, List<Board> all, LocalDate today) {
        Set<Board> l = new java.util.LinkedHashSet<>();
        boolean said = false;
        t = THAN.matcher(t).replaceAll(" ");   // "10월보다 11월에"의 순위는 11월의 것이다
        String rest = t;
        Periods.Asked a = today == null ? null : Periods.asked(t, today);
        if (a != null) {
            said = true;
            all.stream().filter(b -> b.from() != null && a.same(b.from(), b.to(), today)).forEach(l::add);
            rest = rest.replaceFirst("[0-9]{1,2}월 ?[0-9]{1,2}일? ?(?:부터|에서|~|-) ?(?:[0-9]{1,2}월 ?)?[0-9]{1,2}일", " ").replaceFirst("(?:최근|지난) ?[0-9]+ ?(?:일|주)", " ");
        }
        Matcher m = MONTH.matcher(rest);
        while (m.find()) {
            said = true;
            int month = Integer.parseInt(m.group(2));
            String year = m.group(1);
            all.stream().filter(b -> b.from() != null && b.from().getDayOfMonth() == 1 && b.from().getMonthValue() == month && b.to().getMonthValue() == month && b.to().getYear() == b.from().getYear() && (year == null || b.from().getYear() == Integer.parseInt(year))).forEach(l::add);
        }
        if (a == null && OTHER_TIME.matcher(rest).find()) return List.of();
        return said ? List.copyOf(l) : null;
    }

    /** 분류를 좁혀 읽은 순위는 그 분류를 말한 문장에만 쓴다. 전체의 순위는 다른 분류를 말한 문장에 쓰지 않는다 */
    private static List<Board> category(String t, List<Board> l) {
        List<Board> named = l.stream().filter(b -> b.category() != null && t.contains(b.category())).toList();
        if (!named.isEmpty()) return named;
        Matcher m = Pattern.compile("([가-힣]+) ?(?:분류|부문|카테고리|중(?:에서|에)?|가운데(?:서)?)(?= |$)").matcher(t);
        while (m.find()) if (!m.group(1).matches("상품|제품|그|이|팔린|전체|것|판매|진행|운영|.*(?:월|주|달|기간)")) return List.of();
        return l.stream().filter(b -> b.category() == null).toList();
    }

    /** 틀린 문장의 자리에 넣을 서버의 순위. 문장이 말한 순위까지, 적어도 셋 */
    private static String table(String t, String basis, List<Board> mine) {
        Board b = of(mine, basis).stream().max(Comparator.comparing(Board::to, Comparator.nullsFirst(Comparator.naturalOrder())).thenComparingInt(x -> x.entries().size())).orElse(null);
        if (b == null) return UNKNOWN;
        Matcher m = PLACE.matcher(t);
        long most = 3;
        while (m.find()) most = Math.max(most, Math.min(5, Long.parseLong(m.group(1))));
        long to = most;
        boolean qty = b.basis().equals(AiAnswer.BY_QTY);
        List<String> rows = new ArrayList<>();
        for (Entry e : b.entries().stream().sorted(Comparator.comparingLong(Entry::rank)).toList()) if (e.rank() <= to) {
            Long v = qty ? e.qty() : e.amt();
            rows.add(e.rank() + "위 " + (e.name() == null ? e.styleNo() : e.name() + "(" + e.styleNo() + ")") + (v == null ? "" : " " + (qty ? Ko.n(v) + "개" : Ko.won(v))));
        }
        return rows.isEmpty() ? UNKNOWN : (b.category() == null ? "" : b.category() + " ") + (qty ? "판매 수량" : "판매 금액") + " 순위" + (b.from() == null ? "" : "(" + b.from() + " ~ " + b.to() + ")") + ": " + String.join(", ", rows) + ".";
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
                Mention no = l.stream().filter(x -> x.start() > end && x.start() <= end + 2 && t.substring(end, x.start()).strip().equals("(") && STYLE.matcher(t).region(x.start(), x.end()).matches()).findFirst().orElse(null);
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

    /** 같은 기준과 기간과 분류는 한 표로 모은다. 나중에 읽은 줄이 이긴다: 다시 읽어 바뀐 1위의 옛 값으로 맞다고 하지 않는다 */
    private static List<Board> boards(Collection<Outcome> evidence) {
        Map<List<Object>, Board> l = new java.util.LinkedHashMap<>();
        List<Outcome> read = evidence.stream().filter(o -> o.tool().equals("product_stat") && o.conditions().get("styleNo") == null).sorted(Comparator.comparing(Outcome::asOf, Comparator.nullsFirst(Comparator.naturalOrder()))).toList();
        for (Outcome o : read) {
            MeetingConflicts.Seen s = MeetingConflicts.seen("", o);
            List<Entry> e = s.rows().stream().filter(r -> r.get("styleNo") != null && MeetingConflicts.place(r) != null).map(r -> entry(r, Ko.num(MeetingConflicts.place(r)))).toList();
            String category = o.conditions().get("category") == null ? null : o.conditions().get("category").toString();
            LocalDate[] p = s.period() == null ? new LocalDate[2] : new LocalDate[]{date(s.period().split(" ~ ")[0]), date(s.period().split(" ~ ")[1])};
            if (!e.isEmpty()) put(l, new Board(s.rows().stream().anyMatch(r -> r.get("rank") != null) ? AiAnswer.BY_SALES : AiAnswer.BY_QTY, category, p[0], p[1], e));
            for (Map.Entry<String, String> k : Map.of("topBySales", AiAnswer.BY_SALES, "topByQty", AiAnswer.BY_QTY).entrySet())
                if (o.summary().get(k.getKey()) instanceof Map<?, ?> x && x.get("styleNo") != null) {
                    Map<String, Object> r = new java.util.HashMap<>();
                    x.forEach((a, b) -> r.put(a.toString(), b));
                    put(l, new Board(k.getValue(), category, p[0], p[1], List.of(entry(r, 1))));
                }
        }
        Set<List<Object>> own = Set.copyOf(l.keySet().stream().map(k -> java.util.Arrays.<Object>asList(k.get(0), k.get(2), k.get(3)).stream().map(Objects::toString).map(x -> (Object) x).toList()).toList());
        for (Outcome o : evidence) if (o.tool().equals("meeting_facts") || o.tool().equals("previous_meeting")) for (Map<String, Object> r : o.rows()) {
            if (r.get("styleNo") == null || !(r.get("rank") instanceof Number)) continue;
            Board b = new Board(AiAnswer.BY_QTY.equals(r.get("rankBy")) ? AiAnswer.BY_QTY : AiAnswer.BY_SALES, Objects.toString(r.get("rankCategory"), null), date(r.get("from")), date(r.get("to")), List.of(entry(r, Ko.num(r.get("rank")))));
            // 이번에 읽은 같은 기간의 순위가 있으면 그것만 쓴다. 다시 적은 줄은 어느 분류의 순위인지 잃었을 수 있다
            if (!own.contains(List.<Object>of(b.basis(), Objects.toString(b.from()), Objects.toString(b.to())))) put(l, b);
        }
        return List.copyOf(l.values());
    }

    private static void put(Map<List<Object>, Board> l, Board b) {
        l.merge(java.util.Arrays.asList(b.basis(), b.category(), b.from(), b.to()), b, (was, now) -> {
            List<Entry> e = new ArrayList<>(now.entries());
            was.entries().stream().filter(x -> now.entries().stream().noneMatch(y -> y.rank() == x.rank() || y.styleNo().equals(x.styleNo()))).forEach(e::add);
            return new Board(b.basis(), b.category(), b.from(), b.to(), List.copyOf(e));
        });
    }

    private static Entry entry(Map<String, Object> r, long rank) {
        return new Entry(r.get("styleNo").toString(), Objects.toString(r.get("name"), null), rank, r.get("soldQty") instanceof Number ? (Long) Ko.num(r.get("soldQty")) : null, r.get("salesAmt") instanceof Number ? (Long) Ko.num(r.get("salesAmt")) : null);
    }

    private static LocalDate date(Object v) { return v != null && v.toString().matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") ? LocalDate.parse(v.toString()) : null; }
}
