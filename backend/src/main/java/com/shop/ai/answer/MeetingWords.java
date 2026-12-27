package com.shop.ai.answer;

import com.shop.ai.tool.AiToolGate.Outcome;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * 운영 회의실에서 글을 쓰는 도우미의 답 대신 서버가 쓰는 글. 조회한 결과 전체로 셈하고, 모델이 표에 무엇을 골랐는지는 보지 않는다.
 * 까닭이나 권유는 쓰지 않는다: 자료에 있는 사실만 적는다.
 */
public final class MeetingWords {

    /** 상품의 이름과 세는 말 */
    public record Goods(String name, String unit) {
        public static final Goods UNKNOWN = new Goods(null, "개");
    }

    /** 대분류마다 세는 말. 모르는 분류는 개 */
    public static String unit(String largeCategory) {
        return switch (Objects.toString(largeCategory, "")) {
            case "OUTER", "TOP", "BOTTOM", "DRESS", "JUMPSUIT" -> "장";
            case "SHOES" -> "켤레";
            default -> "개";
        };
    }

    private MeetingWords() {}

    public static String text(Collection<Outcome> evidence, Function<String, Goods> goods) {
        LinkedHashSet<String> l = new LinkedHashSet<>();
        for (Outcome o : evidence) if (com.shop.ai.tool.AiSeen.read(o)) {
            String line = line(o, goods);
            if (line == null || l.stream().noneMatch(x -> x != null && x.startsWith(line))) l.add(line);   // 같은 매출을 날짜와 할인으로 두 번 물으면 같은 글이 된다
        }
        return String.join("\n", l);
    }

    /** 핵심 한 줄로 고르는 차례: 급한 것부터 */
    private static final List<String> KEYS = List.of("today_todo", "supply_deadlines", "shipment_stalls", "payment_exceptions", "hold_reasons", "sales_stat", "product_stat", "price_requests", "stock_search");

    /** 조회한 것 가운데 종합에 올릴 한 줄 (HX-49). 카드에 있는 글의 첫 문장이고, 첫 문장만으로 뜻이 모자란 할 일과 재고는 두 문장이다. 읽은 것이 없으면 null */
    public static String key(Collection<Outcome> evidence, Function<String, Goods> goods) {
        Outcome o = evidence.stream().filter(com.shop.ai.tool.AiSeen::read).min(Comparator.comparingInt(x -> KEYS.contains(x.tool()) ? KEYS.indexOf(x.tool()) : KEYS.size())).orElse(null);
        if (o == null) return null;
        if (o.tool().equals("price_requests") && o.args() != null && "PENDING".equals(o.args().get("approval")) && o.args().get("styleNo") == null && o.args().get("waitingForMe") == null)
            return (o.brands() == null || o.brands().all() ? "" : "담당 브랜드에 ") + (o.totalCnt() == 0 ? "결재를 기다리는 가격 변경 요청이 없습니다." : "결재를 기다리는 가격 변경 요청이 " + Ko.n(o.totalCnt()) + "건 있습니다.");
        String all = line(o, goods);
        if (o.tool().equals("payment_exceptions")) return all;   // 더 있을 수 있다는 말과 조회하지 않은 것까지 한 뜻이다 (HX-51)
        if (o.tool().equals("today_todo") && o.summary().get("unread") != null) return all;
        String[] said = all.split("(?<=다\\.) ");
        return said.length > 1 && (o.tool().equals("today_todo") || o.tool().equals("stock_search")) ? said[0] + " " + said[1] : said[0] + (o.tool().equals("sales_stat") || o.tool().equals("product_stat") ? today(o) : "");   // 오늘이 든 기간은 아직 늘어난다 (HX-51)
    }

