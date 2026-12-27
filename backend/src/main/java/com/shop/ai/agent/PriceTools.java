package com.shop.ai.agent;

import com.shop.ai.agent.ToolKit.Found;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Param;
import com.shop.ai.tool.AiTool.Scope;
import com.shop.common.code.CodeCache;
import com.shop.common.web.BusinessException;
import com.shop.product.service.PriceChangeService;
import com.shop.product.service.StyleAdminService;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static com.shop.ai.agent.ToolKit.at;
import static com.shop.ai.agent.ToolKit.dec;
import static com.shop.ai.agent.ToolKit.name;
import static com.shop.ai.agent.ToolKit.won;
import static com.shop.ai.tool.AiTool.row;

/**
 * 가격 변경 결재 검토(#13)의 도구 (구현 명세 3-1). 요청·결재 화면과 같은 서비스를 읽고 승인·반려는 없다.
 * 특별 할인 결재 여부는 요청이 저장한 근거를 옮기고 다시 판정하지 않는다. 관리자 이름과 사람이 적은 글(요청 제목, 결재 의견, 철회 사유)은 보내지 않는다.
 */
public class PriceTools {

    private static final String MENU = "PRD_PRICE_CHANGE";
    private static final int REQUEST_ROWS = 50, REVIEWED = 10;
    private static final String STATE_NOTE = "정가 대비 할인율이고 소수 첫째 자리까지다.";

    private final PriceChangeService prices;
    private final StyleLookup lookup;
    private final CodeCache codes;
    private final Clock clock;

    public PriceTools(PriceChangeService prices, StyleAdminService styles, CodeCache codes, Clock clock) {
        this.prices = prices;
        this.lookup = new StyleLookup(styles);
        this.codes = codes;
        this.clock = clock;
    }

    public List<AiTool> all() { return List.of(requests(), request(), stylePrices(), reviewed()); }

    private AiTool requests() {
        return ToolKit.tool("price_requests", "가격 변경 요청 목록. 최근 것부터. 철회한 요청은 빼고 준다", List.of(
                        Param.code("approval", "결재 상태", false, Set.of("NOT_REQUIRED", "PENDING", "APPROVED", "REJECTED", "EXPIRED")),
                        ToolKit.yes("waitingForMe", "내가 결재할 수 있는 것만 보려면 Y"), ToolKit.styleNo(false), ToolKit.limit()),
                MENU, Scope.BRAND, true, Set.of("requestNo", "approvalStatus", "styleNo", "styleCnt", "maxDiscountRt", "overLimitStyleCnt", "requestedAt"), ToolKit.MAX_ROWS, c -> {
            var p = prices.list(ToolKit.admin(c), "ACTIVE", c.code("approval"), "Y".equals(c.code("waitingForMe")), null, null, c.code("styleNo"), 1, c.number("limit", ToolKit.MAX_ROWS));
            return new Found(p.items().stream().map(m -> row("requestNo", m.get("requestNo"), "approvalStatus", name(codes, "PRICE_CHANGE_APPROVAL_STATUS", m.get("approvalStatusCd")),
                    "styleNo", m.get("firstStyleNo"), "styleCnt", m.get("targetStyleCnt"), "maxDiscountRt", m.get("maxRequestedDiscountRt"), "overLimitStyleCnt", m.get("overLimitStyleCnt"), "requestedAt", at(m.get("requestedAt")))).toList(),
                    p.totalCnt(), Map.of(), row("approval", c.code("approval") == null ? "전체" : name(codes, "PRICE_CHANGE_APPROVAL_STATUS", c.code("approval")),
                    "waitingForMe", "Y".equals(c.code("waitingForMe")) ? "내가 결재할 것만" : "전체", "styleNo", c.code("styleNo"), "note", "철회한 요청은 빠져 있다. styleNo는 요청의 첫 상품이고 상품 수는 styleCnt다."));
        });
    }

