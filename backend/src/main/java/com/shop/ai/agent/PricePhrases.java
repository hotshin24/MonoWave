package com.shop.ai.agent;

import com.shop.ai.answer.AiPhrases;
import com.shop.ai.tool.AiToolGate.Outcome;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * 가격 결재 도우미의 문장표 (켜기-가격 A). 모델은 항목만 고르고 문장은 조회한 값으로 여기서 쓴다.
 * 승인과 반려를 권하는 항목이 없다. 요청의 제목처럼 사람이 적은 글은 옮기지 않는다. 볼 권한이 없는 값은 "없음"이나 0이 아니라 권한이 없다고 쓴다.
 */
final class PricePhrases implements AiPhrases {

    private static final int LINES = 5;
    private static final String ASK = "어느 상품이나 요청을 말씀하시는지 알려 주세요. 품번이나 가격 변경 요청 번호(PCR-로 시작)를 적어 주시면 찾아보겠습니다.";
    private static final List<Item> ITEMS = List.of(
            new Item("REQUEST_LIST", "가격 변경 요청 목록", "요청의 목록, 건수, 결재를 기다리는 요청을 물을 때. 목록 가운데 질문에 맞는 요청만 말하려면 요청마다 하나씩 고르고 row에 줄 번호. price_requests의 결과", true),
            new Item("REVIEWED", "여러 요청의 확인할 점", "여러 요청 가운데 살필 것, 문제가 될 만한 것, 먼저 볼 것을 물을 때. 질문에 맞는 요청만 말하려면 row에 줄 번호. price_requests_review의 결과", true),
            new Item("STATUS", "요청의 상태", "요청 하나가 지금 어떤 상태인지, 결재할 것이 남았는지 물을 때. 요청 하나를 물으면 늘 고른다. price_request의 결과", true),
            new Item("CHANGE", "바뀌는 가격과 기간", "무엇이 언제부터 얼마로 바뀌는지 물을 때. 요청 하나를 정리해 달라고 하면 늘 고른다. price_request의 결과", true),
            new Item("APPROVAL_BASIS", "결재가 필요한 까닭", "왜 결재가 필요한지, 할인율과 한도를 물을 때. price_request의 결과", true),
            new Item("RETURN", "돌아오는 가격과 때", "언제 얼마로 돌아오는지, 끝나는 때를 물을 때. price_request의 결과", true),
            new Item("REASON", "요청한 사유와 때", "왜, 언제 요청했는지 물을 때. price_request의 결과", true),
            new Item("COMPARE_RATES", "할인율 견주기", "여러 요청 가운데 할인율이 더 낮거나 높은 것을 물을 때. price_requests의 결과면 견줄 요청의 REQUEST_LIST도 함께 고른다", true),
            new Item("OVER_LIMIT", "허용 한도를 넘었는지", "요청의 할인율이 그 상품에 허용된 한도를 넘었는지 물을 때. 요청이 여럿이면 하나씩 읽은 뒤 고른다. price_request의 결과", true),
            new Item("OVERLAP", "겹치는 기간", "두 요청의 기간이 겹치는지, 언제 겹치는지 물을 때. price_request의 결과", true),
            new Item("NOW_PRICES", "지금 가격", "상품이 지금 얼마인지, 컬러마다 다른지, 지금 가격이 언제까지인지 물을 때. style_prices의 결과", true),
            new Item("OTHER_PLANNED", "다른 예약", "같은 상품에 다른 가격 예약이 있는지 물을 때. price_request나 style_prices의 결과", true),
            new Item("PAST_PRICES", "지난 가격", "상품의 끝난 가격을 물을 때. style_prices의 결과", true),
            new Item("STOCK", "재고", "재고를 물을 때. 볼 권한이 없어도 고른다. style_facts의 결과", true),
            new Item("SOLD", "판매량", "얼마나 팔렸는지 물을 때. 볼 권한이 없어도 고른다. style_facts의 결과", true),
            new Item("NOW_ALSO", "지금 가격", "Public demo assistant. Use only the supplied example data. Keep the documented JSON response schema and permitted tools. If evidence is missing, say it is unknown.", true),
            new Item("ASK_TARGET", "되묻기", "어느 상품이나 요청을 말하는지 알 수 없어 물어봐야 할 때. 품번도 요청 번호도 없이 '그 코트', '그거'라고만 했고 앞의 대화에도 없을 때", false),
            new Item("HUMAN_DECIDES", "결정", "승인이나 반려를 해도 되는지, 어느 쪽이 나은지 물을 때", false),
            new Item("NO_DATA", "답할 수 없음", "이 도구들로 알 수 없는 것을 물을 때. 매출 예측, 할인의 효과, 법에 맞는지 등", false));

    @Override public List<Item> items() { return ITEMS; }