    /** 매일 검증은 조회한 줄 수가 아니라 서버가 센 오늘의 검사로 */
    public static String key(AiAnswer.SystemCheck c) {
        // 하나도 끝나지 않았으면 "위반 0건"이 아니라 모르는 것이다
        if (c.jobCnt() > 0 && c.doneCnt() == 0 && c.violatedCnt() == 0) return "오늘의 검사 작업 " + Ko.n(c.jobCnt()) + "개 가운데 끝난 것이 없어, 위반이 있는지 아직 확인하지 못했습니다.";
        return "오늘의 검사 작업 " + Ko.n(c.jobCnt()) + "개 가운데 " + Ko.n(c.doneCnt()) + "개가 끝났고, 찾은 위반은 " + Ko.n(c.violatedCnt()) + "건입니다." + (c.unverifiedCnt() > 0 ? " 확인하지 못한 검사가 " + Ko.n(c.unverifiedCnt()) + "개 있습니다." : "");
    }

    private static String line(Outcome o, Function<String, Goods> goods) {
        Map<String, Object> s = o.summary();
        String warning = o.conditions().get("coverageNote") instanceof String note && !note.isBlank() ? note + ". " : "";
        return warning + switch (o.tool()) {
            case "sales_stat" -> sales(o);
            case "product_stat" -> products(o, goods);
            case "member_stat" -> period(o) + " 새로 가입한 회원은 " + Ko.n(s.get("joinCnt")) + "명, 탈퇴가 확정된 회원은 " + Ko.n(s.get("withdrawnCnt")) + "명입니다.";
            case "attribution_stat" -> o.rows().isEmpty() ? period(o) + " 가입 경로로 집계된 회원이 없습니다."
                    : period(o) + " 가입한 회원 " + Ko.n(s.get("joinCnt")) + "명 가운데 " + Ko.subject(o.rows().getFirst().get("group").toString()) + " " + Ko.n(o.rows().getFirst().get("joinCnt")) + "명으로 가장 많습니다.";
            case "today_todo" -> todo(o);
            case "supply_deadlines" -> deadlines(o);
            case "shipment_stalls" -> stalls(o);
            case "hold_reasons" -> holds(o);
            case "payment_exceptions" -> payments(o);
            case "stock_search" -> stock(o, goods);
            case "order_status" -> "주문은 모두 " + Ko.n(s.get("total")) + "건입니다." + most(o);
            case "open_shipments" -> "끝나지 않은 출고는 " + Ko.n(s.get("total")) + "건이고, 도착 예정일이 지난 것은 " + Ko.n(s.get("lateCnt")) + "건입니다.";
            case "warehouse_stock" -> warehouses(o, goods);
            case "selling_short" -> o.rows().isEmpty() ? period(o) + "에 팔린 수량보다 재고가 적은 옵션은 없습니다."
                    : period(o) + "에 팔린 수량보다 지금 주문 가능 재고가 적은 옵션은 " + Ko.n(Math.max(o.totalCnt(), o.rows().size())) + "개입니다." + shortest(o.rows().getFirst(), goods) + gone(o, goods);
            case "open_refunds" -> "끝나지 않은 환불 요청은 " + Ko.n(s.get("total")) + "건, 아직 돌려주지 않은 금액은 " + Ko.won(s.get("leftAmt")) + "이고, 기한이 지난 것은 " + Ko.n(s.get("lateCnt")) + "건입니다.";
            case "inquiry_status" -> "고객 문의는 " + Ko.n(s.get("total")) + "건이고, 답변 기한이 지난 것은 " + Ko.n(s.get("lateCnt")) + "건입니다.";
            case "data_checks" -> checks(o);
            case "batch_runs" -> batches(o);
            case "stock_exceptions" -> exceptions(o);
            case "recon_runs" -> o.rows().isEmpty() ? ranged(o) + " 재고 대사를 돌린 기록이 없습니다."
                    : ranged(o) + " 재고 대사는 " + Ko.n(Math.max(o.totalCnt(), o.rows().size())) + "번 돌았고, " + (o.totalCnt() > o.rows().size() ? "그 가운데 최근 " + Ko.n(o.rows().size()) + "번에서 " : "") + "찾은 차이는 " + Ko.n(o.rows().stream().mapToLong(r -> Ko.num(r.get("differenceCnt"))).sum()) + "건입니다.";
            default -> Ko.object(name(o)) + " " + Ko.n(Math.max(o.totalCnt(), o.rows().size())) + "건 조회했습니다.";
        };
    }