    private AiTool request() {
        return ToolKit.tool("price_request", "가격 변경 요청 하나. 줄마다 지금 가격, 바뀔 가격, 적용 기간, 할인율, 돌아올 가격. summary의 checks는 서버의 규칙이 고른 확인할 점. otherPlannedCnt는 같은 대상에 다른 요청이 예약한 줄 수",
                List.of(Param.no("requestNo", "요청 번호", true, "PCR-[0-9]{8}-[0-9]{3}")), MENU, Scope.BRAND, true,
                Set.of("requestNo", "approvalStatus", "approvalRequired", "requestedAt", "decidedAt", "withdrawn", "styleCnt", "maxDiscountRt", "limitRt", "overLimitStyleCnt",
                        "styleNo", "type", "target", "reason", "state", "currentPrice", "newPrice", "startAt", "endAt", "beforeEndAt", "discountRt", "styleMaxDiscountRt", "styleLimitRt", "overLimit", "returnPrice", "returnAt", "otherPlannedCnt", "checks"),
                REQUEST_ROWS, c -> {
            String no = c.code("requestNo");
            Map<String, Object> cond = row("requestNo", no, "note", STATE_NOTE + " 특별 할인 결재 여부는 요청할 때 저장한 근거다.");
            List<Long> brands;
            try {
                brands = prices.brandsOfRequest(no);
            } catch (BusinessException e) {   // 없는 번호도 남의 번호와 똑같이 0건 (D20). 이 메서드에는 @Transactional이 없어 잡아도 되돌림 표시가 남지 않는다
                return Found.none(cond);
            }
            if (brands.isEmpty() || !brands.stream().allMatch(c.brands()::contains)) return Found.none(cond);
            return read(no, cond, ToolKit.admin(c), new HashMap<>());
        });
    }

    /**
     * 요청 여럿을 한 번에: 요청마다 price_request와 같은 규칙으로 고른 확인할 점. 목록은 요청 화면과 같은 조회라 담당 브랜드의 요청만 나온다.
     * 하나씩 열면 도구를 부를 수 있는 횟수가 모자라 "최근 요청 가운데 살필 것"에 답할 수 없었다
     */
    private AiTool reviewed() {
        return ToolKit.tool("price_requests_review", "가격 변경 요청 여러 개를 한 번에 점검한 결과. 최근 것부터 " + REVIEWED + "개까지. checks는 서버의 규칙이 고른 확인할 점이고 비었으면 그 규칙에 걸린 것이 없다는 뜻일 뿐이다. 철회한 요청은 빼고 준다", List.of(
                        Param.code("approval", "결재 상태", false, Set.of("NOT_REQUIRED", "PENDING", "APPROVED", "REJECTED", "EXPIRED")),
                        ToolKit.yes("waitingForMe", "내가 결재할 수 있는 것만 보려면 Y"), ToolKit.styleNo(false),
                        Param.date("from", "요청한 날의 시작", false), Param.date("to", "요청한 날의 끝 (그날까지)", false), Param.number("limit", "요청 수", false, 1, REVIEWED)),
                MENU, Scope.BRAND, true, Set.of("requestNo", "approvalStatus", "requestedAt", "styleNo", "styleCnt", "maxDiscountRt", "limitRt", "overLimitStyleCnt", "checks"), REVIEWED, c -> {
            LocalDate from = c.date("from"), to = c.date("to");
            if (from != null && to != null && from.isAfter(to)) throw new ToolKit.BadArgument("기간");
            var p = prices.list(ToolKit.admin(c), "ACTIVE", c.code("approval"), "Y".equals(c.code("waitingForMe")), from == null ? null : from.atStartOfDay(), to == null ? null : to.plusDays(1).atStartOfDay(),
                    c.code("styleNo"), 1, c.number("limit", REVIEWED));
            List<Map<String, Object>> rows = new ArrayList<>();
            Map<String, String> onSale = new HashMap<>();   // 같은 상품을 요청마다 다시 읽지 않게
            for (Map<String, Object> m : p.items()) {
                Found one = read((String) m.get("requestNo"), row(), ToolKit.admin(c), onSale);
                Map<String, Object> s = one.summary();
                List<Object> checks = new ArrayList<>((List<?>) s.get("checks"));
                if (one.totalCnt() > one.rows().size()) checks.add("줄이 많아 앞의 " + one.rows().size() + "줄만 읽음");
                rows.add(row("requestNo", s.get("requestNo"), "approvalStatus", s.get("approvalStatus"), "requestedAt", s.get("requestedAt"), "styleNo", m.get("firstStyleNo"), "styleCnt", s.get("styleCnt"),
                        "maxDiscountRt", s.get("maxDiscountRt"), "limitRt", s.get("limitRt"), "overLimitStyleCnt", s.get("overLimitStyleCnt"), "checks", checks));
            }
            Map<String, Object> cond = row("approval", c.code("approval") == null ? "전체" : name(codes, "PRICE_CHANGE_APPROVAL_STATUS", c.code("approval")), "waitingForMe", "Y".equals(c.code("waitingForMe")) ? "내가 결재할 것만" : "전체",
                    "styleNo", c.code("styleNo"), "note", "철회한 요청은 빠져 있다. styleNo는 요청의 첫 상품이다.");
            if (from != null) cond.put("from", from);
            if (to != null) cond.put("to", to);
            return new Found(rows, p.totalCnt(), Map.of(), cond);
        });
    }