    @Override public String write(Pick p, Outcome o) {
        return switch (p.item()) {
            case "HUMAN_DECIDES" -> HUMAN;
            case "COMPARE_RATES" -> (is(o, "price_requests") || is(o, "price_requests_review")) && !o.rows().isEmpty() || request(o) ? "" : null;   // 둘을 함께 봐야 해서 together가 말한다
            case "OVERLAP", "OVER_LIMIT" -> request(o) ? "" : null;
            case "ASK_TARGET" -> ASK;
            case "NO_DATA" -> "이 도우미가 읽는 자료로는 답할 수 없는 부분이 있습니다. 매출 예측, 할인의 효과, 법에 맞는지는 다루지 않습니다.";
            case "REQUEST_LIST" -> is(o, "price_requests") ? p.row() == null ? list(o) : listed(o.rows().get(p.row())) + "." : null;
            case "REVIEWED" -> is(o, "price_requests_review") ? p.row() == null ? reviewed(o) : checked(o.rows().get(p.row())) : null;
            case "STATUS" -> request(o) ? status(o.summary()) : null;
            case "CHANGE" -> request(o) ? lines(p, o, PricePhrases::change) : null;
            case "APPROVAL_BASIS" -> request(o) ? basis(p, o) : null;
            case "RETURN" -> request(o) ? lines(p, o, PricePhrases::back) : null;
            case "REASON" -> request(o) ? reason(p, o) : null;
            case "OTHER_PLANNED" -> request(o) ? others(p, o) : prices(o) ? planned(o) : null;
            case "NOW_PRICES", "NOW_ALSO" -> prices(o) ? now(o) : null;
            case "PAST_PRICES" -> prices(o) ? past(o) : null;
            case "STOCK" -> facts(o) ? stock(o) : null;
            case "SOLD" -> facts(o) ? sold(o) : null;
            default -> null;
        };
    }

    /** 읽은 요청의 상태는 모델이 고르지 않아도 늘 보인다: 이미 끝난 요청을 아직 결재할 것으로 읽지 않게. 상품의 가격만 읽었으면 지금 가격을 고른 것 뒤에 늘 보인다: "예약이 없습니다"만 남아 물은 것에 답하지 않은 일이 있었다 (실제 답) */
    @Override public List<Pick> along(List<Pick> picks, Map<String, Outcome> evidence) {
        boolean asked = evidence.values().stream().anyMatch(o -> request(o) || is(o, "price_requests_review"));   // 요청을 물은 것이면 지금 가격은 곁가지다
        return evidence.entrySet().stream().filter(e -> request(e.getValue()) || !asked && prices(e.getValue())).map(e -> new Pick(request(e.getValue()) ? "STATUS" : "NOW_ALSO", null, e.getKey())).toList();
    }

    /** 아무것도 찾아보지 않았으면 자료가 없는 것이 아니라 무엇을 볼지 모르는 것이다 */
    @Override public String nothing(boolean looked) { return looked ? CANNOT : ASK; }

    @Override public Both together(List<Pick> picks, Map<String, Outcome> evidence) {
        List<String> rates = new ArrayList<>(), times = new ArrayList<>(), first = new ArrayList<>(), last = new ArrayList<>();
        List<Outcome> read = evidence.values().stream().filter(PricePhrases::request).toList();
        if (picked(picks, "COMPARE_RATES") || picked(picks, "APPROVAL_BASIS")) rates.add(compared(read.stream().map(Outcome::summary).distinct().toList(), false));
        evidence.forEach((ref, o) -> {
            if (!is(o, "price_requests") && !is(o, "price_requests_review")) return;
            List<Pick> mine = picks.stream().filter(p -> ref.equals(p.ref()) && List.of("REQUEST_LIST", "REVIEWED", "COMPARE_RATES").contains(p.item())).toList();
            List<Map<String, Object>> rows = mine.stream().filter(p -> p.row() != null).map(p -> o.rows().get(p.row())).distinct().toList();
            if (rows.size() > 1) rates.add(compared(rows, rows.size() == o.rows().size() && !o.truncated()));
            else if (!o.truncated() && mine.stream().anyMatch(p -> p.row() == null)) rates.add(compared(o.rows(), true));
        });
        for (int i = 0; i < read.size(); i++) for (int j = i + 1; j < read.size(); j++) times.addAll(overlaps(read.get(i), read.get(j)));
        rates.removeIf(Objects::isNull);
        if (rates.isEmpty() && picked(picks, "COMPARE_RATES")) rates.add("요청을 다 읽지 못했거나 할인율이 없는 요청이 있어 견주지 못했습니다.");
        if (times.isEmpty() && picked(picks, "OVERLAP")) times.add("읽은 요청에서 같은 상품의 기간을 견줄 수 있는 판매가를 찾지 못했습니다.");
        if (picked(picks, "OVER_LIMIT") || read.size() > 1 && picked(picks, "APPROVAL_BASIS")) (picked(picks, "OVER_LIMIT") ? first : last).add(limits(read) + left(read, evidence));
        (picked(picks, "COMPARE_RATES") ? first : last).addAll(rates);
        (picked(picks, "OVERLAP") ? first : last).addAll(times);
        return new Both(first.stream().distinct().toList(), last.stream().distinct().toList());
    }

