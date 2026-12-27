package com.shop.ai.agent;

import com.shop.admin.service.AdminAuthorization;
import com.shop.ai.agent.ToolKit.BadArgument;
import com.shop.ai.agent.ToolKit.Found;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Param;
import com.shop.ai.tool.AiTool.Scope;
import com.shop.security.SecurityReports;
import com.shop.security.SecurityReports.Area;
import com.shop.security.SecurityReports.Line;
import com.shop.security.SecurityReports.Report;
import com.shop.security.SecurityReports.Unchecked;
import com.shop.security.SecurityReports.Why;
import com.shop.security.SecuritySignals;
import com.shop.security.SecuritySignals.Signal;
import com.shop.security.SecuritySignals.Verdict;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static com.shop.ai.tool.AiTool.row;

/**
 * 보안 분석의 도구. 서버가 규칙으로 정한 판정과 건수만 준다. 어느 것을 얼마 동안 볼지는 모델이 질문을 읽고 고른다.
 * 사람이 적을 수 있는 글(로그인 아이디, 브라우저 정보, 사유, 메모)과 사람을 가리키는 값은 한 칸도 없다: 개인정보가 나가지 않고, 기록에 심은 지시도 모델에 닿지 않는다.
 */
final class SecurityTools {

    static final String CHECK = "security_check", COMPARE = "security_compare", DAILY = "security_daily",
            OVER = "기준을 넘음", WITHIN = "넘지 않음", COUNT_ONLY = "건수만", UNCHECKED = "확인하지 못함", NOT_RECORDED = "기록이 없음";
    static final Set<String> MENUS = Arrays.stream(Area.values()).map(a -> a.menu).collect(Collectors.toUnmodifiableSet());
    /** 기간에 일어난 수가 아니라 지금의 상태라 두 기간이나 날마다를 견줄 수 없는 것 */
    private static final Set<String> NOW_ONLY = Set.of("PII_REVIEW_OVERDUE", "PAYMENT_UNKNOWN", "PAYMENT_EXCEPTION_OPEN");
    private static final int DAYS = 7, DAILY_DAYS = 7;

    private final SecurityReports reports;
    private final AdminAuthorization authz;
    private final Clock clock;

    SecurityTools(SecurityReports reports, AdminAuthorization authz, Clock clock) {
        this.reports = reports;
        this.authz = authz;
        this.clock = clock;
    }

    private static final Param AREA = Param.code("area", "영역. 없으면 모두. ADMIN_ACCESS 관리자 로그인과 개인정보 접근, PAYMENT 결제 반복 실패와 이상 승인, AI 막힌 도구 호출과 비용", false, Arrays.stream(Area.values()).map(Enum::name).collect(Collectors.toSet())),
            FROM = Param.date("from", "시작일", false), TO = Param.date("to", "끝일. 오늘까지", false);

    private static Param rule(boolean required, Set<String> codes) {
        return Param.code("rule", (required ? "신호 하나의 코드: " : "신호 하나만 볼 때 그 코드. 없으면 모두: ") + SecurityRules.all().entrySet().stream().filter(e -> codes.contains(e.getKey())).map(e -> e.getKey() + " " + e.getValue().name()).collect(Collectors.joining(", ")), required, codes);
    }

    List<AiTool> all() {
        Set<String> every = SecurityRules.all().keySet(), counted = every.stream().filter(c -> !NOW_ONLY.contains(c)).collect(Collectors.toUnmodifiableSet());
        return List.of(
                tool(CHECK, "보안 신호마다의 건수와 서버의 판정, 가능한 원인과 확인할 일. 기준을 넘은 것이 먼저 나온다. 기간이 없으면 오늘까지 7일, 길면 31일",
                        List.of(AREA, rule(false, every), FROM, TO), Set.of("code", "name", "area", "verdict", "count", "unit", "basis", "lastAt", "cause", "unknown", "action", "screen", "overRuleCnt", "withinRuleCnt", "countOnlyRuleCnt", "uncheckedAreaCnt"), this::check),
                tool(COMPARE, "같은 신호의 수를 바로 앞의 같은 길이 기간과 견준다. 늘었는지 줄었는지 물을 때. 기간이 없으면 어제까지 7일",
                        List.of(AREA, rule(false, counted), FROM, TO), Set.of("code", "name", "area", "verdict", "count", "previousCount", "changeCnt", "unit", "basis"), this::compare),
                tool(DAILY, "신호 하나의 날짜별 수. 언제 많았는지 물을 때. 한 번에 7일까지. 기간이 없으면 오늘까지 7일",
                        List.of(rule(true, counted), FROM, TO), Set.of("date", "name", "count", "unit", "basis", "total"), this::daily));
    }

