package com.shop.ai.agent;

import com.shop.ai.agent.ToolKit.BadArgument;
import com.shop.ai.agent.ToolKit.Found;
import com.shop.ai.agent.ToolKit.Period;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Param;
import com.shop.ai.tool.AiTool.Scope;
import com.shop.common.code.CodeCache;
import com.shop.common.web.BusinessException;
import com.shop.stat.StatProperties;
import com.shop.stat.service.SalesCompare;
import com.shop.stat.service.StatService;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static com.shop.ai.agent.ToolKit.num;
import static com.shop.ai.agent.ToolKit.rate;
import static com.shop.ai.tool.AiTool.row;

/**
 * 매출·상품 분석(#10)과 운영 도우미(#4)의 통계 도구 (구현 명세 3-1). 통계 화면과 같은 서비스를 읽는다.
 * 오늘 숫자를 계산하는 프로시저가 임시 테이블을 만들어 유입 경로 말고는 읽기 전용이 아니다.
 */
public class StatTools {

    static final int MAX_DAYS = 92;
    /** 주, 달, 채널처럼 묶어서 물으면 줄이 적어 1년까지 */
    static final int MAX_GROUPED_DAYS = 366;
    private static final Map<String, String> SPLITS = Map.of("WEEK", "주", "MONTH", "달", "WEEKDAY", "요일", "CHANNEL", "판매 채널", "DISCOUNT", "할인 종류", "CUSTOMER", "회원과 비회원", "PAYMENT_METHOD", "결제 수단", "HOUR", "결제한 시각", "GRADE", "회원 등급", "REFUND_REASON", "환불 사유");
    /** 통계에 없어 주문과 환불에서 바로 읽는 것 */
    private static final Set<String> FROM_ORDERS = Set.of("PAYMENT_METHOD", "HOUR", "GRADE", "REFUND_REASON");
    private static final Map<String, String> SORTS = Map.of("QTY", "판매 수량", "NET_QTY", "취소와 반품을 뺀 수량", "RETURN", "반품 수량", "CANCEL", "취소 수량", "UP", "앞 기간보다 판매 금액이 늘어난", "DOWN", "앞 기간보다 판매 금액이 줄어든");
    private static final Set<String> NAMED = Set.of("LAST_7_DAYS", "LAST_WEEK", "THIS_WEEK", "LAST_MONTH", "THIS_MONTH");
    private static final Set<String> CHANNEL = Set.of("PC", "MOBILE_WEB", "APP");
    private static final List<String> DISCOUNTS = List.of("gradeDiscountAmt", "couponDiscountAmt", "promotionDiscountAmt", "employeeDiscountAmt", "paymentMethodDiscountAmt");

    private final StatService stats;
    private final StatProperties props;
    private final CodeCache codes;
    private final Clock clock;

    public StatTools(StatService stats, StatProperties props, CodeCache codes, Clock clock) {
        this.stats = stats;
        this.props = props;
        this.codes = codes;
        this.clock = clock;
    }

    public List<AiTool> all() { return List.of(sales(), products(), members(), attribution(), assumedProfit()); }

    /** 무엇과 비교할지 사용자가 정한 기간. 말하지 않으면 서버가 정한다 */
    private static List<Param> against() {
        return List.of(ToolKit.yes("compare", "앞 기간과 비교하려면 Y"), Param.date("compareFrom", "비교할 기간의 시작일. 무엇과 비교할지 사용자가 말했을 때만. compareTo와 함께 쓴다", false), Param.date("compareTo", "비교할 기간의 끝나는 날", false));
    }

    private static boolean compared(AiTool.Call c) { return "Y".equals(c.code("compare")) || c.date("compareFrom") != null || c.date("compareTo") != null; }

    /** 기간의 뜻은 sales_stat에만 적는다. 도구마다 되풀이하면 질문마다 보내는 글이 그만큼 늘고, 회의실에서는 네 도우미가 입력 몫을 나눠 쓴다 */
    private static List<Param> samePeriod(Param... more) {
        List<Param> l = new ArrayList<>(List.of(Param.code("period", "sales_stat과 같음", false, NAMED), Param.date("from", "시작일", false), Param.date("to", "끝나는 날", false)));
        l.addAll(List.of(more));
        return l;
    }

    private static List<Param> sameAgainst() { return List.of(ToolKit.yes("compare", "비교하려면 Y"), Param.date("compareFrom", "비교할 시작일", false), Param.date("compareTo", "비교할 끝나는 날", false)); }

    static List<Param> period(Param... more) {
        List<Param> l = new ArrayList<>(List.of(Param.code("period", "말로 부르는 기간. 지난주 LAST_WEEK(월~일), 이번 주 THIS_WEEK, 지난달 LAST_MONTH, 이번 달 THIS_MONTH, 최근 7일 LAST_7_DAYS. from, to와 함께 쓰지 않는다", false, NAMED),
                Param.date("from", "시작일. 없으면 끝나는 날까지 7일", false), Param.date("to", "끝나는 날. 오늘까지. 없으면 어제", false)));
        l.addAll(List.of(more));
        return l;
    }

    /** 조회한 기간과 견준 기간 사이에 자료의 경계가 있으면 알린다 */
    private Map<String, Object> marked(Map<String, Object> cond) {
        List<LocalDate> d = java.util.stream.Stream.of("from", "to", "previousFrom", "previousTo").map(cond::get).filter(Objects::nonNull).map(x -> LocalDate.parse(x.toString())).sorted().toList();
        String note = stats.dataNote(d.getFirst(), d.getLast());
        if (note != null) cond.put(com.shop.stat.DataBreaks.CONDITION, note);
        return cond;
    }

    private Map<String, Object> conditions(Period p, Object... more) {
        Map<String, Object> m = row("from", p.from(), "to", p.to());
        m.putAll(row(more));
        return m;
    }

    /** 조회할 기간. 끝나는 날을 말하지 않으면 어제까지다: 끝나지 않은 오늘이 저절로 끼지 않게. 시작일이 오늘이면 오늘 하루 */
    private Period asked(AiTool.Call c, int maxDays) { return asked(c, LocalDate.now(clock), maxDays); }

    static Period asked(AiTool.Call c, LocalDate today, int maxDays) {
        if (c.code("period") != null) {
            if (c.date("from") != null || c.date("to") != null) throw new BadArgument("기간");
            return named(c.code("period"), today);
        }
        boolean open = c.date("to") == null && c.date("from") != null && c.date("from").isBefore(today);
        Period p = ToolKit.period(c, today, open ? maxDays + 1 : maxDays);
        return open ? new Period(p.from(), today.minusDays(1)) : p;
    }