    /**
     * 읽은 요청의 상품마다 할인율과 그 상품에 허용된 한도를 견준다. 결재 없이 할 수 있는 기준(limitRt)이나 특별 할인 결재 대상과는 다른 값이다.
     * 넘긴 것이 하나라도 있으면 그것을 말하고, 다 읽지 못했거나 한도가 없는 줄이 있으면 넘긴 것이 없다고 하지 않는다
     */
    private static String limits(List<Outcome> read) {
        List<String> over = new ArrayList<>(), within = new ArrayList<>();
        boolean all = true;
        for (Outcome o : read) {
            all &= !o.truncated() && !o.rows().isEmpty();
            for (Map<String, Object> r : o.rows()) {
                if (r.get("styleLimitRt") == null || r.get("styleMaxDiscountRt") == null) {
                    all = false;
                    continue;
                }
                BigDecimal max = new BigDecimal(r.get("styleMaxDiscountRt").toString()), limit = new BigDecimal(r.get("styleLimitRt").toString());
                String s = o.summary().get("requestNo") + " " + r.get("styleNo") + " " + rate(max) + "(허용 한도 " + rate(limit) + ")";
                List<String> to = max.compareTo(limit) > 0 ? over : within;
                if (!to.contains(s)) to.add(s);
            }
        }
        String what = "읽은 요청 " + read.stream().map(o -> o.summary().get("requestNo")).distinct().count() + "건 가운데 상품에 허용된 할인 한도를 넘긴 ";
        if (!over.isEmpty()) return what + "것이 있습니다: " + some(over) + ".";
        return all ? what + "것은 없습니다: " + some(within) + "." : what + "것을 찾지 못했습니다. 다 읽지 못했거나 한도를 알 수 없는 줄이 있어, 없다는 뜻은 아닙니다.";
    }

    /** 목록에 더 있는데 일부만 하나씩 읽었으면 그것을 밝힌다: 읽은 것에 없다는 말이 전체의 답으로 읽히지 않게 */
    private static String left(List<Outcome> read, Map<String, Outcome> evidence) {
        List<Object> on = read.stream().map(o -> o.summary().get("requestNo")).toList();
        return evidence.values().stream().filter(o -> is(o, "price_requests") || is(o, "price_requests_review")).findFirst().map(o -> {
            long hit = o.rows().stream().map(r -> r.get("requestNo")).filter(on::contains).distinct().count();
            return o.totalCnt() > hit ? " 목록의 " + o.totalCnt() + "건 가운데 " + hit + "건만 확인했습니다." : "";
        }).orElse("");
    }

    private static String some(List<String> l) { return String.join(", ", l.subList(0, Math.min(LINES, l.size()))) + (l.size() > LINES ? " 외 " + (l.size() - LINES) + "개" : ""); }

    private static boolean picked(List<Pick> picks, String item) { return picks.stream().anyMatch(p -> p.item().equals(item)); }

    /**
     * 여러 요청의 최대 할인율을 견준다. 하나라도 값이 없으면 말하지 않는다
     * @param all 조건에 맞는 요청을 모두 견주는지. 일부면 가장 낮다는 말이 틀릴 수 있어 견준 범위를 밝힌다
     */
    private static String compared(List<Map<String, Object>> rows, boolean all) {
        if (rows.size() < 2 || rows.stream().anyMatch(r -> r.get("maxDiscountRt") == null)) return null;
        List<BigDecimal> rates = rows.stream().map(PricePhrases::max).toList();
        BigDecimal low = rates.stream().min(BigDecimal::compareTo).orElseThrow(), high = rates.stream().max(BigDecimal::compareTo).orElseThrow();
        String where = all || rows.size() == 2 ? "" : "여기 적은 요청 " + rows.size() + "건 가운데 ";
        if (low.compareTo(high) == 0) return where + (rows.size() == 2 ? named(rows, low) + "의 최대 할인율은 같습니다." : "최대 할인율은 모두 " + rate(low) + "로 같습니다.");
        return rows.size() == 2 ? "최대 할인율은 " + named(rows, low) + "가 " + named(rows, high) + "보다 낮습니다." : where + "최대 할인율이 가장 낮은 요청은 " + named(rows, low) + ", 가장 높은 요청은 " + named(rows, high) + "입니다.";
    }