    /** 자료의 정합성: 위반이 나온 영역과 판정을 그 결과의 날짜와 함께. 위반이 없어도 모르는 영역이 있으면 문제가 없다고 하지 않는다 */
    private static String checks(Outcome o) {
        List<Map<String, Object>> bad = o.rows().stream().filter(r -> Ko.num(r.get("violatedCnt")) > 0 || Ko.num(r.get("openExceptionCnt")) > 0).toList();
        long normal = o.rows().stream().filter(r -> "정상".equals(r.get("verdict"))).count(), unknown = o.rows().size() - normal - bad.size();
        String more = unknown > 0 ? " 지금 상태를 모르는 영역이 " + Ko.n(unknown) + "곳 있습니다." : "";
        if (bad.isEmpty()) return o.rows().isEmpty() ? "자료 검증의 결과가 없습니다." : unknown == 0 ? "자료 검증에서 본 영역 " + Ko.n(normal) + "곳은 정해 둔 규칙을 모두 통과했습니다." : "자료 검증에서 위반이 나온 영역은 없습니다." + more;
        return "자료 검증에서 살펴볼 영역은 " + Ko.n(bad.size()) + "곳입니다. " + String.join(" ", bad.stream().limit(3).map(r -> r.get("area") + ": " + r.get("verdict") + day(r.get("resultAt")) + ".").toList()) + more;
    }