    /** 조회만 하지만 읽기 전용 연결로는 부르지 않는다: 영역마다 저장점을 두는데 (한 영역의 실패가 나머지를 막지 않게) MySQL 연결은 읽기 전용이면 저장점을 만들지 못해 모든 영역이 "조회하지 못함"이 된다 */
    private static AiTool tool(String name, String says, List<Param> params, Set<String> fields, ToolKit.Find find) {
        return ToolKit.tool(name, says + ". 누구인지는 나오지 않는다", params, "SYS_PII_ACCESS_LOG", Scope.NONE, false, fields, 40, find).withOwnMenus(MENUS);
    }

    /** 영역마다의 권한은 부를 때마다 여기서 다시 본다 */
    private Report read(AiTool.Call c, LocalDate from, LocalDate to) {
        String rule = c.code("rule"), area = c.code("area");
        if (rule != null) {
            String own = area(rule).name();
            if (area != null && !area.equals(own)) throw new BadArgument("area");   // 접속 기록에 남길지는 인자로 가르므로 어긋난 채 읽지 않는다
            area = own;
        }
        long admin = ToolKit.admin(c);
        return reports.read(area == null ? Set.of() : Set.of(Area.valueOf(area)), from, to, authz.permissions(admin), authz.isSuperAdmin(admin));
    }

    private record Span(LocalDate from, LocalDate to) {}

    private Span span(AiTool.Call c, LocalDate end, int days, int max) {
        LocalDate from = c.date("from"), to = c.date("to"), today = LocalDate.now(clock);
        if (to == null) to = from == null ? end : from.plusDays(max - 1L).isBefore(today) ? from.plusDays(max - 1L) : today;
        if (from == null) from = to.minusDays(days - 1L);
        if (from.isAfter(to) || to.isAfter(today) || ChronoUnit.DAYS.between(from, to) >= max) throw new BadArgument("기간");
        return new Span(from, to);
    }

    private Found check(AiTool.Call c) {
        Span s = span(c, LocalDate.now(clock), DAYS, SecuritySignals.MAX_DAYS);
        return found(only(read(c, s.from(), s.to()), c.code("rule")), c.code("rule"));
    }

    private Found compare(AiTool.Call c) {
        Span s = span(c, LocalDate.now(clock).minusDays(1), DAYS, SecuritySignals.MAX_DAYS);
        long days = ChronoUnit.DAYS.between(s.from(), s.to()) + 1;
        String rule = c.code("rule");
        return compared(only(read(c, s.from(), s.to()), rule), only(read(c, s.from().minusDays(days), s.from().minusDays(1)), rule), rule);
    }

    static Found compared(Report now, Report before, String rule) {
        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, Signal> old = new HashMap<>();
        before.lines().forEach(l -> old.put(l.signal().code(), l.signal()));
        for (Line l : now.lines()) {
            Signal s = l.signal(), p = old.get(s.code());
            if (NOW_ONLY.contains(s.code()) || s.count() == null || p == null || p.count() == null) continue;
            rows.add(row("code", s.code(), "name", s.name(), "area", l.area().label, "verdict", verdict(s), "count", s.count(), "previousCount", p.count(), "changeCnt", s.count() - p.count(), "unit", unit(s), "basis", s.basis()));
        }
        java.util.stream.Stream.concat(now.unchecked().stream(), before.unchecked().stream()).collect(Collectors.toMap(Unchecked::area, u -> u, (a, b) -> a, java.util.LinkedHashMap::new)).values().forEach(u -> rows.add(unchecked(u)));
        Map<String, Object> on = conditions(now, rule);
        on.put("previousFrom", before.from().toString());
        on.put("previousTo", before.to().toString());
        return new Found(rows, rows.size(), Map.of(), on);
    }

    private Found daily(AiTool.Call c) {
        Span s = span(c, LocalDate.now(clock), DAILY_DAYS, DAILY_DAYS);
        String rule = c.code("rule");
        List<Map<String, Object>> rows = new ArrayList<>();
        long total = 0;
        Report last = null;
        for (LocalDate d : s.from().datesUntil(s.to().plusDays(1)).toList()) {
            last = only(read(c, d, d), rule);
            if (!last.unchecked().isEmpty()) return new Found(List.of(unchecked(last.unchecked().getFirst())), 1, Map.of(), row("from", s.from(), "to", s.to(), "rule", SecurityRules.of(rule).name()));   // 며칠만 읽은 수를 전체로 보이지 않는다
            for (Line l : last.lines()) {
                rows.add(row("date", d, "name", l.signal().name(), "count", l.signal().count(), "unit", unit(l.signal()), "basis", l.signal().basis()));
                total += l.signal().count();
            }
        }
        return new Found(rows, rows.size(), row("total", total), row("from", s.from(), "to", s.to(), "rule", SecurityRules.of(rule).name()));
    }