    private static BigDecimal max(Map<String, Object> r) { return new BigDecimal(r.get("maxDiscountRt").toString()); }

    private static String named(List<Map<String, Object>> rows, BigDecimal v) { return String.join(", ", rows.stream().filter(r -> max(r).compareTo(v) == 0).map(r -> r.get("requestNo").toString()).toList()) + "(" + rate(v) + ")"; }

    /** 읽은 두 요청의 판매가가 같은 상품에서 겹치는 때. 끝나는 때는 그 시각을 넣지 않는다. 서로 다른 컬러처럼 겹칠 수 없는 줄은 견주지 않고, 다 읽지 못했으면 겹치지 않는다고 하지 않는다 */
    private static List<String> overlaps(Outcome a, Outcome b) {
        String x = a.summary().get("requestNo").toString(), y = b.summary().get("requestNo").toString();
        if (x.equals(y)) return List.of();
        List<String> l = new ArrayList<>();
        boolean near = false;
        for (Map<String, Object> r : running(a)) for (Map<String, Object> q : running(b)) {
            if (!Objects.equals(r.get("styleNo"), q.get("styleNo")) || !whole(r) && !whole(q) && !Objects.equals(r.get("target"), q.get("target"))) continue;
            boolean same = Objects.equals(r.get("target"), q.get("target"));
            if (same && (open(r) || open(q))) {   // 끝나는 때 없이 쓰이는 값은 새 값이 시작하면 물러난다. 둘이 함께 쓰이는 것처럼 겹친다고 하지 않는다
                Map<String, Object> next = open(r) ? q : r;
                if (!open(next) && "예약".equals(next.get("state"))) l.add(r.get("styleNo") + " " + target(next) + ": " + (open(r) ? x : y) + "의 가격은 끝나는 때 없이 적용 중이고, " + at(next.get("startAt")) + "부터는 " + (waiting((open(r) ? b : a).summary()) ? "승인되면 " : "") + (open(r) ? y : x) + "의 가격으로 팔립니다.");
                continue;
            }
            near = true;
            LocalDateTime from = later(time(r, "startAt"), time(q, "startAt")), one = time(r, "endAt"), two = time(q, "endAt"), to = one == null ? two : two == null || one.isBefore(two) ? one : two;
            if (to != null && !from.isBefore(to)) continue;
            l.add(x + "(" + target(r) + ")와 " + y + "(" + target(q) + ")는 " + r.get("styleNo") + "에서 " + at(from) + "부터 " + (to == null ? "겹치고, 끝나는 때가 없습니다." : at(to) + " 전까지 겹칩니다.")
                    + (same ? "" : " 겹치는 동안 그 컬러는 컬러 가격으로 팔립니다."));
        }
        if (!l.isEmpty() && (waiting(a.summary()) || waiting(b.summary()))) l.add("결재를 기다리는 요청의 가격은 승인되어야 적용됩니다.");
        if (l.isEmpty() && near && !a.truncated() && !b.truncated()) l.add(x + "와 " + y + "의 판매가 기간은 겹치지 않습니다.");
        return cut(l);
    }

    /** 끝나는 때 없이 지금 쓰이는 값 */
    private static boolean open(Map<String, Object> r) { return "적용 중".equals(r.get("state")) && r.get("endAt") == null; }

    /** 앞으로 적용되거나 적용 중인 판매가의 줄. 철회, 반려, 기한이 지난 요청은 적용되지 않는다 */
    private static List<Map<String, Object>> running(Outcome o) {
        if (yes(o.summary(), "withdrawn") || List.of("반려", "결재 기한 경과").contains(Objects.toString(o.summary().get("approvalStatus"), ""))) return List.of();
        return o.rows().stream().filter(r -> "판매가".equals(r.get("type")) && r.get("startAt") != null && List.of("예약", "적용 중").contains(Objects.toString(r.get("state"), ""))).toList();
    }

    private static LocalDateTime time(Map<String, Object> r, String key) { return r.get(key) == null ? null : LocalDateTime.parse(r.get(key).toString()); }

    private static LocalDateTime later(LocalDateTime a, LocalDateTime b) { return a.isAfter(b) ? a : b; }

    /** 요청 하나를 읽었으면 서버의 규칙이 고른 점을 늘 보인다. 걸린 것이 없어도 문제가 없다는 뜻이 아님을 밝힌다 */
    @Override public List<String> checkPoints(Map<String, Outcome> evidence) {
        List<Outcome> read = evidence.values().stream().filter(PricePhrases::request).toList();
        List<String> l = new ArrayList<>();
        for (Outcome o : read) {
            String who = read.stream().map(x -> x.summary().get("requestNo")).distinct().count() > 1 ? o.summary().get("requestNo") + ": " : "";
            List<String> checks = o.summary().get("checks") instanceof List<?> c ? c.stream().map(Object::toString).toList() : List.of();
            if (checks.isEmpty()) l.add(who + "정해 둔 확인할 점에 걸린 것이 없습니다. 문제가 없다는 뜻은 아닙니다");
            checks.forEach(c -> l.add(who + c));
            if (o.truncated()) l.add(who + "줄이 많아 앞의 " + o.rows().size() + "줄만 읽고 확인했습니다");
        }
        return l.stream().distinct().toList();
    }