    /** 요청 하나의 줄과 확인할 점. 담당 브랜드는 부르는 쪽이 먼저 본다. onSale은 이미 읽은 상품의 판매 상태 */
    private Found read(String no, Map<String, Object> cond, long adminId, Map<String, String> onSale) {
        Map<String, Object> d = prices.detail(no);
        Map<Long, JsonNode> basis = new HashMap<>();
        if (d.get("approvalBasis") instanceof JsonNode n) for (JsonNode e : n) basis.put(e.path("스타일 ID").asLong(), e);
        LocalDateTime now = LocalDateTime.now(clock);
        Map<Long, List<Map<String, Object>>> all = new HashMap<>();
        // 돌아오는 줄은 그 특가 줄에 붙인다. 상품 가격은 돌려줄 줄의 상품만 읽는다 (D22)
        List<Map<String, Object>> hists = maps(d.get("rows")), ends = maps(d.get("endChanges")), shown = hists.stream().filter(h -> !back(h, hists)).toList(), rows = new ArrayList<>();
        for (Map<String, Object> h : shown.subList(0, Math.min(REQUEST_ROWS, shown.size()))) {
            List<Map<String, Object>> style = all.computeIfAbsent(id(h, "styleId"), prices::stylePrices);
            Map<String, Object> cur = shown(style, h, now), ret = returned(h, hists, style);
            boolean sale = "SALE_PRICE".equals(h.get("priceRowTypeCd"));
            Map<String, Object> m = row("styleNo", h.get("styleNo"), "type", type(h), "target", target(h), "reason", name(codes, "PRICE_CHANGE_REASON", h.get("priceChangeReasonCd")),
                    "state", state(h, now), "currentPrice", cur == null ? null : won(cur.get("amount")), "newPrice", won(h.get("amount")), "startAt", at(h.get("applyStartAt")), "endAt", at(h.get("applyEndAt")),
                    "discountRt", sale ? discount(style, h) : null, "returnPrice", ret == null ? null : won(ret.get("amount")), "returnAt", ret == null ? null : at(h.get("applyEndAt")),
                    "otherPlannedCnt", style.stream().filter(x -> same(x, h) && !no.equals(x.get("requestNo")) && planned(x)).count());
            limits(m, basis.get(id(h, "styleId")));
            rows.add(m);
        }
        for (Map<String, Object> e : ends.subList(0, Math.min(REQUEST_ROWS - rows.size(), ends.size()))) {
            Map<String, Object> m = row("styleNo", e.get("styleNo"), "type", "종료 바꾸기", "target", e.get("colorNm") == null ? "상품 전체" : e.get("colorNm"),
                    "state", e.get("revokedAt") != null ? "철회" : e.get("appliedAt") != null ? "반영됨" : e.get("applyFailedAt") != null ? "반영하지 않음" : "예정",
                    "newPrice", won(e.get("salePriceAmt")), "beforeEndAt", at(e.get("beforeApplyEndAt")), "endAt", at(e.get("afterApplyEndAt")));
            limits(m, basis.get(id(e, "styleId")));
            rows.add(m);
        }
        Map<String, Object> sum = row("requestNo", no, "approvalStatus", name(codes, "PRICE_CHANGE_APPROVAL_STATUS", d.get("approvalStatusCd")),
                "approvalRequired", yes(d.get("approvalRequired")), "requestedAt", at(d.get("requestedAt")), "decidedAt", at(d.get("approvalDecidedAt")), "withdrawn", d.get("revokedAt") == null ? "아니오" : "예",
                "styleCnt", d.get("targetStyleCnt"), "maxDiscountRt", d.get("maxRequestedDiscountRt"), "limitRt", d.get("requestDefaultDiscountLimitRt"), "overLimitStyleCnt", d.get("overLimitStyleCnt"));
        List<String> checks = new ArrayList<>(checks(rows, d, now));
        Map<Long, String> nos = new java.util.LinkedHashMap<>();
        for (Map<String, Object> h : hists) nos.putIfAbsent(id(h, "styleId"), (String) h.get("styleNo"));
        for (Map<String, Object> e : ends) nos.putIfAbsent(id(e, "styleId"), (String) e.get("styleNo"));
        nos.forEach((style, styleNo) -> { if (basis.containsKey(style)) special(styleNo, basis.get(style)).ifPresent(checks::add); });
        checks.addAll(crossed(no, shown, all));
        nos.values().stream().filter(Objects::nonNull).limit(STATUS_STYLES).forEach(s -> {
            String cd = onSale.computeIfAbsent(s, k -> Objects.requireNonNullElse(lookup.saleStatus(adminId, k), ""));
            if (!cd.isEmpty() && !"ON_SALE".equals(cd)) checks.add(s + ": 지금 판매 상태가 \"" + name(codes, "PRODUCT_SALE_STATUS", cd) + "\"");
        });
        sum.put("checks", checks.stream().distinct().toList());
        return new Found(rows, shown.size() + ends.size(), sum, cond);
    }