    /** 그 결과가 나온 날. 오래된 결과를 오늘의 일로 읽지 않게 */
    private static String day(Object at) {
        String s = Objects.toString(at, "");
        return s.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}.*") ? " (" + Integer.parseInt(s.substring(5, 7)) + "월 " + Integer.parseInt(s.substring(8, 10)) + "일 결과)" : "";
    }

    /** 이력을 본 날짜. 집계의 기간이 아니라 며칠치를 보았는지라 Periods와 따로 읽는다 */
    private static String ranged(Outcome o) {
        String f = Objects.toString(o.conditions().get("from"), ""), t = Objects.toString(o.conditions().get("to"), "");
        return f.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") && t.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") ? Ko.period(LocalDate.parse(f), LocalDate.parse(t), day(o)) : "조회한 기간에";
    }

    /** 배치 작업: 무엇으로 좁혀 보았는지와 가장 최근 것 하나 */
    private static String batches(Outcome o) {
        String status = Objects.toString(o.conditions().get("status"), "전체"), what = ("전체".equals(Objects.toString(o.conditions().get("checksOnly"), "전체")) ? "배치 작업" : "매일 검증과 재고 대사") + ("전체".equals(status) ? "" : " 가운데 '" + status + "'인 것");
        if (o.rows().isEmpty()) return ranged(o) + " " + what + "의 실행 기록이 없습니다.";
        Map<String, Object> last = o.rows().getFirst();
        return ranged(o) + " " + what + "의 실행은 " + Ko.n(Math.max(o.totalCnt(), o.rows().size())) + "번입니다." + (o.rows().size() < o.totalCnt() ? "" : " 작업은 " + o.rows().stream().map(r -> r.get("jobNm")).distinct().count() + "가지입니다.") + " 가장 최근은 '" + last.get("jobNm") + "'(" + last.get("status") + ")입니다.";
    }

    private static String exceptions(Outcome o) {
        String status = Objects.toString(o.conditions().get("status"), "전체"), what = "전체".equals(status) ? "재고 예외" : "'" + status + "' 상태의 재고 예외";
        if (o.rows().isEmpty()) return Ko.subject(what) + " 없습니다.";
        Map<String, Object> first = o.rows().getFirst();
        return Ko.topic(what) + " " + Ko.n(Math.max(o.totalCnt(), o.rows().size())) + "건입니다." + (first.get("styleNm") == null || first.get("type") == null ? "" : " 그 가운데 하나는 " + first.get("styleNm") + "의 " + first.get("type") + "입니다.");
    }

    /** 가장 많은 상태 하나. 상태마다의 건수는 표에 있다 */
    private static String most(Outcome o) {
        return o.rows().stream().filter(r -> r.get("status") != null && Ko.num(r.get("count")) > 0).max(java.util.Comparator.comparingLong(r -> Ko.num(r.get("count")))).map(r -> " 가장 많은 상태는 " + r.get("status") + "(" + Ko.n(r.get("count")) + "건)입니다.").orElse("");
    }

    /** 한 창고가 0이어도 다른 창고에 남아 있으면 품절이 아니다: 합계와 창고별 수를 함께 쓴다 */
    private static String warehouses(Outcome o, Function<String, Goods> goods) {
        if (o.rows().isEmpty()) return "조회한 조건의 재고 자료가 없습니다.";
        String no = Objects.toString(o.conditions().get("styleNo"), "전체"), unit = no.equals("전체") ? "개" : goods.apply(no).unit();
        return (no.equals("전체") ? "" : no + "의 ") + "주문 가능 재고는 " + (o.rows().size() == 1 ? "" : "창고를 모두 더해 ") + Ko.n(o.summary().get("orderableQty")) + unit + "입니다. "
                + o.rows().stream().map(r -> r.get("warehouse") + " " + Ko.n(r.get("orderableQty")) + unit).collect(java.util.stream.Collectors.joining(", ")) + ".";
    }

    private static String shortest(Map<String, Object> r, Function<String, Goods> goods) {
        String no = Objects.toString(r.get("styleNo"), ""), unit = goods.apply(no).unit();
        return " 가장 많이 팔린 것은 " + no + " " + Objects.toString(r.get("color"), "") + " / " + Objects.toString(r.get("size"), "") + "로, " + Ko.n(r.get("soldQty")) + unit + " 팔렸고 " + Ko.n(r.get("orderableQty")) + unit + " 남아 있습니다.";
    }

     
    private static String gone(Outcome o, Function<String, Goods> goods) {
        if (Ko.num(o.rows().getFirst().get("orderableQty")) == 0) return "";
        Map<String, Object> r = o.rows().stream().filter(x -> x.get("orderableQty") instanceof Number n && n.longValue() == 0).findFirst().orElse(null);
        if (r == null) return "";
        String no = Objects.toString(r.get("styleNo"), "");
        return " 하나도 남지 않은 것 가운데 가장 많이 팔린 것은 " + no + " " + Objects.toString(r.get("color"), "") + " / " + Objects.toString(r.get("size"), "") + "로, " + Ko.n(r.get("soldQty")) + goods.apply(no).unit() + " 팔렸습니다.";
    }

    private static String name(Outcome o) { return com.shop.ai.agent.AiCatalog.TOOL_NAMES.getOrDefault(o.tool(), "자료"); }

    private static LocalDate day(Outcome o) { return o.asOf() == null ? null : o.asOf().toLocalDate(); }

    private static String period(Outcome o) {
        LocalDate[] p = Periods.read(o);
        return p == null ? "조회한 기간에" : Ko.period(p[0], p[1], day(o));
    }

    private static String sales(Outcome o) {
        Map<String, Object> s = o.summary();
        String where = o.conditions().get("channel") == null || "전체".equals(o.conditions().get("channel")) ? "" : " " + o.conditions().get("channel");
        if (Ko.num(s.get("orderCnt")) == 0 && Ko.num(s.get("netSales")) == 0) return o.conditions().containsKey("coverageNote") ? "확인된 집계의 순매출은 0원입니다." + today(o) : period(o) + where + "에는 집계된 매출이 없습니다.";
        StringBuilder b = new StringBuilder(period(o) + where + " 순매출은 " + Ko.won(s.get("netSales")) + ", 결제된 주문은 " + Ko.n(s.get("orderCnt")) + "건입니다.");
        if (Ko.num(s.get("canceled")) > 0) b.append(" 이 기간의 취소·환불은 ").append(Ko.won(s.get("canceled"))).append("입니다.");
        if (s.get("netSalesDiff") instanceof Number d) {
            long n = Ko.num(d);
            b.append(n == 0 ? " 앞 기간과 순매출이 같습니다." : " 앞 기간보다 순매출이 " + Ko.won(Math.abs(n)) + (s.get("netSalesDiffRt") == null ? "" : "(" + s.get("netSalesDiffRt").toString().replace("-", "") + "%)") + (n > 0 ? " 많습니다." : " 적습니다."));
            // 결제 금액의 차이 = 주문 수의 몫 + 주문당 금액의 몫. 순매출만 말하면 덜 팔았는데 더 판 것으로 읽힌다
            if (s.get("orderPart") instanceof Number && s.get("perOrderPart") instanceof Number && s.get("cancelPart") instanceof Number) {
                long sold = Ko.num(s.get("orderPart")) + Ko.num(s.get("perOrderPart")), refund = -Ko.num(s.get("cancelPart"));
                boolean crossed = n > 0 && sold < 0 || n < 0 && sold > 0;
                if (sold != 0 && refund != 0) b.append(crossed ? " 다만 결제 금액은 " : " 결제 금액은 ").append(Ko.won(Math.abs(sold))).append(sold > 0 ? " 많고" : " 적고").append(", 취소·환불은 ").append(Ko.won(Math.abs(refund))).append(refund > 0 ? " 많습니다." : " 적습니다.");
                if (crossed) b.append(n > 0 ? " 더 팔아서가 아니라 취소·환불이 줄어서 순매출이 많습니다." : " 덜 팔아서가 아니라 취소·환불이 늘어서 순매출이 적습니다.");
                String parts = SalesParts.line(o);
                if (parts != null) b.append(" ").append(parts);
            } else b.append(otherWay(s, n));   // 몫이 없는 조회
        }
        if (s.get("bestDate") != null && o.rows().size() > 1) {
            LocalDate d = LocalDate.parse(s.get("bestDate").toString());
            b.append(" 순매출이 가장 높았던 날은 ").append(Ko.period(d, d, day(o))).append("(").append(Ko.won(s.get("bestNetSales"))).append(")입니다.");
        }
        return b.append(today(o)).toString();
    }

    


    private static String otherWay(Map<String, Object> s, long net) {
        if (!(s.get("paidAmt") instanceof Number) || !(s.get("previousPaidAmt") instanceof Number) || !(s.get("previousCanceled") instanceof Number)) return "";
        long before = Ko.num(s.get("previousPaidAmt")), paid = Ko.num(s.get("paidAmt")) - before, back = Ko.num(s.get("canceled")) - Ko.num(s.get("previousCanceled"));
        if (net == 0 || paid == 0 || net > 0 == paid > 0 || Ko.num(s.get("netSales")) - Ko.num(s.get("previousNetSales")) != net) return "";   // 견준 기간이 조회한 기간과 다르면 세 값을 섞지 않는다
        return " 다만 결제 금액은 앞 기간보다 " + Ko.won(Math.abs(paid)) + (before <= 0 ? "" : "(" + java.math.BigDecimal.valueOf(Math.abs(paid)).multiply(java.math.BigDecimal.valueOf(100)).divide(java.math.BigDecimal.valueOf(before), 1, java.math.RoundingMode.HALF_UP).toPlainString() + "%)")
                + (paid > 0 ? " 많고, " : " 적고, ") + "취소·환불이 " + Ko.won(Math.abs(back)) + (back > 0 ? " 많습니다." : " 적습니다.");
    }

    /** 오늘이 든 기간의 합계는 아직 늘어난다 */
    private static String today(Outcome o) {
        LocalDate[] p = Periods.read(o);
        return p == null || o.asOf() == null || p[1].isBefore(o.asOf().toLocalDate()) ? "" : " 오늘은 아직 끝나지 않아 " + CLOCK.format(o.asOf()) + "까지의 값입니다.";
    }

    private static final java.time.format.DateTimeFormatter CLOCK = java.time.format.DateTimeFormatter.ofPattern("H시 m분");

    private static String products(Outcome o, Function<String, Goods> goods) {
        String by = Objects.toString(o.conditions().get("groupBy"), "상품");
        if (o.rows().isEmpty()) return o.conditions().containsKey("coverageNote") ? "확인된 집계에는 상품 판매 행이 없습니다." + today(o) : o.conditions().get("returnNote") != null && Objects.toString(o.conditions().get("sortBy"), "").contains("반품") ? "이 기간의 반품 수량은 알 수 없어 그 순서로 세우지 못했습니다."
                : o.conditions().get("sortBy") != null ? period(o) + "에 " + o.conditions().get("sortBy") + "으로 보일 상품이 없습니다. 팔린 상품이 없다는 뜻은 아닙니다." : period(o) + "에 팔린 상품이 없습니다.";
        Map<String, Object> top = o.rows().stream().min(Comparator.comparingLong(r -> Ko.num(r.get("rank")))).orElseThrow();
        boolean style = top.get("styleNo") != null;
        String who = Objects.toString(top.get("name"), "") + (style ? "(" + top.get("styleNo") + ")" : ""), unit = style ? goods.apply(top.get("styleNo").toString()).unit() : "개";
        String all = style ? "모든 컬러를 더해 " : "";    
        if (o.conditions().get("sortBy") != null) return period(o) + " 판매를 " + o.conditions().get("sortBy") + "으로 세우면 첫째는 " + who + "입니다. " + all + Ko.n(top.get("soldQty")) + unit + ", " + Ko.won(top.get("salesAmt")) + "어치가 팔렸습니다." + today(o);   // 판매 금액의 순위가 아니다
        if (o.conditions().get("styleNo") != null) return period(o) + "에 " + who + "의 판매는 " + all + Ko.n(top.get("soldQty")) + unit + ", " + Ko.won(top.get("salesAmt")) + "입니다." + today(o);
        String of = o.conditions().get("category") == null ? "" : " " + o.conditions().get("category") + "에서";
        return period(o) + of + " 판매 금액이 가장 큰 " + Ko.topic(by) + " " + who + "입니다. " + all + Ko.n(top.get("soldQty")) + unit + ", " + Ko.won(top.get("salesAmt")) + "어치가 팔렸습니다."
                + (o.totalCnt() > 1 && !o.summary().isEmpty() ? " 팔린 " + Ko.topic(by) + " 모두 " + Ko.n(o.totalCnt()) + "개입니다." : "") + today(o);
    }

    private static String todo(Outcome o) {
        List<Map<String, Object>> left = o.rows().stream().filter(r -> Ko.num(r.get("count")) > 0).sorted(Comparator.comparingLong(r -> r.get("order") == null ? Long.MAX_VALUE : Ko.num(r.get("order")))).toList();
        String unread = o.summary().get("unread") == null ? "" : " 이번에 읽지 못한 항목: " + o.summary().get("unread") + ". 건수는 모릅니다.";   // 0건으로 들리지 않게
        if (left.isEmpty()) return "조회한 할 일 " + o.rows().size() + "가지에 남은 건이 없습니다." + unread;
        Map<String, Object> first = left.getFirst();
        return "오늘 처리할 일이 남은 항목은 " + left.size() + "가지입니다. 가장 먼저 볼 것은 " + first.get("code") + " " + Ko.n(first.get("count")) + "건입니다." + unread;
    }

    private static String deadlines(Outcome o) {
        long over = Ko.num(o.summary().get("overdueCnt")), today = Ko.num(o.summary().get("dueTodayCnt"));
        Object reason = o.conditions().get("reason");
        if (reason != null && !reason.equals("전체"))   // 까닭을 좁혀 물었다: 그 까닭의 수와 까닭과 상관없는 전체를 섞지 않는다 (HX-38)
            return "공급 기한이 지났거나 다가온 주문 상품 가운데 출고가 막힌 까닭이 '" + reason + "'인 것은 " + (o.totalCnt() == 0 ? "없습니다." : Ko.n(o.totalCnt()) + "건입니다.") + " 까닭과 상관없이 기한이 지난 것은 모두 " + Ko.n(over) + "건, 오늘까지인 것은 " + Ko.n(today) + "건입니다.";
        if (over == 0 && today == 0) return o.totalCnt() == 0 ? "공급 기한이 지났거나 다가온 주문 상품이 없습니다." : "공급 기한이 지난 주문 상품은 없고, 기한이 다가온 것이 " + Ko.n(o.totalCnt()) + "건 있습니다.";
        return over == 0 ? "공급 기한이 오늘인 주문 상품이 " + Ko.n(today) + "건 있습니다. 기한이 지난 것은 없습니다." : "공급 기한이 지난 주문 상품이 " + Ko.n(over) + "건" + (today == 0 ? " 있습니다." : ", 오늘까지인 것이 " + Ko.n(today) + "건 있습니다.");
    }

    private static String stalls(Outcome o) {
        Map<String, Object> r = o.rows().getFirst();
        List<String> l = new ArrayList<>();
        if (Ko.num(r.get("cancelStalled")) > 0) l.add("취소 확인이 늦어진 출고 " + Ko.n(r.get("cancelStalled")) + "건");
        if (Ko.num(r.get("dispatchStalled")) > 0) l.add("출발을 기다리며 멈춘 출고 " + Ko.n(r.get("dispatchStalled")) + "건");
        if (Ko.num(r.get("cutoffMissed")) > 0) l.add("당일 출고 마감까지 작업 지시를 하지 않은 주문 " + Ko.n(r.get("cutoffMissed")) + "건");
        return l.isEmpty() ? where(o) + "멈춘 출고가 없습니다." : where(o) + String.join(", ", l) + "이 있습니다.";
    }

    private static String where(Outcome o) { return o.warehouses() == null || o.warehouses().all() ? "" : "담당 창고에 "; }

    private static String holds(Outcome o) {
        if (o.rows().isEmpty() || Ko.num(o.summary().get("total")) == 0) return "보류 중인 주문이 없습니다.";
        Map<String, Object> top = o.rows().stream().max(Comparator.comparingLong(r -> Ko.num(r.get("count")))).orElseThrow();
        List<String> most = o.rows().stream().filter(r -> Ko.num(r.get("count")) == Ko.num(top.get("count"))).map(r -> "'" + r.get("reason") + "'").toList();
        String why = o.rows().size() == 1 ? " 사유는 모두 " + most.getFirst() + "입니다." : most.size() > 1 ? " 사유별로는 " + String.join(", ", most) + (most.size() == 2 ? " 둘 다 " : " 모두 ") + Ko.n(top.get("count")) + "건씩입니다."
                : " 사유로는 " + most.getFirst() + (Ko.last(top.get("reason").toString()) ? "이 " : "가 ") + Ko.n(top.get("count")) + "건으로 가장 많습니다.";
        return "보류 중인 주문은 " + Ko.n(o.summary().get("total")) + "건입니다." + why;
    }

    private static String payments(Outcome o) {
        Map<String, Object> s = o.summary();
        List<String> l = new ArrayList<>();
        if (Ko.num(s.get("paymentCnt")) > 0) l.add("결제 " + Ko.n(s.get("paymentCnt")) + "건(" + Ko.won(s.get("paymentAmt")) + ")");
        if (Ko.num(s.get("refundCnt")) > 0) l.add("환불 " + Ko.n(s.get("refundCnt")) + "건(" + Ko.won(s.get("refundAmt")) + ")");
        Object kind = o.conditions().get("kind");
        boolean one = "결제".equals(kind) || "환불".equals(kind);   // 한 가지만 물었으면 다른 것은 0건이 아니라 조회하지 않은 것이다 (HX-38)
        return (l.isEmpty() ? "사람이 확인해야 할 " + (one ? kind + (kind.equals("결제") ? "가" : "이") : "결제나 환불이") + " 없습니다." : "사람이 확인해야 할 " + String.join(", ", l) + "이 있습니다.")
                + (one ? (kind.equals("결제") ? " 환불은" : " 결제는") + " 이번에 조회하지 않았습니다." : "") + (o.conditions().get("note") == null ? "" : " 종류마다 정해진 수까지만 읽어 더 있을 수 있습니다.");
    }

    private static String stock(Outcome o, Function<String, Goods> goods) {
        boolean soldOut = o.args() != null && "Y".equals(o.args().get("soldOut"));
        String scope = o.warehouses() == null || o.warehouses().all() ? "" : "담당 창고 기준으로 ";
        if (o.rows().isEmpty()) return scope + (soldOut ? "품절된 옵션이 없습니다." : "조회한 조건의 재고 자료가 없습니다.");
        List<Object> styles = o.rows().stream().map(r -> r.get("styleNo")).filter(Objects::nonNull).distinct().toList();
        if (soldOut) return scope + "창고마다 따로 세면 팔다가 재고가 떨어진 옵션은 " + Ko.n(o.totalCnt()) + "건입니다.";
         
        if (o.truncated() && styles.size() == 1 && styles.getFirst().equals(o.conditions().get("styleNo"))) return scope + Objects.toString(o.rows().getFirst().get("styleNm"), "이 상품") + "(" + styles.getFirst() + ") 한 상품의 주문 가능 재고는 모든 옵션을 더해 "
                + Ko.n(o.summary().get("orderableQty")) + goods.apply(styles.getFirst().toString()).unit() + "입니다. 창고별 옵션 " + Ko.n(o.totalCnt()) + "건을 더한 값입니다.";
        if (styles.size() != 1 || o.truncated()) return scope + "재고를 창고별 옵션으로 " + Ko.n(o.totalCnt()) + "건 조회했습니다. 주문 가능 재고를 모두 더하면 " + Ko.n(o.summary().get("orderableQty")) + "개입니다.";
        Map<String, Long> options = new LinkedHashMap<>();
        for (Map<String, Object> r : o.rows()) options.merge((Objects.toString(r.get("color"), "") + " / " + Objects.toString(r.get("size"), "")).replaceAll("^ / | / $", ""), Ko.num(r.get("orderableQty")), Long::sum);
        String no = styles.getFirst().toString(), unit = goods.apply(no).unit(), nm = Objects.toString(o.rows().getFirst().get("styleNm"), no);
        Map.Entry<String, Long> least = options.entrySet().stream().min(Map.Entry.comparingByValue()).orElseThrow();
        long all = options.values().stream().mapToLong(Long::longValue).sum();
        return scope + nm + "(" + no + ")의 주문 가능 재고는 모든 옵션을 더해 " + Ko.n(all) + unit + "입니다." + (options.size() == 1 ? "" : least.getValue() == 0 ? " 옵션 " + options.size() + "개 가운데 " + options.values().stream().filter(v -> v == 0).count() + "개는 남은 것이 없습니다."
                : " 가장 적은 옵션은 " + least.getKey() + "로 " + Ko.n(least.getValue()) + unit + " 남아 있습니다.");
    }
}