    // ---------------------------------------------------------------- 요청 하나

    /** 지금 결재할 것이 남은 요청인지 */
    private static boolean waiting(Map<String, Object> s) { return !yes(s, "withdrawn") && "결재 대기".equals(s.get("approvalStatus")); }

    private static String status(Map<String, Object> s) {
        String head = "요청 " + s.get("requestNo") + ": ";
        if (yes(s, "withdrawn")) return head + "철회한 요청이라 결재할 것이 없습니다.";
        if (!yes(s, "approvalRequired")) return head + "결재가 필요 없는 요청입니다.";
        if (waiting(s)) return head + "결재를 기다리고 있습니다.";
        return head + "결재 상태는 \"" + s.get("approvalStatus") + "\"입니다" + (s.get("decidedAt") == null ? "" : " (" + at(s.get("decidedAt")) + ")") + ". 지금 결재할 것이 없습니다.";
    }

    private static String change(Map<String, Object> r) {
        String head = head(r);
        if ("종료 바꾸기".equals(r.get("type"))) return head + "특가가 끝나는 때를 " + (r.get("beforeEndAt") == null ? "정하지 않은 것" : at(r.get("beforeEndAt"))) + "에서 " + at(r.get("endAt")) + "로 바꿉니다" + state(r) + ".";
        if (List.of("적용 중", "끝남").contains(Objects.toString(r.get("state"), "")))   // 지금 가격이 이미 새 가격이라 "25,000원에서 25,000원으로"가 된다
            return head + r.get("type") + " " + won(r.get("newPrice")) + "이 " + ("끝남".equals(r.get("state")) ? "적용되었다가 끝났습니다. " : "이미 적용되었습니다 (적용 중). ") + at(r.get("startAt")) + "부터" + (r.get("endAt") == null ? "이고 끝나는 때는 없습니다." : " " + at(r.get("endAt")) + "까지입니다.")
                    + (r.get("discountRt") == null ? "" : " 정가 대비 " + rate(r.get("discountRt")) + " 할인입니다.") + " 바꾸기 전의 가격은 이 자료에 없습니다.";
        String price = r.get("currentPrice") == null ? won(r.get("newPrice")) + "으로 정합니다. 지금 가격은 찾지 못했습니다" : won(r.get("currentPrice")) + "에서 " + won(r.get("newPrice")) + "으로 바뀝니다";
        return head + r.get("type") + (last(r.get("type")) ? "이 " : "가 ") + price + state(r) + ". " + at(r.get("startAt")) + "부터" + (r.get("endAt") == null ? "이고 끝나는 때는 없습니다." : " " + at(r.get("endAt")) + "까지입니다.")
                + (r.get("discountRt") == null ? "" : " 정가 대비 " + rate(r.get("discountRt")) + " 할인입니다.");
    }

    /** 받침으로 끝나는 말인지 */
    private static boolean last(Object word) { char c = word.toString().charAt(word.toString().length() - 1); return c >= '가' && c <= '힣' && (c - '가') % 28 != 0; }

    private static String back(Map<String, Object> r) {
        if (!"판매가".equals(r.get("type"))) return null;
        String head = head(r);
        if (r.get("endAt") == null) return head + "끝나는 때가 없어 저절로 돌아오지 않습니다" + state(r) + ".";
        if (r.get("returnPrice") == null) return head + at(r.get("endAt")) + "에 끝나는데 돌아올 가격을 찾지 못했습니다" + state(r) + ".";
        return head + at(r.get("returnAt")) + "에 " + won(r.get("returnPrice")) + "으로 돌아옵니다" + state(r) + ".";
    }