    /** 날짜를 모델이 세지 않게 서버가 정한다. 이번 주와 이번 달은 어제까지이고, 첫날이면 끝난 날이 없어 오늘 하루다 */
    static Period named(String name, LocalDate today) {
        LocalDate yesterday = today.minusDays(1), monday = today.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY)), first = today.withDayOfMonth(1);
        return switch (name) {
            case "LAST_WEEK" -> new Period(monday.minusDays(7), monday.minusDays(1));
            case "THIS_WEEK" -> new Period(monday, monday.equals(today) ? today : yesterday);
            case "LAST_MONTH" -> new Period(first.minusMonths(1), first.minusDays(1));
            case "THIS_MONTH" -> new Period(first, first.equals(today) ? today : yesterday);
            default -> new Period(today.minusDays(7), yesterday);
        };
    }

    private static boolean month(AiTool.Call c) { return c.code("period") != null && c.code("period").endsWith("MONTH"); }

    /** 앞 기간과의 비교 (켜기-매출 A). 비교할 기간은 {@link SalesCompare}가 정한다. 끝난 날끼리, 두 기간의 집계가 모두 확인됐을 때만 한다. ok가 아니면 까닭을 previousNote에 적었다 */
    private record Compare(Period now, Period before, boolean ok) {}

    /** @param missing 그 기간에서 집계가 없거나 확인하지 못한 날 수 */
    private Compare compare(AiTool.Call c, Period p, int maxDays, Map<String, Object> cond, String what, java.util.function.ToLongFunction<Period> missing) {
        LocalDate today = LocalDate.now(clock);
        boolean cut = p.to().equals(today);
        if (cut && p.from().equals(today)) {
            cond.put("previousNote", "오늘은 아직 끝나지 않은 하루라 앞 기간과 비교하지 않는다.");
            return new Compare(p, null, false);
        }
        Period now = cut ? new Period(p.from(), today.minusDays(1)) : p;
        Period before = chosen(c, maxDays, today);
        boolean own = before != null;
        if (!own) {
            SalesCompare.Range r = SalesCompare.before(new SalesCompare.Range(now.from(), now.to()), month(c));
            before = new Period(r.from(), r.to());
        }
        cond.put("previousFrom", before.from().toString());
        cond.put("previousTo", before.to().toString());
        long a = missing.applyAsLong(now), b = missing.applyAsLong(before);
        if (a + b > 0) {
            cond.put("previousNote", what + " 집계가 없거나 하루 매출의 합과 맞지 않는 날이 있어 비교할 수 없다. 팔린 것이 없다는 뜻이 아니다. 이번 기간은 " + now.days() + "일 가운데 " + (now.days() - a) + "일, 앞 기간은 " + before.days() + "일 가운데 " + (before.days() - b) + "일만 확인됐다.");
            return new Compare(now, before, false);
        }
        List<String> notes = new ArrayList<>();
        if (cut) notes.add("차이와 비율은 오늘을 뺀 " + now.from() + "~" + now.to() + "의 값으로 구했다. 합계에는 오늘이 들어 있다.");
        if (own && !before.from().isAfter(now.to()) && !before.to().isBefore(now.from())) notes.add("두 기간에 겹치는 날이 있다.");
        if (now.days() != before.days()) notes.add("두 기간의 날 수가 다르다. 이번은 " + now.days() + "일, 앞은 " + before.days() + "일이다.");
        if (!notes.isEmpty()) cond.put("compareNote", String.join(" ", notes));
        return new Compare(now, before, true);
    }

    /** 사용자가 고른 비교 기간. 없으면 null. 끝나지 않은 오늘과는 비교하지 않는다 */
    private static Period chosen(AiTool.Call c, int maxDays, LocalDate today) {
        LocalDate from = c.date("compareFrom"), to = c.date("compareTo");
        if (from == null && to == null) return null;
        if (from == null || to == null || from.isAfter(to) || !to.isBefore(today) || new Period(from, to).days() > maxDays) throw new BadArgument("비교할 기간");
        return new Period(from, to);
    }

    private static void note(Map<String, Object> cond, String more) { cond.merge("compareNote", more, (x, y) -> x + " " + y); }

    private static void coverage(Map<String, Object> cond, StatService.Coverage coverage) {
        cond.put("missingDates", coverage.missingDates().stream().map(LocalDate::toString).toList());
        cond.put("liveDate", coverage.liveDate() == null ? null : coverage.liveDate().toString());
        if (!coverage.missingDates().isEmpty()) cond.put("coverageNote", coverage.note());
    }

    private String today(Period p, String note) { return p.to().equals(LocalDate.now(clock)) ? note + " 마지막 날은 오늘이라 아직 끝나지 않은 하루다." : note; }

    /** 서비스가 기간을 거절하면 인자 거절로 바꾼다. 사유에 조회한 값은 없다 */
    private static <T> T asked(java.util.function.Supplier<T> q) {
        try {
            return q.get();
        } catch (BusinessException e) {
            throw new BadArgument("기간");
        }
    }

    private record Sum(long netSales, long orderCnt, long discount, long canceled) {
        /** 순매출 = 결제 금액 - 취소·환불이라 결제 금액은 둘을 더한 값이다 */
        SalesCompare.Totals totals() { return new SalesCompare.Totals(orderCnt, netSales + canceled, canceled); }

        /** 주문당 결제 금액, 원 단위 반올림. 주문이 없으면 없다 */
        Long perOrder() { return orderCnt == 0 ? null : daily(netSales + canceled, orderCnt); }

        static Sum of(List<Map<String, Object>> rows) {
            return new Sum(add(rows, "netSalesAmt"), add(rows, "paidOrderCnt"), DISCOUNTS.stream().mapToLong(k -> add(rows, k)).sum(), add(rows, "refundTotalAmt"));
        }
    }

    private static long add(List<Map<String, Object>> rows, String key) { return rows.stream().mapToLong(r -> num(r.get(key))).sum(); }

    private AiTool sales() {
        List<Param> params = period(Param.code("channel", "판매 채널. 없으면 전체", false, CHANNEL),
                Param.code("groupBy", "무엇으로 나눠 볼지. 없으면 날짜마다. 주 WEEK(월~일), 달 MONTH, 요일 WEEKDAY, 판매 채널 CHANNEL, 할인 종류 DISCOUNT, 회원과 비회원 CUSTOMER, 결제 수단 PAYMENT_METHOD, 결제한 시각 HOUR, 주문할 때의 회원 등급 GRADE, 환불 사유 REFUND_REASON", false, SPLITS.keySet()));
        params.addAll(against());
        return ToolKit.tool("sales_stat", "매출. 순매출 = 결제 금액 - 취소·환불. 날짜마다 또는 groupBy로 나눠 본다. 비교하면 차이와 그 몫을 준다. 92일까지, 나눠 보면 366일(결제 수단, 시각, 등급, 환불 사유는 92일)",
                params,
                "SYS_STAT_SALES", Scope.NONE, false, Set.of("date", "netSales", "orderCnt", "discount", "canceled", "bestDate", "bestNetSales", "channels", "previousNetSales", "netSalesDiff", "netSalesDiffRt",
                        "previousOrderCnt", "orderCntDiff", "orderCntDiffRt", "previousCanceled", "canceledDiff",
                        "paidAmt", "previousPaidAmt", "orderPart", "perOrderPart", "cancelPart", "dailyNetSales", "previousDailyNetSales",
                        "segment", "dayCnt", "netSalesShareRt", "discountShareRt", "paidShareRt", "perOrderAmt", "previousPerOrderAmt", "perOrderDiff", "discountDiff", "paidDiff", "refundCnt", "canceledShareRt"), MAX_DAYS, c -> {
            String split = c.code("groupBy");
            boolean raws = split != null && FROM_ORDERS.contains(split);
            int max = split == null || raws ? MAX_DAYS : MAX_GROUPED_DAYS;
            Period p = asked(c, max);
            String ch = c.code("channel");
            List<Map<String, Object>> raw = asked(() -> stats.sales(p.from(), p.to(), ch));
            Map<LocalDate, List<Map<String, Object>>> days = raw.stream().collect(Collectors.groupingBy(r -> (LocalDate) r.get("salesDt"), TreeMap::new, Collectors.toList()));
            List<Map<String, Object>> rows = new ArrayList<>();
            days.forEach((d, l) -> {
                Sum s = Sum.of(l);
                rows.add(row("date", d, "netSales", s.netSales(), "orderCnt", s.orderCnt(), "discount", s.discount(), "canceled", s.canceled()));
            });
            Sum t = Sum.of(raw);
            Map<String, Object> sum = row("netSales", t.netSales(), "paidAmt", t.totals().paidAmt(), "orderCnt", t.orderCnt(), "discount", t.discount(), "canceled", t.canceled(), "perOrderAmt", t.perOrder());
            // 같은 값이면 앞선 날. 팔린 것이 없으면 가장 높은 날도 없다
            rows.stream().max(Comparator.comparingLong((Map<String, Object> r) -> num(r.get("netSales"))).thenComparing(r -> (String) r.get("date"), Comparator.reverseOrder()))
                    .filter(b -> num(b.get("netSales")) > 0).ifPresent(b -> {
                sum.put("bestDate", b.get("date"));
                sum.put("bestNetSales", b.get("netSales"));
            });
            Map<String, Object> cond = conditions(p, "channel", ch == null ? "전체" : ToolKit.name(codes, "SALES_CHANNEL", ch),
                    "note", today(p, "테스트 계정 주문은 빠져 있다. 원가 자료가 없어 이익은 알 수 없다. 원가율을 말하면 그 값으로 가정해 계산할 수 있다."));
            coverage(cond, asked(() -> stats.salesCoverage(p.from(), p.to())));
            Map<String, Sum> now = byChannel(raw), before = null;
            List<Map<String, Object>> rawNow = raw, rawBefore = null;
            Period pNow = p, pBefore = null;
            if (compared(c)) {
                Map<Period, List<Map<String, Object>>> read = new java.util.HashMap<>(Map.of(p, raw));
                java.util.function.Function<Period, List<Map<String, Object>>> of = q -> read.computeIfAbsent(q, x -> asked(() -> stats.sales(x.from(), x.to(), ch)));
                // 집계 작업은 팔린 것이 없는 날에도 줄을 넣는다. 줄이 없는 날은 집계가 안 된 날이다
                Compare q = compare(c, p, max, cond, "매출", x -> asked(() -> stats.salesCoverage(x.from(), x.to())).missingDates().size());
                if (q.ok()) {   // 일부만 집계된 앞 기간의 합계는 주지 않는다: 두 값이 나란히 있으면 비교하게 된다
                    Sum a = Sum.of(of.apply(q.now())), b = Sum.of(of.apply(q.before()));
                    sum.putAll(row("previousNetSales", b.netSales(), "previousPaidAmt", b.totals().paidAmt(), "previousOrderCnt", b.orderCnt(), "previousCanceled", b.canceled(), "netSalesDiff", a.netSales() - b.netSales(),
                            "netSalesDiffRt", rate(a.netSales() - b.netSales(), b.netSales()), "orderCntDiff", a.orderCnt() - b.orderCnt(), "orderCntDiffRt", rate(a.orderCnt() - b.orderCnt(), b.orderCnt()), "canceledDiff", a.canceled() - b.canceled(),
                            "discountDiff", a.discount() - b.discount(), "previousPerOrderAmt", b.perOrder(), "perOrderDiff", a.perOrder() == null || b.perOrder() == null ? null : a.perOrder() - b.perOrder()));
                    SalesCompare.Parts parts = SalesCompare.parts(b.totals(), a.totals());
                    if (parts != null) sum.putAll(row("orderPart", parts.order(), "perOrderPart", parts.perOrder(), "cancelPart", parts.cancel()));
                    if (parts != null) {   // 순매출만 말하면 덜 팔았는데 더 판 것으로 읽힌다 (12-27 실제 회의: 결제 -11억, 환불 -17억, 순매출 +6억)
                        long sold = parts.order() + parts.perOrder(), net = a.netSales() - b.netSales();
                        if (sold < 0 && net > 0) note(cond, "순매출은 늘었지만 결제 금액은 줄었다. 취소·환불이 더 크게 줄어서다. 더 많이 팔았다고 하지 말고 둘을 함께 말한다.");
                        if (sold > 0 && net < 0) note(cond, "순매출은 줄었지만 결제 금액은 늘었다. 취소·환불이 더 크게 늘어서다. 덜 팔았다고 하지 말고 둘을 함께 말한다.");
                    }
                    if (q.now().days() != q.before().days()) sum.putAll(row("dailyNetSales", daily(a, q.now()), "previousDailyNetSales", daily(b, q.before())));
                    if (SalesCompare.few(b.totals(), a.totals())) note(cond, "주문이 " + SalesCompare.FEW_ORDERS + "건보다 적은 기간이 있어 비율은 참고만 한다.");
                    now = byChannel(of.apply(q.now()));
                    before = byChannel(of.apply(q.before()));
                    rawNow = of.apply(q.now());
                    rawBefore = of.apply(q.before());
                    pNow = q.now();
                    pBefore = q.before();
                }
            }
            if (ch == null) {
                Map<String, Sum> whole = byChannel(raw), x = now, y = before;
                java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>(whole.keySet());
                if (y != null) names.addAll(y.keySet());
                sum.put("channels", names.stream().map(k -> {
                    Sum none = new Sum(0, 0, 0, 0), w = whole.getOrDefault(k, none);
                    Map<String, Object> m = row("channel", ToolKit.name(codes, "SALES_CHANNEL", k), "netSales", w.netSales(), "orderCnt", w.orderCnt());
                    if (y != null) m.putAll(row("previousNetSales", y.getOrDefault(k, none).netSales(), "netSalesDiff", x.getOrDefault(k, none).netSales() - y.getOrDefault(k, none).netSales()));
                    return m;
                }).toList());
            }
            if (split == null) return new Found(rows, rows.size(), sum, marked(cond));
            sum.remove("channels");   // 나눠 본 줄이 따로 있다. 결과가 길면 회의실에서 다시 부를 몫이 모자란다
            cond.put("groupBy", SPLITS.get(split));
            sum.remove("bestDate");
            sum.remove("bestNetSales");
            List<Map<String, Object>> parts = split.equals("REFUND_REASON") ? refundParts(p, pNow, pBefore, ch, cond) : raws ? paidParts(split, p, pNow, pBefore, ch, cond) : split.equals("DISCOUNT") ? discountParts(raw, rawNow, rawBefore) : split.equals("CUSTOMER") ? customerParts(raw, rawNow, rawBefore) : parts(split, raw, rawNow, rawBefore, cond);
            return new Found(parts, parts.size(), sum, marked(cond));
        });
    }

    private static final String ASSUMPTION = "netSales와 deliveryFeeAmt만 실제 자료이고 assumed로 시작하는 값은 말한 원가율로 계산한 가정이다. 회사의 원가 자료가 아니다."
            + " 원가율은 팔린 때의 판매가(쿠폰과 등급 할인 전)에서 원가가 차지하는 몫으로 보고 모든 상품과 두 기간에 똑같이 썼다. 취소·환불된 상품은 원가도 돌아온 것으로 보았고 부가세를 뺐다."
            + " 결제 수수료, 배송비, 광고비, 인건비는 빼지 않아 영업이익이 아니다. 이익률의 차이는 할인과 배송비의 비중에서만 나온다. 판매가를 내려 판 것은 이익률에 나타나지 않고, 취소·환불은 이익 금액만 줄인다. 실제 원가가 달라졌는지는 알 수 없다.";

     
    private AiTool assumedProfit() {
        List<Param> params = new ArrayList<>(List.of(Param.number("costRt", "원가율(%). 사용자가 말한 값만", true, 1, 99).notKept()));
        params.addAll(samePeriod());
        params.addAll(sameAgainst());
        return ToolKit.tool("assumed_profit", "사용자가 말한 원가율로 계산한 매출총이익의 가정. 원가율을 말하지 않았으면 부르지 말고 묻는다. 366일까지", params, "SYS_STAT_SALES", Scope.NONE, false,
                Set.of("segment", "netSales", "deliveryFeeAmt", "assumedCostRt", "assumedNetSalesAmt", "assumedCostAmt", "assumedProfitAmt", "assumedProfitRt", "assumedProfitDiffAmt", "assumedProfitRtDiff"), 2, c -> {
            Period p = asked(c, MAX_GROUPED_DAYS);
            int rt = c.number("costRt", 0);
            Map<String, Object> cond = conditions(p, "channel", "전체", "assumption", "원가율 " + rt + "%", "note", today(p, ASSUMPTION));
            String unsaid = SimulationTools.unsaid(c);
            if (unsaid != null) cond.put("unsaidNote", unsaid);
            coverage(cond, asked(() -> stats.salesCoverage(p.from(), p.to())));
            Period now = p, before = null;
            if (compared(c)) {
                Compare q = compare(c, p, MAX_GROUPED_DAYS, cond, "매출", x -> asked(() -> stats.salesCoverage(x.from(), x.to())).missingDates().size());
                if (q.ok()) {
                    now = q.now();   // 오늘이 들었으면 오늘을 뺀 기간끼리
                    before = q.before();
                }
            }
            List<Map<String, Object>> rows = new ArrayList<>();
            SalesCompare.Assumed a = profitRow(rows, cond, now, rt), b = before == null ? null : profitRow(rows, cond, before, rt);
            Map<String, Object> sum = row("assumedCostRt", rt);
            if (a != null && b != null) sum.putAll(row("assumedProfitDiffAmt", a.profit() - b.profit(), "assumedProfitRtDiff", a.profitRt().subtract(b.profitRt())));
            return new Found(rows, rows.size(), sum, marked(cond));
        });
    }

    private SalesCompare.Assumed profitRow(List<Map<String, Object>> rows, Map<String, Object> cond, Period p, int rt) {
        List<Map<String, Object>> raw = asked(() -> stats.sales(p.from(), p.to(), null));
        Sum s = Sum.of(raw);
        SalesCompare.Assumed x = SalesCompare.assume(add(raw, "productSalesAmt"), s.totals(), rt);
        Map<String, Object> m = row("segment", p.from().equals(p.to()) ? p.from().toString() : p.from() + " ~ " + p.to(), "netSales", s.netSales());
        if (x != null) m.putAll(row("assumedNetSalesAmt", x.netSalesExVat(), "assumedCostAmt", x.cost(), "assumedProfitAmt", x.profit(), "assumedProfitRt", x.profitRt()));
        else cond.merge("emptyNote", m.get("segment") + ": 순매출이 0원 이하라 남은 상품을 알 수 없어 계산하지 않았다. 이익이 0원이라는 뜻이 아니다.", (a, b) -> a + " " + b);
        long delivery = add(raw, "deliveryFeeAmt");
        if (delivery > 0) m.put("deliveryFeeAmt", delivery);   // 순매출에 들어 있지만 원가는 없다: 있으면 이익률이 조금 높게 나온다
        rows.add(m);
        return x;
    }

    private static final List<String> WEEKDAYS = List.of("월요일", "화요일", "수요일", "목요일", "금요일", "토요일", "일요일");

    /** 주, 달, 요일, 채널마다의 매출. 요일과 채널은 앞 기간의 같은 것과 견준다 */
    private List<Map<String, Object>> parts(String split, List<Map<String, Object>> raw, List<Map<String, Object>> now, List<Map<String, Object>> before, Map<String, Object> cond) {
        java.util.function.Function<Map<String, Object>, String> key = r -> {
            LocalDate d = (LocalDate) r.get("salesDt");
            return switch (split) {
                case "WEEK" -> d.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY)).toString();
                case "MONTH" -> d.toString().substring(0, 7);
                case "WEEKDAY" -> String.valueOf(d.getDayOfWeek().getValue());
                default -> (String) r.get("salesChannelCd");
            };
        };
        boolean time = split.equals("WEEK") || split.equals("MONTH");
        Map<String, List<Map<String, Object>>> all = groups(raw, key), a = groups(now, key), b = before == null ? null : groups(before, key);
        if (time && before != null) note(cond, "주나 달마다의 줄에는 앞 기간의 값이 없다. 줄은 시간 순서라 이어진 줄끼리 견준다. 두 기간의 합계만 summary에 있다.");
        if (time) note(cond, "처음과 마지막 줄은 기간에 든 날만 센 것이다. 날 수는 dayCnt다.");
        java.util.TreeSet<String> keys = new java.util.TreeSet<>(all.keySet());
        if (b != null && !time) keys.addAll(b.keySet());
        long whole = Sum.of(raw).netSales();
        List<Map<String, Object>> out = new ArrayList<>();
        for (String k : keys) {
            List<Map<String, Object>> mine = all.getOrDefault(k, List.of());
            Sum s = Sum.of(mine);
            long days = days(mine);
            Map<String, Object> m = row("segment", switch (split) {
                case "WEEK", "MONTH" -> name(mine);
                case "WEEKDAY" -> WEEKDAYS.get(Integer.parseInt(k) - 1);
                default -> ToolKit.name(codes, "SALES_CHANNEL", k);
            }, "netSales", s.netSales(), "orderCnt", s.orderCnt(), "perOrderAmt", s.perOrder(), "discount", s.discount(), "canceled", s.canceled());
            if (!split.equals("CHANNEL")) m.putAll(row("dayCnt", days, "dailyNetSales", days == 0 ? null : daily(s.netSales(), days)));
            if (!time) m.put("netSalesShareRt", rate(s.netSales(), whole));
            if (b != null && !time) {
                Sum x = Sum.of(a.getOrDefault(k, List.of())), y = Sum.of(b.getOrDefault(k, List.of()));
                m.putAll(row("previousNetSales", y.netSales(), "netSalesDiff", x.netSales() - y.netSales(), "netSalesDiffRt", rate(x.netSales() - y.netSales(), y.netSales()), "orderCntDiff", x.orderCnt() - y.orderCnt(),
                        "previousPerOrderAmt", y.perOrder(), "discountDiff", x.discount() - y.discount(), "canceledDiff", x.canceled() - y.canceled()));
                if (split.equals("WEEKDAY") && days(b.getOrDefault(k, List.of())) > 0) m.put("previousDailyNetSales", daily(y.netSales(), days(b.get(k))));
            }
            out.add(m);
        }
        if (split.equals("CHANNEL")) out.sort(Comparator.comparingLong((Map<String, Object> m) -> num(m.get("netSales"))).reversed());
        return out;
    }

    private static Map<String, List<Map<String, Object>>> groups(List<Map<String, Object>> rows, java.util.function.Function<Map<String, Object>, String> key) {
        return rows.stream().collect(Collectors.groupingBy(key, TreeMap::new, Collectors.toList()));
    }

    private static long days(List<Map<String, Object>> rows) { return rows.stream().map(r -> r.get("salesDt")).distinct().count(); }

    /** 이 줄에 든 첫날과 끝날 */
    private static String name(List<Map<String, Object>> rows) {
        List<LocalDate> d = rows.stream().map(r -> (LocalDate) r.get("salesDt")).sorted().toList();
        return d.getFirst().equals(d.getLast()) ? d.getFirst().toString() : d.getFirst() + " ~ " + d.getLast();
    }

    private static final Map<String, String> DISCOUNT_NAMES = Map.of("gradeDiscountAmt", "등급 할인", "couponDiscountAmt", "쿠폰 할인", "promotionDiscountAmt", "프로모션 할인", "employeeDiscountAmt", "임직원 할인", "paymentMethodDiscountAmt", "결제 수단 할인");

    private static List<Map<String, Object>> discountParts(List<Map<String, Object>> raw, List<Map<String, Object>> now, List<Map<String, Object>> before) {
        long whole = Sum.of(raw).discount();
        List<Map<String, Object>> out = new ArrayList<>();
        for (String k : DISCOUNTS) {
            Map<String, Object> m = row("segment", DISCOUNT_NAMES.get(k), "discount", add(raw, k), "discountShareRt", rate(add(raw, k), whole));
            if (before != null) m.putAll(row("discountDiff", add(now, k) - add(before, k)));
            out.add(m);
        }
        return out;
    }

    /** 통계에는 비회원의 주문 수와 순매출만 따로 있다. 회원은 전체에서 뺀 것이다 */
    private static List<Map<String, Object>> customerParts(List<Map<String, Object>> raw, List<Map<String, Object>> now, List<Map<String, Object>> before) {
        long whole = add(raw, "netSalesAmt");
        List<Map<String, Object>> out = new ArrayList<>();
        for (boolean guest : new boolean[]{false, true}) {
            java.util.function.ToLongFunction<List<Map<String, Object>>> net = l -> guest ? add(l, "guestNetSalesAmt") : add(l, "netSalesAmt") - add(l, "guestNetSalesAmt"), cnt = l -> guest ? add(l, "guestPaidOrderCnt") : add(l, "paidOrderCnt") - add(l, "guestPaidOrderCnt");
            Map<String, Object> m = row("segment", guest ? "비회원" : "회원", "netSales", net.applyAsLong(raw), "orderCnt", cnt.applyAsLong(raw), "netSalesShareRt", rate(net.applyAsLong(raw), whole));
            if (before != null) m.putAll(row("previousNetSales", net.applyAsLong(before), "netSalesDiff", net.applyAsLong(now) - net.applyAsLong(before), "netSalesDiffRt", rate(net.applyAsLong(now) - net.applyAsLong(before), net.applyAsLong(before)),
                    "previousOrderCnt", cnt.applyAsLong(before), "orderCntDiff", cnt.applyAsLong(now) - cnt.applyAsLong(before)));
            out.add(m);
        }
        return out;
    }

    /** 완료된 환불의 사유. 더하면 통계의 취소·환불과 같다 */
    private List<Map<String, Object>> refundParts(Period p, Period now, Period before, String ch, Map<String, Object> cond) {
        java.util.function.Function<Period, Map<String, long[]>> read = q -> {
            Map<String, long[]> m = new LinkedHashMap<>();
            asked(() -> stats.refundedBy(q.from(), q.to(), ch)).forEach(r -> m.put(Objects.toString(r.get("keyVal"), ""), new long[]{num(r.get("canceled")), num(r.get("refundCnt"))}));
            return m;
        };
        Map<String, long[]> all = read.apply(p), a = before == null || now.equals(p) ? all : read.apply(now), b = before == null ? null : read.apply(before);
        note(cond, "이 기간에 끝난 환불이다. 이 기간의 주문이 환불된 것은 아니다.");
        java.util.LinkedHashSet<String> keys = new java.util.LinkedHashSet<>(all.keySet());
        if (b != null) keys.addAll(b.keySet());
        long whole = all.values().stream().mapToLong(v -> v[0]).sum();
        long[] none = {0, 0};
        List<Map<String, Object>> out = new ArrayList<>();
        for (String k : keys) {
            long[] v = all.getOrDefault(k, none);
            Map<String, Object> m = row("segment", k.isEmpty() ? "사유가 적히지 않음" : ToolKit.name(codes, "PAYMENT_REFUND_REASON", k), "canceled", v[0], "refundCnt", v[1], "canceledShareRt", rate(v[0], whole));
            if (b != null) {
                long[] x = a.getOrDefault(k, none), y = b.getOrDefault(k, none);
                m.putAll(row("previousCanceled", y[0], "canceledDiff", x[0] - y[0]));
            }
            out.add(m);
        }
        return out;
    }

    /** 결제 수단, 결제한 시각, 회원 등급. 통계에 없어 주문에서 바로 읽는다. 환불은 빼지 않은 결제 금액이다 */
    private List<Map<String, Object>> paidParts(String split, Period p, Period now, Period before, String ch, Map<String, Object> cond) {
        String kind = split.equals("PAYMENT_METHOD") ? "METHOD" : split, codeGroup = split.equals("GRADE") ? "MEMBER_GRADE" : "PAYMENT_METHOD", unknown = split.equals("GRADE") ? "비회원" : "알 수 없음";
        java.util.function.Function<Period, Map<String, long[]>> read = q -> {
            Map<String, long[]> m = new LinkedHashMap<>();
            asked(() -> stats.paidBy(q.from(), q.to(), kind, ch)).forEach(r -> m.put(Objects.toString(r.get("keyVal"), ""), new long[]{num(r.get("paidAmt")), num(r.get("orderCnt"))}));
            return m;
        };
        Map<String, long[]> all = read.apply(p), a = before == null || now.equals(p) ? all : read.apply(now), b = before == null ? null : read.apply(before);
        note(cond, "줄의 금액은 PG로 결제한 금액이고 취소와 환불을 빼지 않았다. 순매출이 아니다.");
        java.util.LinkedHashSet<String> keys = new java.util.LinkedHashSet<>(all.keySet());
        if (b != null) keys.addAll(b.keySet());
        long whole = all.values().stream().mapToLong(v -> v[0]).sum();
        long[] none = {0, 0};
        List<Map<String, Object>> out = new ArrayList<>();
        for (String k : keys) {
            long[] v = all.getOrDefault(k, none);
            Map<String, Object> m = row("segment", k.isEmpty() ? unknown : split.equals("HOUR") ? "%02d:00".formatted(Integer.parseInt(k)) : ToolKit.name(codes, codeGroup, k), "paidAmt", v[0], "orderCnt", v[1], "paidShareRt", rate(v[0], whole));
            if (b != null) {
                long[] x = a.getOrDefault(k, none), y = b.getOrDefault(k, none);
                m.putAll(row("previousPaidAmt", y[0], "paidDiff", x[0] - y[0], "previousOrderCnt", y[1], "orderCntDiff", x[1] - y[1]));
            }
            out.add(m);
        }
        return out;
    }

    private static Map<String, Sum> byChannel(List<Map<String, Object>> rows) {
        Map<String, Sum> m = new LinkedHashMap<>();
        rows.stream().collect(Collectors.groupingBy(r -> (String) r.get("salesChannelCd"), LinkedHashMap::new, Collectors.toList())).forEach((k, l) -> m.put(k, Sum.of(l)));
        return m;
    }

    /** 하루 평균, 원 단위 반올림 */
    private static long daily(Sum s, Period p) { return daily(s.netSales(), p.days()); }

    private static long daily(long amt, long n) { return java.math.BigDecimal.valueOf(amt).divide(java.math.BigDecimal.valueOf(n), 0, java.math.RoundingMode.HALF_UP).longValue(); }

    private AiTool products() {
        List<Param> params = samePeriod(Param.code("groupBy", "무엇으로 묶을지. 없으면 상품", false, Set.of("STYLE", "CATEGORY", "BRAND")), Param.text("category", "이 분류의 상품만. 분류의 한글 이름(예: 아우터, 코트)", false, 1, 30), ToolKit.styleNo(false),
                Param.code("sortBy", "큰 순서. 잘 팔린 것, 많이 팔린 것, 인기 있는 것은 비우거나(판매 금액) QTY(판매 수량). 앞 기간보다 는 것이나 준 것을 물었을 때만 UP, DOWN. 순판매 수량 NET_QTY, 반품 RETURN, 취소 CANCEL", false, SORTS.keySet()));
        params.addAll(sameAgainst());
        params.add(ToolKit.limit());
        return ToolKit.tool("product_stat", "상품 판매. 줄은 판매 금액(할인 전)이 큰 순이고 sortBy로 바꾼다. 수량이 가장 많은 것(topByQty)과 금액이 가장 큰 것(topBySales)은 늘 함께 준다: 둘은 다를 수 있다. 분류나 품번으로 좁힐 수 있다. 비교하면 줄마다 앞 기간 금액과 차이를, movers에 크게 달라진 것 셋을 준다",
                params,
                "SYS_STAT_PRODUCT", Scope.NONE, false, Set.of("rank", "name", "styleNo", "soldQty", "returnedQty", "netQty", "salesAmt", "canceledQty", "canceledAmt", "previousSalesAmt", "salesAmtDiff", "salesAmtDiffRt", "movers", "topByQty", "topBySales", "returnedRt", "canceledRt"), ToolKit.MAX_ROWS, c -> {
            Period p = asked(c, Math.min(MAX_DAYS, props.maxProductDays()));
            String g = Objects.requireNonNullElse(c.code("groupBy"), "STYLE");
            int all = Math.max(stats.readAll(), props.productLimitMax());   // 화면의 한도까지만 읽으면 그 수를 전체라고 말하게 된다
            String category = c.text("category"), sort = c.code("sortBy"), no = c.code("styleNo");
            if (no != null && !g.equals("STYLE")) throw new BadArgument("품번과 묶음");
            List<String> paths = category == null ? null : stats.categoryPaths(category.strip());
            if (paths != null && paths.isEmpty()) return Found.none(conditions(p, "category", category.strip(), "note", "그런 이름의 분류가 없다. 분류 이름을 다시 묻는다."));
            boolean moved = "UP".equals(sort) || "DOWN".equals(sort);
            java.util.function.Function<Period, List<Map<String, Object>>> read = q -> asked(() -> stats.products(q.from(), q.to(), g, all, paths));
            List<Map<String, Object>> raw = read.apply(p);
            boolean whole = raw.size() < all;   // 다 읽었을 때만 합계를 말할 수 있다
            Map<String, Object> cond = conditions(p, "groupBy", Map.of("STYLE", "상품", "CATEGORY", "소분류", "BRAND", "브랜드").get(g),
                    "note", today(p, (g.equals("STYLE") ? "상품마다 모든 컬러와 사이즈를 더한 숫자다. 이름에 든 컬러만의 숫자가 아니므로 \"모든 컬러를 더해\"라고 함께 쓴다. 상품은 이름 그대로 부르고 컬러로 풀어 부르지 않는다. " : "") + "판매 수량과 금액은 취소·반품을 빼지 않은 숫자이고, 금액은 할인 전이다. 순판매 수량(netQty)만 취소와 반품을 뺀 수량이다. 취소와 반품은 처리된 날에 들어간다." + (whole ? "" : " 상품이 많아 " + all + "개까지만 읽었다. 팔린 상품이 모두 몇 개인지와 전체 합계는 알 수 없다.")));
            if (category != null) cond.put("category", category.strip());
            if (sort != null) cond.put("sortBy", SORTS.get(sort) + (moved ? " 순" : "이 많은 순"));
            LocalDate blind = asked(() -> stats.lastWithoutReturns(p.from(), p.to()));
            if (blind != null) cond.put("returnNote", "이 기간의 " + blind + "까지는 반품을 세기 전에 만든 집계라 반품 수량을 알 수 없다. 0개가 아니다." + ("RETURN".equals(sort) || "NET_QTY".equals(sort) ? " 그래서 반품을 쓰는 순서로는 세우지 못했다." : ""));
            StatService.Coverage covered = asked(() -> stats.productCoverage(p.from(), p.to()));
            coverage(cond, covered);
            Map<Object, Long> before = null, now = null;
            List<Map<String, Object>> movers = null, last = List.of();
            if (compared(c) || moved) {
                Compare q = compare(c, p, Math.min(MAX_DAYS, props.maxProductDays()), cond, "상품 판매", x -> Math.max(asked(() -> stats.unconfirmedProductDays(x.from(), x.to())), asked(() -> stats.productCoverage(x.from(), x.to())).missingDates().size()));
                if (q.ok() && covered.missingDates().isEmpty()) {
                    List<Map<String, Object>> b = read.apply(q.before()), a = q.now().equals(p) ? raw : read.apply(q.now());
                    last = b;
                    before = amounts(b);
                    if (b.size() >= all) before.put(null, -1L);   // 앞 기간을 다 읽지 못함: 없는 상품을 0원으로 말하지 않는다
                    now = amounts(a);
                    if (a.size() >= all) now.put(null, -1L);
                    movers = SalesCompare.movers(items(b), items(a), a.size() < all && b.size() < all).stream().map(m -> {
                        Map<String, Object> x = row("name", m.name(), "salesAmt", m.now(), "previousSalesAmt", m.before(), "salesAmtDiff", m.diff(), "salesAmtDiffRt", rate(m.diff(), m.before()));
                        if (g.equals("STYLE")) x.put("styleNo", m.code());
                        return x;
                    }).toList();
                    note(cond, "줄은 이번 기간에 팔린 것만이다. movers는 앞 기간에만 팔린 것까지 보고 금액이 크게 달라진 순으로 셋이다." + (a.size() < all && b.size() < all ? "" : " 상품이 많아 두 기간에 모두 나온 것에서만 골랐다."));
                }
            }
            Map<Object, Long> prev = before, cur = now;
            List<Map<String, Object>> list = raw;
            if (moved && prev == null) {   // 0건을 주면 "팔린 것이 없다"로 읽는다(실제 회의에서 그랬다). 판매 금액 순으로 주고 무엇의 차례인지 밝힌다
                cond.put("sortBy", "판매 금액이 큰 순");
                cond.put("sortNote", "앞 기간과 비교하지 못해 " + SORTS.get(sort) + " 순으로는 세우지 못했다. 이 줄은 판매 금액이 큰 순이다. 늘었거나 줄어든 상품이라고 말하지 않는다.");
            } else if (moved) {   // 앞 기간에만 팔린 것도 줄어든 것이다
                Map<Object, Map<String, Object>> both = new LinkedHashMap<>();
                raw.forEach(r -> both.put(r.get("keyId"), r));
                if (!prev.containsKey(null) && !cur.containsKey(null)) last.forEach(r -> both.computeIfAbsent(r.get("keyId"), k -> row("keyId", k, "keyCd", r.get("keyCd"), "keyNm", r.get("keyNm"), "orderQty", 0L, "orderAmt", 0L, "canceledQty", 0L, "canceledAmt", 0L, "returnedQty", 0L)));
                int sign = "UP".equals(sort) ? 1 : -1;
                java.util.function.Function<Map<String, Object>, Long> diff = r -> { Long x = amount(cur, r.get("keyId")), y = amount(prev, r.get("keyId")); return x == null || y == null ? 0 : sign * (x - y); };
                list = both.values().stream().filter(r -> diff.apply(r) > 0).sorted(Comparator.comparingLong((Map<String, Object> r) -> diff.apply(r)).reversed()).toList();
            } else if (sort != null) {
                java.util.function.ToLongFunction<Map<String, Object>> by = r -> switch (sort) {
                    case "QTY" -> num(r.get("orderQty"));
                    case "NET_QTY" -> num(r.get("orderQty")) - num(r.get("canceledQty")) - num(r.get("returnedQty"));
                    case "RETURN" -> num(r.get("returnedQty"));
                    default -> num(r.get("canceledQty"));
                };
                list = blind != null && (sort.equals("RETURN") || sort.equals("NET_QTY")) ? List.of() : raw.stream().filter(r -> by.applyAsLong(r) > 0).sorted(Comparator.comparingLong(by).reversed()).toList();
                if (!whole) note(cond, "상품이 많아 판매 금액이 큰 " + all + "개 안에서만 골랐다.");
                if (whole && blind == null && no == null && (sort.equals("QTY") || sort.equals("NET_QTY"))) cond.put("rankNote", moves(raw, c.number("limit", 10)));
            }
            if (no != null) {
                list = list.stream().filter(r -> no.equals(r.get("keyCd"))).toList();
                cond.put("styleNo", no);
                if (list.isEmpty()) cond.put("note", whole ? "이 기간에 팔린 적이 없는 품번이거나 없는 품번이다." : "판매 금액이 큰 " + all + "개 안에 없는 품번이다. 팔렸는지는 알 수 없다.");
            }
            long found = list.size();
            List<Map<String, Object>> rows = list.stream().limit(c.number("limit", 10)).map(r -> {
                long amt = num(r.get("orderAmt"));
                Map<String, Object> m = row("rank", r.get("rank"), "name", r.get("keyNm"), "soldQty", r.get("orderQty"), "salesAmt", amt, "canceledQty", r.get("canceledQty"), "canceledAmt", r.get("canceledAmt"),
                        "returnedQty", blind != null ? null : num(r.get("returnedQty")), "netQty", blind != null ? null : num(r.get("orderQty")) - num(r.get("canceledQty")) - num(r.get("returnedQty")));
                if (sort != null || no != null) m.putAll(row("returnedRt", blind != null ? null : rate(num(r.get("returnedQty")), num(r.get("orderQty"))), "canceledRt", rate(num(r.get("canceledQty")), num(r.get("orderQty")))));
                if (sort != null) m.remove("rank");   // 순위는 판매 금액의 순위라 다른 차례로 보인 줄에 붙이면 헷갈린다
                if (g.equals("STYLE")) m.put("styleNo", r.get("keyCd"));
                if (prev != null) {
                    Long b = amount(prev, r.get("keyId")), a = amount(cur, r.get("keyId"));
                    boolean known = a != null && b != null;
                    m.putAll(row("previousSalesAmt", b, "salesAmtDiff", known ? a - b : null, "salesAmtDiffRt", known ? rate(a - b, b) : null));
                }
                return m;
            }).toList();
            Map<String, Object> sum = whole ? row("soldQty", add(raw, "orderQty"), "salesAmt", add(raw, "orderAmt"), "canceledQty", add(raw, "canceledQty"), "canceledAmt", add(raw, "canceledAmt"),
                    "returnedQty", blind != null ? null : add(raw, "returnedQty"), "netQty", blind != null ? null : add(raw, "orderQty") - add(raw, "canceledQty") - add(raw, "returnedQty")) : row();
            if (movers != null) sum.put("movers", movers);
            if (no == null && whole) {   // "많이 팔렸다"는 수량으로도 금액으로도 읽힌다. 한쪽만 주면 그것을 답으로 말한다
                java.util.function.Function<Map<String, Object>, Map<String, Object>> one = r -> {
                    Map<String, Object> m = row("name", r.get("keyNm"), "soldQty", r.get("orderQty"), "salesAmt", num(r.get("orderAmt")));
                    if (g.equals("STYLE")) m.put("styleNo", r.get("keyCd"));
                    return m;
                };
                raw.stream().filter(r -> num(r.get("orderQty")) > 0).max(Comparator.comparingLong(r -> num(r.get("orderQty")))).ifPresent(r -> sum.put("topByQty", one.apply(r)));
                raw.stream().filter(r -> num(r.get("orderAmt")) > 0).max(Comparator.comparingLong(r -> num(r.get("orderAmt")))).ifPresent(r -> sum.put("topBySales", one.apply(r)));
            }
            return new Found(rows, found, sum, marked(cond));
        });
    }

    private static List<SalesCompare.Item> items(List<Map<String, Object>> rows) {
        return rows.stream().map(r -> new SalesCompare.Item(r.get("keyId"), (String) r.get("keyCd"), Objects.toString(r.get("keyNm"), ""), num(r.get("orderAmt")))).toList();
    }

    private static Map<Object, Long> amounts(List<Map<String, Object>> rows) {
        Map<Object, Long> m = new java.util.HashMap<>();
        rows.forEach(r -> m.put(r.get("keyId"), num(r.get("orderAmt"))));
        return m;
    }

    /** 판매 수량과 취소·반품을 뺀 수량의 순위가 다른 상품을 모두. 모델이 두 표를 눈으로 견주면 일부만 말한다. 같은 수는 같은 순위다 */
    private static String moves(List<Map<String, Object>> raw, int top) {
        java.util.function.ToLongFunction<Map<String, Object>> qty = r -> num(r.get("orderQty")), net = r -> num(r.get("orderQty")) - num(r.get("canceledQty")) - num(r.get("returnedQty"));
        long[] q = raw.stream().mapToLong(qty).toArray(), n = raw.stream().mapToLong(net).toArray();
        List<String> l = new ArrayList<>();
        for (Map<String, Object> r : raw.stream().sorted(Comparator.comparingLong(qty).reversed()).toList()) {
            long a = 1 + java.util.Arrays.stream(q).filter(x -> x > qty.applyAsLong(r)).count(), b = 1 + java.util.Arrays.stream(n).filter(x -> x > net.applyAsLong(r)).count();
            if (a != b && Math.min(a, b) <= top) l.add(r.get("keyNm") + (r.get("keyCd") == null ? "" : "(" + r.get("keyCd") + ")") + " " + a + "위에서 " + b + "위");
        }
        return "판매 수량의 순위와 순판매 수량(취소·반품을 뺌)의 순위를 서버가 견줬다. 어느 한쪽에서 " + top + "위 안에 드는 상품 가운데 " + (l.isEmpty() ? "순위가 다른 것은 없다." : "순위가 다른 것은 " + l.size() + "개이고 이것이 전부다: " + String.join(", ", l) + ". 순위의 변화를 말할 때는 이것만 쓰고 일부만 말하지 않는다.");
    }

    /** 목록에 없으면 0원. 다 읽지 못한 목록(null 키가 있음)이면 모른다 */
    private static Long amount(Map<Object, Long> m, Object key) { return m.containsKey(key) ? m.get(key) : m.containsKey(null) ? null : Long.valueOf(0); }

    private AiTool members() {
        return ToolKit.tool("member_stat", "날짜별 가입과 탈퇴 확정 수", samePeriod(Param.code("channel", "가입한 채널. 없으면 전체", false, CHANNEL)),
                "SYS_STAT_MEMBER", Scope.NONE, false, Set.of("date", "joinCnt", "withdrawnCnt"), MAX_DAYS, c -> {
            Period p = asked(c, MAX_DAYS);
            String ch = c.code("channel");
            List<Map<String, Object>> raw = asked(() -> stats.memberMovements(p.from(), p.to(), ch));
            List<Map<String, Object>> rows = new ArrayList<>();
            raw.stream().collect(Collectors.groupingBy(r -> (LocalDate) r.get("statDt"), TreeMap::new, Collectors.toList()))
                    .forEach((d, l) -> rows.add(row("date", d, "joinCnt", add(l, "joinCnt"), "withdrawnCnt", add(l, "withdrawalConfirmedCnt"))));
            Map<String, Object> cond = conditions(p, "channel", ch == null ? "전체" : ToolKit.name(codes, "SALES_CHANNEL", ch), "note", today(p, "테스트 계정은 빠져 있다."));
            coverage(cond, asked(() -> stats.memberCoverage(p.from(), p.to())));
            return new Found(rows, rows.size(), row("joinCnt", add(raw, "joinCnt"), "withdrawnCnt", add(raw, "withdrawalConfirmedCnt")), cond);
        });
    }

    private AiTool attribution() {
        return ToolKit.tool("attribution_stat", "가입한 회원이 어디서 왔는지. 가입이 많은 순", samePeriod(Param.code("basis", "JOIN은 가입 직전, FIRST_VISIT은 첫 방문. 없으면 JOIN", false, Set.of("JOIN", "FIRST_VISIT")),
                Param.code("groupBy", "SOURCE 출처, SOURCE_MEDIUM 출처와 매체, CAMPAIGN 출처와 캠페인. 없으면 SOURCE", false, Set.of("SOURCE", "SOURCE_MEDIUM", "CAMPAIGN")), ToolKit.limit()),
                "SYS_STAT_MEMBER", Scope.NONE, true, Set.of("group", "joinCnt", "joinRt"), ToolKit.MAX_ROWS, c -> {
            Period p = asked(c, MAX_DAYS);
            String basis = Objects.requireNonNullElse(c.code("basis"), "JOIN"), g = Objects.requireNonNullElse(c.code("groupBy"), "SOURCE");
            List<Map<String, Object>> raw = asked(() -> stats.attribution(p.from(), p.to(), basis, g));
            List<Map<String, Object>> rows = raw.stream().limit(c.number("limit", ToolKit.MAX_ROWS)).map(r -> row("group", java.util.stream.Stream.of("sourceNm", "mediumNm", "campaignNm")
                    .map(r::get).filter(Objects::nonNull).map(StatTools::shorten).collect(Collectors.joining(" / ")), "joinCnt", r.get("joinCnt"), "joinRt", r.get("joinRt"))).toList();
            return new Found(rows, raw.size(), row("joinCnt", add(raw, "joinCnt")), conditions(p, "basis", basis.equals("JOIN") ? "가입 직전" : "첫 방문", "note", today(p, "테스트 계정은 빠지고 탈퇴한 회원은 들어 있다.")));
        });
    }

    private static final java.util.regex.Pattern EMAIL = java.util.regex.Pattern.compile("[^\\s/]*(?:@|%40)[^\\s/]*", java.util.regex.Pattern.CASE_INSENSITIVE);
    /** 아홉 자리부터. 광고 이름에 흔한 날짜(20261224, 2026-12-24)는 여덟 자리라 남는다 */
    private static final java.util.regex.Pattern LONG_NUMBER = java.util.regex.Pattern.compile("(?:[0-9][ ._+()-]{0,3}){8,}[0-9]");

    /** 주소에서 온 글이라 누구나 적을 수 있다. 이메일과 긴 숫자를 먼저 가린 뒤 자른다(먼저 자르면 반만 남은 번호를 알아보지 못한다) */
    static String shorten(Object v) {
        String s = java.text.Normalizer.normalize(v.toString(), java.text.Normalizer.Form.NFKC);
        s = LONG_NUMBER.matcher(EMAIL.matcher(s).replaceAll("#")).replaceAll("#");
        return s.length() <= 60 ? s : s.substring(0, 60);
    }
}