    /** 신호가 든 영역. 영역의 메뉴와 신호를 처리할 메뉴가 같다 */
    static Area area(String rule) { return Arrays.stream(Area.values()).filter(a -> a.menu.equals(SecurityRules.of(rule).menu())).findFirst().orElseThrow(); }

    /** 신호 하나만 남기고 수를 다시 센다. rule이 null이면 그대로 */
    static Report only(Report r, String rule) {
        if (rule == null) return r;
        List<Line> l = r.lines().stream().filter(x -> x.signal().code().equals(rule)).toList();
        java.util.function.ToIntFunction<Verdict> n = v -> (int) l.stream().filter(x -> x.signal().verdict() == v).count();
        return new Report(r.from(), r.to(), r.asOf(), new SecurityReports.Totals(n.applyAsInt(Verdict.FOUND), n.applyAsInt(Verdict.NONE), n.applyAsInt(Verdict.NO_STANDARD), r.totals().unchecked()), l, r.unchecked(), List.of());
    }

    static Found found(Report r) { return found(r, null); }

    /** @param rule 신호 하나만 보았으면 그 코드. 답이 전체를 본 것처럼 읽히지 않게 조건에 적는다 */
    static Found found(Report r, String rule) {
        List<Map<String, Object>> rows = new ArrayList<>();
        // 확인하지 못한 영역은 기준을 넘은 것 바로 뒤: 줄이 잘려도 빠지지 않게
        r.lines().stream().filter(l -> l.signal().verdict() == Verdict.FOUND).forEach(l -> rows.add(line(l)));
        r.unchecked().forEach(u -> rows.add(unchecked(u)));
        r.lines().stream().filter(l -> l.signal().verdict() != Verdict.FOUND).forEach(l -> rows.add(line(l)));
        r.notRecorded().forEach(s -> rows.add(row("code", s.code(), "name", s.name(), "area", null, "verdict", NOT_RECORDED, "count", null, "basis", s.basis(), "lastAt", null)));
        return new Found(rows, rows.size(), row("overRuleCnt", r.totals().over(), "withinRuleCnt", r.totals().within(), "countOnlyRuleCnt", r.totals().countOnly(), "uncheckedAreaCnt", r.totals().unchecked()), conditions(r, rule));
    }

    private static Map<String, Object> conditions(Report r, String rule) { return new java.util.LinkedHashMap<>(rule == null ? row("from", r.from(), "to", r.to()) : row("from", r.from(), "to", r.to(), "rule", SecurityRules.of(rule).name())); }

    private static Map<String, Object> unchecked(Unchecked u) {
        return row("code", u.area().name(), "name", u.area().label, "area", u.area().label, "verdict", UNCHECKED, "count", null, "basis", u.why() == Why.NOT_PERMITTED ? "볼 권한이 없음" : "조회하지 못함", "lastAt", null);
    }

    private static String unit(Signal s) { return SecurityRules.of(s.code()) == null ? "건" : SecurityRules.of(s.code()).unit(); }

    private static String verdict(Signal s) {
        return switch (s.verdict()) {
            case FOUND -> OVER;
            case NONE -> WITHIN;
            case NO_STANDARD -> COUNT_ONLY;
            case NOT_RECORDED -> UNCHECKED;
        };
    }

    /** 원인과 할 일은 기준을 넘은 줄에만: 넘지 않은 것의 원인을 말하지 않게 */
    private static Map<String, Object> line(Line l) {
        Signal s = l.signal();
        Map<String, Object> m = new java.util.LinkedHashMap<>(row("code", s.code(), "name", s.name(), "area", l.area().label, "verdict", verdict(s), "count", s.count(), "unit", unit(s), "basis", s.basis(), "lastAt", ToolKit.at(s.lastAt())));
        SecurityRules.Rule r = SecurityRules.of(s.code());
        if (s.verdict() == Verdict.FOUND && r != null) {
            m.put("cause", r.cause());
            m.put("unknown", r.unknown());
            m.put("action", r.action());
            m.put("screen", r.screen());
        }
        return m;
    }
}