    /** 저장된 결재 대상 표시와 실제 적용 한도를 구별한다. 가격 허용·결재 규칙은 바꾸지 않는다 */
    private static String basis(Pick p, Outcome o) {
        Map<String, Object> s = o.summary();
        List<String> l = new ArrayList<>();
        l.add(yes(s, "approvalRequired") ? (waiting(s) ? "결재가 필요한 요청입니다. 상품 " : "결재가 필요했던 요청입니다. 상품 ") + s.get("styleCnt") + "개" + (s.get("maxDiscountRt") == null ? "" : ", 가장 큰 할인율 " + rate(s.get("maxDiscountRt")))
                + (num(s.get("overLimitStyleCnt")) > 0 ? ", 특별 할인 결재 대상 상품 " + s.get("overLimitStyleCnt") + "개" : "") + "입니다." : "결재가 필요 없는 요청입니다.");
        List<String> each = rows(p, o).stream().filter(r -> r.get("styleLimitRt") != null).map(r -> r.get("styleNo") + ": 요청의 최대 할인율 " + rate(r.get("styleMaxDiscountRt")) + ", 한도 " + rate(r.get("styleLimitRt"))
                + ("예".equals(r.get("overLimit"))
                        ? new BigDecimal(r.get("styleMaxDiscountRt").toString()).compareTo(new BigDecimal(r.get("styleLimitRt").toString())) > 0
                            ? "로 한도를 넘습니다." : "로 한도 안이며 특별 할인 결재 대상입니다."
                        : "로 한도 안입니다.")).distinct().toList();
        l.addAll(cut(each));
        return String.join("\n", l);
    }

    private static String reason(Pick p, Outcome o) {
        List<String> why = rows(p, o).stream().map(r -> r.get("reason")).filter(Objects::nonNull).map(Object::toString).distinct().toList();
        Object when = o.summary().get("requestedAt");
        return why.isEmpty() && when == null ? null : (when == null ? "" : "요청한 때는 " + at(when) + "입니다. ") + (why.isEmpty() ? "정해 둔 사유가 없습니다." : "고른 사유는 " + String.join(", ", why) + "입니다.");
    }

    private static String others(Pick p, Outcome o) {
        List<String> l = rows(p, o).stream().filter(r -> num(r.get("otherPlannedCnt")) > 0).map(r -> head(r) + "다른 요청의 예약이 " + r.get("otherPlannedCnt") + "건 있습니다.").distinct().toList();
        if (!l.isEmpty()) return String.join("\n", cut(l));
        return rows(p, o).isEmpty() ? null : o.truncated() ? "읽은 줄에서는 같은 대상에 다른 요청의 예약을 찾지 못했습니다. 앞의 " + o.rows().size() + "줄만 읽었습니다." : "같은 대상에 다른 요청의 예약이 없습니다.";
    }

    // ---------------------------------------------------------------- 목록, 상품의 가격, 재고와 판매량

    private static String list(Outcome o) {
        Map<String, Object> c = o.conditions();
        String what = ("내가 결재할 것만".equals(c.get("waitingForMe")) ? "내가 결재할 수 있는 " : "") + (c.get("approval") == null || "전체".equals(c.get("approval")) ? "가격 변경 요청" : "\"" + c.get("approval") + "\" 상태의 가격 변경 요청");
        if (o.rows().isEmpty()) return what + "이 없습니다. 철회한 요청은 세지 않았습니다.";
        List<String> l = new ArrayList<>(List.of(what + "이 " + o.totalCnt() + "건입니다. 철회한 요청은 세지 않았습니다."));
        List<String> each = o.rows().stream().map(PricePhrases::listed).toList();
        l.addAll(each.stream().limit(LINES).toList());
        if (o.totalCnt() > LINES && each.size() > LINES) l.add("이 밖에 " + (o.totalCnt() - LINES) + "건이 있습니다.");
        return String.join("\n", l);
    }

    /** 목록의 요청 하나 */
    private static String listed(Map<String, Object> r) {
        return r.get("requestNo") + ": " + r.get("styleNo") + (num(r.get("styleCnt")) > 1 ? " 외 " + (num(r.get("styleCnt")) - 1) + "개" : "") + ", " + r.get("approvalStatus")
                + (r.get("maxDiscountRt") == null ? "" : ", 최대 할인율 " + rate(r.get("maxDiscountRt"))) + (num(r.get("overLimitStyleCnt")) > 0 ? ", 특별 할인 결재 대상 상품 " + r.get("overLimitStyleCnt") + "개" : "")
                + (r.get("requestedAt") == null ? "" : ", " + at(r.get("requestedAt")) + " 요청");
    }

    /** 확인할 점이 있는 요청부터. 규칙에 걸리지 않은 것을 문제없다고 말하지 않고, 읽은 것과 전체를 나누어 말한다 */
    private static String reviewed(Outcome o) {
        Map<String, Object> c = o.conditions();
        String span = (c.get("from") == null ? "" : c.get("from") + "부터 ") + (c.get("to") == null ? "" : c.get("to") + "까지 ") + (c.get("from") == null && c.get("to") == null ? "" : "요청한 ");
        String what = span + ("내가 결재할 것만".equals(c.get("waitingForMe")) ? "내가 결재할 수 있는 " : "") + (c.get("approval") == null || "전체".equals(c.get("approval")) ? "가격 변경 요청" : "\"" + c.get("approval") + "\" 상태의 가격 변경 요청");
        if (o.rows().isEmpty()) return what + "이 없습니다. 철회한 요청은 세지 않았습니다.";
        List<Map<String, Object>> found = o.rows().stream().filter(r -> !checks(r).isEmpty()).toList();
        List<String> l = new ArrayList<>(List.of(what + " " + o.totalCnt() + "건 가운데 최근 " + o.rows().size() + "건을 점검했습니다. " + (found.isEmpty() ? "정해 둔 확인할 점에 걸린 요청은 없습니다. 문제가 없다는 뜻은 아닙니다." : "확인할 점이 있는 요청은 " + found.size() + "건입니다.")));
        found.forEach(r -> l.add(checked(r)));
        return String.join("\n", l);
    }