    /** 왜 특별 할인인지: 저장된 근거의 할인율과 기준, 이 상품에 허용된 한도. 다시 판정하지 않는다 */
    private static java.util.Optional<String> special(String styleNo, JsonNode b) {
        if (styleNo == null || !"Y".equals(b.path("한도 초과").asString()) || !b.path("최대 할인율").isNumber()) return java.util.Optional.empty();
        java.math.BigDecimal rt = b.path("최대 할인율").decimalValue();
        int limit = b.path("적용 한도").asInt();
        String head = styleNo + ": 할인율 " + rt.setScale(1, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "%, ";
        String base = b.path("기준 한도").isNumber() && b.path("기준 한도").asInt() < limit ? "결재 없이 할 수 있는 기준 " + b.path("기준 한도").asInt() + "%보다 큼, " : "";
        return java.util.Optional.of(head + base + "이 상품에 허용된 한도는 " + limit + "%");
    }

    /**
     * 상품 전체의 판매가 예약과 컬러 하나의 판매가 예약이 다른 요청에서 겹치는 것. 같은 대상끼리는 저장할 때 막히지만 이 둘은 함께 저장되고, 겹치는 동안 그 컬러는 컬러 가격으로 팔린다.
     * 컬러 이름은 사람이 적은 글이라 옮기지 않는다
     */
    private static List<String> crossed(String no, List<Map<String, Object>> shown, Map<Long, List<Map<String, Object>>> all) {
        List<String> l = new ArrayList<>();
        for (Map<String, Object> h : shown) {
            if (!saleRow(h) || !planned(h)) continue;
            for (Map<String, Object> x : all.getOrDefault(id(h, "styleId"), List.of())) {
                if (no.equals(x.get("requestNo")) || x.get("requestNo") == null || !saleRow(x) || !planned(x) || (h.get("styleColorId") == null) == (x.get("styleColorId") == null) || !overlap(h, x)) continue;
                l.add(h.get("styleNo") + ": 요청 " + x.get("requestNo") + "의 " + (x.get("styleColorId") == null ? "상품 전체" : "컬러 하나") + " 판매가 예약과 기간이 겹침. 겹치는 동안 그 컬러는 컬러 가격으로 팔림");
            }
        }
        return l;
    }

    private static boolean saleRow(Map<String, Object> h) { return "SALE_PRICE".equals(h.get("priceRowTypeCd")) && h.get("skuId") == null && !"RESTORE".equals(h.get("priceChangeReasonCd")); }

    private static boolean overlap(Map<String, Object> a, Map<String, Object> b) {
        LocalDateTime as = time(a.get("applyStartAt")), ae = time(a.get("applyEndAt")), bs = time(b.get("applyStartAt")), be = time(b.get("applyEndAt"));
        return (be == null || as.isBefore(be)) && (ae == null || bs.isBefore(ae));
    }

    /** 확인할 점 (가격-2). 결재에 알아야 할 사실만 고르고 승인이나 반려는 말하지 않는다. 돌려주는 줄까지만 본다 */
    static List<String> checks(List<Map<String, Object>> rows, Map<String, Object> request, LocalDateTime now) {
        List<String> l = new ArrayList<>();
        if (ToolKit.num(request.get("overLimitStyleCnt")) > 0) l.add("특별 할인 결재 대상 상품 " + request.get("overLimitStyleCnt") + "개");
        List<Map<String, Object>> live = rows.stream().filter(r -> "예약".equals(r.get("state")) && r.get("startAt") != null).toList();
        List<LocalDateTime> starts = live.stream().map(r -> LocalDateTime.parse(r.get("startAt").toString())).sorted().toList();
        if (!starts.isEmpty() && !starts.getFirst().isAfter(now)) l.add("적용 시작이 지난 가격 있음. 가장 이른 시작 " + at(starts.getFirst()));
        else if (!starts.isEmpty() && !starts.getFirst().isAfter(now.plusHours(SOON_HOURS))) l.add("적용 시작까지 " + SOON_HOURS + "시간이 남지 않음. 가장 이른 시작 " + at(starts.getFirst()));
        long lost = live.stream().filter(r -> r.get("endAt") != null && r.get("returnPrice") == null).count(), other = rows.stream().filter(r -> ToolKit.num(r.get("otherPlannedCnt")) > 0).count();
        if (lost > 0) l.add("끝나는 때가 있는데 돌아올 가격을 찾지 못한 줄 " + lost + "개");
        if (other > 0) l.add("같은 대상에 다른 요청의 예약이 있는 줄 " + other + "개");
        return l;
    }

    private static final int SOON_HOURS = 24, STATUS_STYLES = 10;

    private AiTool stylePrices() {
        return ToolKit.tool("style_prices", "상품 하나의 가격 이력과 예약. 적용 시작이 늦은 것부터. 철회한 줄은 빼고 준다", List.of(ToolKit.styleNo(true)),
                MENU, Scope.BRAND, true, Set.of("type", "target", "amount", "startAt", "endAt", "reason", "state", "requestNo", "approvalStatus", "plannedCnt"), 30, c -> {
            Map<String, Object> cond = row("styleNo", c.code("styleNo"), "note", "철회한 줄은 빠져 있다.");
            Long styleId = lookup.id(ToolKit.admin(c), c.code("styleNo"));
            if (styleId == null) return Found.none(cond);
            LocalDateTime now = LocalDateTime.now(clock);
            List<Map<String, Object>> live = prices.stylePrices(styleId).stream().filter(h -> h.get("revokedAt") == null).toList();
            return new Found(live.stream().limit(30).map(h -> row("type", type(h), "target", target(h), "amount", won(h.get("amount")), "startAt", at(h.get("applyStartAt")), "endAt", at(h.get("applyEndAt")),
                    "reason", name(codes, "PRICE_CHANGE_REASON", h.get("priceChangeReasonCd")), "state", state(h, now), "requestNo", h.get("requestNo"),
                    "approvalStatus", name(codes, "PRICE_CHANGE_APPROVAL_STATUS", h.get("approvalStatusCd")))).toList(), live.size(), row("plannedCnt", live.stream().filter(PriceTools::planned).count()), cond);
        });
    }

    // ---------------------------------------------------------------- 가격 줄 읽기

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> maps(Object l) { return l == null ? List.of() : (List<Map<String, Object>>) l; }

    private static Long id(Map<String, Object> m, String key) { return m.get(key) == null ? null : ((Number) m.get(key)).longValue(); }

    private static LocalDateTime time(Object v) { return v == null ? null : v instanceof java.sql.Timestamp t ? t.toLocalDateTime() : (LocalDateTime) v; }

    private String type(Map<String, Object> h) { return name(codes, "PRICE_ROW_TYPE", h.get("priceRowTypeCd")).replaceAll(" 행$", ""); }

    private static String target(Map<String, Object> h) {
        return h.get("skuId") != null ? "SKU " + h.get("skuNo") : h.get("styleColorId") != null ? "컬러 " + h.get("colorNm") : "상품 전체";
    }

    private static String yes(Object v) { return Boolean.TRUE.equals(v) ? "예" : "아니오"; }

    /** 아직 반영 전이고 살아 있는 예약 */
    private static boolean planned(Map<String, Object> h) {
        return h.get("appliedAt") == null && h.get("revokedAt") == null && !Set.of("REJECTED", "EXPIRED").contains(Objects.toString(h.get("approvalStatusCd"), ""));
    }

    private static String state(Map<String, Object> h, LocalDateTime now) {
        if (h.get("revokedAt") != null) return "철회";
        if (h.get("appliedAt") == null) return "예약";
        return h.get("endedAt") != null && !time(h.get("endedAt")).isAfter(now) ? "끝남" : "적용 중";
    }

    private static boolean same(Map<String, Object> a, Map<String, Object> b) {
        return a.get("priceRowTypeCd").equals(b.get("priceRowTypeCd")) && Objects.equals(id(a, "styleColorId"), id(b, "styleColorId")) && Objects.equals(id(a, "skuId"), id(b, "skuId"));
    }

    /** 지금 이 대상에 보이는 가격 줄. 컬러에 따로 정한 가격이 없으면 상품 전체의 판매가 */
    private static Map<String, Object> shown(List<Map<String, Object>> style, Map<String, Object> h, LocalDateTime now) {
        List<Map<String, Object>> on = style.stream().filter(x -> state(x, now).equals("적용 중")).toList();
        return on.stream().filter(x -> same(x, h)).findFirst().orElseGet(() -> h.get("styleColorId") == null || !"SALE_PRICE".equals(h.get("priceRowTypeCd")) ? null
                : on.stream().filter(x -> "SALE_PRICE".equals(x.get("priceRowTypeCd")) && x.get("styleColorId") == null).findFirst().orElse(null));
    }

    /** 같은 요청 안에서 특가가 끝나는 때 시작하는 복귀 줄 */
    private static boolean back(Map<String, Object> h, List<Map<String, Object>> hists) {
        return "RESTORE".equals(h.get("priceChangeReasonCd")) && hists.stream().anyMatch(x -> x != h && same(x, h) && h.get("applyStartAt").equals(x.get("applyEndAt")));
    }

    /**
     * 끝난 뒤 돌아올 가격 줄. 컬러 특가는 복귀 줄 없이 그때의 상품 전체 판매가로 돌아간다.
     * 상품 전체 특가의 끝을 다른 요청이 바꿨으면 복귀 줄이 그 요청에 있으므로 상품의 모든 줄에서 찾는다. 특가보다 먼저 시작한 옛 가격은 저절로 돌아오지 않으니 세지 않는다
     */
    private static Map<String, Object> returned(Map<String, Object> h, List<Map<String, Object>> hists, List<Map<String, Object>> style) {
        if (h.get("applyEndAt") == null || !"SALE_PRICE".equals(h.get("priceRowTypeCd"))) return null;
        LocalDateTime end = time(h.get("applyEndAt"));
        Map<String, Object> then = latest(style, "SALE_PRICE", null, end);
        if (h.get("styleColorId") != null) return then;
        return hists.stream().filter(x -> back(x, hists) && same(x, h) && end.equals(time(x.get("applyStartAt")))).findFirst()
                .orElse(then == null || time(then.get("applyStartAt")).isBefore(time(h.get("applyStartAt"))) || id(then, "priceHistId").equals(id(h, "priceHistId")) ? null : then);
    }

    /** 그 시각에 적용되는(될) 살아 있는 줄 가운데 가장 늦게 시작한 것 */
    private static Map<String, Object> latest(List<Map<String, Object>> style, String type, Long colorId, LocalDateTime at) {
        return style.stream().filter(x -> type.equals(x.get("priceRowTypeCd")) && Objects.equals(id(x, "styleColorId"), colorId) && (planned(x) || x.get("appliedAt") != null) && x.get("revokedAt") == null
                        && !time(x.get("applyStartAt")).isAfter(at) && (x.get("applyEndAt") == null || time(x.get("applyEndAt")).isAfter(at)))
                .max(java.util.Comparator.comparing((Map<String, Object> x) -> time(x.get("applyStartAt"))).thenComparing(x -> id(x, "priceHistId"))).orElse(null);
    }

    /** 시작하는 때의 정가 대비 할인율 */
    private static BigDecimal discount(List<Map<String, Object>> style, Map<String, Object> h) {
        Map<String, Object> list = latest(style, "LIST_PRICE", null, time(h.get("applyStartAt")));
        if (list == null) return null;
        BigDecimal base = dec(list.get("amount"));
        return ToolKit.rate(base.subtract(dec(h.get("amount"))), base);
    }

    private static void limits(Map<String, Object> m, JsonNode basis) {
        if (basis == null) return;
        m.put("styleMaxDiscountRt", basis.path("최대 할인율").decimalValue().setScale(1, java.math.RoundingMode.HALF_UP));
        m.put("styleLimitRt", basis.path("적용 한도").asInt());
        m.put("overLimit", "Y".equals(basis.path("한도 초과").asString()) ? "예" : "아니오");
    }
}