    /** 점검한 요청 하나 */
    private static String checked(Map<String, Object> r) {
        List<String> on = checks(r);
        return r.get("requestNo") + " (" + r.get("styleNo") + (num(r.get("styleCnt")) > 1 ? " 외 " + (num(r.get("styleCnt")) - 1) + "개" : "") + ", " + r.get("approvalStatus")
                + (r.get("maxDiscountRt") == null ? "" : ", 최대 할인율 " + rate(r.get("maxDiscountRt"))) + "): " + (on.isEmpty() ? "정해 둔 확인할 점에 걸린 것이 없습니다. 문제가 없다는 뜻은 아닙니다" : String.join(". ", on)) + ".";
    }

    private static List<String> checks(Map<String, Object> r) { return r.get("checks") instanceof List<?> c ? c.stream().map(Object::toString).toList() : List.of(); }

    private static String planned(Outcome o) {
        List<Map<String, Object>> on = o.rows().stream().filter(r -> "예약".equals(r.get("state")) && !List.of("반려", "결재 기한 경과").contains(Objects.toString(r.get("approvalStatus"), ""))).toList();
        if (on.isEmpty()) return o.truncated() ? null : no(o) + "아직 시작하지 않은 가격 예약이 없습니다.";
        return String.join("\n", cut(on.stream().map(r -> no(o) + "예약된 " + price(r) + (r.get("requestNo") == null ? "" : ", 요청 " + r.get("requestNo")) + ".").toList()));
    }

    /** 지금 적용 중인 가격을 대상마다. 따로 정한 컬러의 가격이 상품 전체보다 먼저 쓰인다 */
    private static String now(Outcome o) {
        List<Map<String, Object>> on = o.rows().stream().filter(r -> "적용 중".equals(r.get("state"))).toList();
        List<Map<String, Object>> sale = on.stream().filter(r -> "판매가".equals(r.get("type"))).toList();
        List<String> l = new ArrayList<>(), colors = sale.stream().filter(r -> !whole(r)).map(r -> target(r) + " " + won(r.get("amount")) + until(o, r)).toList();
        sale.stream().filter(PricePhrases::whole).forEach(r -> l.add("지금 판매가는 상품 전체 " + won(r.get("amount")) + "입니다" + until(o, r) + "."));
        if (!colors.isEmpty()) l.add("따로 정한 판매가: " + String.join(", ", colors) + "." + (sale.stream().anyMatch(PricePhrases::whole) ? " 나머지 컬러는 상품 전체 가격으로 팔립니다." : ""));
        else if (!l.isEmpty() && !o.truncated()) l.add("컬러마다 따로 정한 판매가는 없습니다.");
        on.stream().filter(r -> !"판매가".equals(r.get("type"))).forEach(r -> l.add(r.get("type") + ": " + target(r) + " " + won(r.get("amount")) + until(o, r) + "."));
        if (sale.isEmpty()) l.addFirst(o.truncated() ? "읽은 줄에서는 지금 적용 중인 판매가를 찾지 못했습니다." : "지금 적용 중인 판매가가 없습니다.");
        if (o.truncated()) l.add("가격 줄이 많아 앞의 " + o.rows().size() + "줄만 읽었습니다.");
        return no(o) + String.join(" ", l);
    }

    private static boolean whole(Map<String, Object> r) { return "상품 전체".equals(r.get("target")); }

    /** 끝나는 때가 지나도 가격 배치가 돌기 전에는 그 값으로 팔린다. 지난 것을 앞으로의 약속처럼 말하지 않는다 */
    private static String until(Outcome o, Map<String, Object> r) {
        if (r.get("endAt") == null) return " (끝나는 때 없음)";
        boolean over = o.asOf() != null && !LocalDateTime.parse(r.get("endAt").toString()).isAfter(o.asOf());
        return over ? " (끝나는 때 " + at(r.get("endAt")) + "이 지났는데 아직 적용 중으로 남아 있음)" : " (" + at(r.get("endAt")) + "까지)";
    }

    private static String past(Outcome o) {
        List<Map<String, Object>> on = o.rows().stream().filter(r -> "끝남".equals(r.get("state"))).toList();
        return on.isEmpty() ? o.truncated() ? null : no(o) + "끝난 가격이 없습니다." : String.join("\n", cut(on.stream().map(r -> no(o) + "지난 " + price(r) + ".").toList()));
    }

    private static String price(Map<String, Object> r) {
        return r.get("type") + " " + target(r) + " " + won(r.get("amount")) + ", " + at(r.get("startAt")) + "부터" + (r.get("endAt") == null ? "" : " " + at(r.get("endAt")) + "까지");
    }

    private static String stock(Outcome o) {
        Object q = o.summary().get("orderableQty");
        return no(o) + (q == null ? "재고는 볼 권한이 없습니다. 재고 조회 권한과 모든 창고의 담당이 있어야 보입니다." : "지금 모든 창고에서 일반 주문을 받을 수 있는 수량은 " + n(q) + "장입니다.");
    }

    private static String sold(Outcome o) {
        Object q = o.summary().get("soldQty");
        if (q == null) return no(o) + "판매량은 볼 권한이 없습니다. 상품 통계 조회 권한이 있어야 보입니다.";
        long lost = num(o.summary().get("unconfirmedDays"));
        return no(o) + o.conditions().get("from") + "부터 " + o.conditions().get("to") + "까지 결제된 수량은 " + n(q) + "장입니다. 취소와 반품은 빼지 않았습니다." + (lost > 0 ? " 집계를 확인하지 못한 날이 " + lost + "일 있어 적게 잡혔을 수 있습니다." : "");
    }

    // ---------------------------------------------------------------- 값 읽기

    private static boolean is(Outcome o, String tool) { return o != null && o.ok() && tool.equals(o.tool()); }

    /** 없는 요청과 볼 수 없는 요청은 똑같이 요약이 비어 있다 */
    private static boolean request(Outcome o) { return is(o, "price_request") && o.summary().get("requestNo") != null; }

    private static boolean prices(Outcome o) { return is(o, "style_prices") && !o.rows().isEmpty(); }

    private static boolean facts(Outcome o) { return is(o, "style_facts") && o.summary().get("styleNo") != null; }

    private static List<Map<String, Object>> rows(Pick p, Outcome o) { return o.rows().stream().filter(r -> p.styleNo() == null || p.styleNo().equals(r.get("styleNo"))).toList(); }

    private static String lines(Pick p, Outcome o, Function<Map<String, Object>, String> each) {
        List<String> l = cut(rows(p, o).stream().map(each).filter(Objects::nonNull).toList());
        return l.isEmpty() ? null : String.join("\n", l) + (o.truncated() ? "\n줄이 많아 앞의 " + o.rows().size() + "줄만 읽었습니다." : "");
    }

    private static List<String> cut(List<String> l) {
        if (l.size() <= LINES) return l;
        List<String> x = new ArrayList<>(l.subList(0, LINES));
        x.add("이 밖에 " + (l.size() - LINES) + "줄이 더 있습니다. 요청이나 상품 화면에서 확인하세요.");
        return x;
    }

    private static String no(Outcome o) { return o.conditions().get("styleNo") + ": "; }

    private static String head(Map<String, Object> r) { return r.get("styleNo") + " " + target(r) + ": "; }

    /** 컬러 이름은 사람이 적은 글이라 이름처럼 생긴 것(영문과 숫자, 짧은 것)만 옮긴다. 종료 바꾸기 줄은 앞에 "컬러"가 없다 */
    private static String target(Map<String, Object> r) {
        String t = Objects.toString(r.get("target"), "");
        if (t.equals("상품 전체") || t.matches("SKU [A-Z0-9-]{1,30}")) return t;
        String c = t.replaceFirst("^컬러 ", "");
        return c.matches("[A-Za-z0-9][A-Za-z0-9 &/'.-]{0,29}") ? "컬러 " + c : "컬러 하나";
    }

    /** 예약이 아니면 그 줄의 상태를 붙인다: 철회하거나 이미 끝난 줄을 앞으로 바뀔 가격으로 읽지 않게 */
    private static String state(Map<String, Object> r) { return r.get("state") == null || List.of("예약", "예정").contains(r.get("state").toString()) ? "" : " (" + r.get("state") + ")"; }

    private static boolean yes(Map<String, Object> m, String key) { return "예".equals(m.get(key)); }

    private static long num(Object v) { return v == null ? 0 : ((Number) v).longValue(); }

    private static String n(Object v) { return String.format("%,d", num(v)); }

    private static String won(Object v) { return n(v) + "원"; }

    private static String rate(Object v) { return new BigDecimal(v.toString()).stripTrailingZeros().toPlainString() + "%"; }

    private static String at(Object v) { String s = Objects.toString(v, "때를 알 수 없음").replace('T', ' '); return s.length() > 16 ? s.substring(0, 16) : s; }
}
