package com.shop.ai.agent;

import com.shop.ai.agent.ToolKit.BadArgument;
import com.shop.ai.agent.ToolKit.Found;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Call;
import com.shop.ai.tool.AiTool.Param;
import com.shop.ai.tool.AiTool.Scope;
import com.shop.common.web.BusinessException;
import com.shop.stat.service.SalesSimulation;
import com.shop.stat.service.SalesSimulation.Assumption;
import com.shop.stat.service.SimulationService;
import com.shop.stat.service.SimulationService.NewPrice;
import com.shop.stat.service.SimulationService.Scenario;
import com.shop.stat.service.SimulationService.SizeRow;
import com.shop.stat.service.SimulationService.SoldOut;
import com.shop.stat.service.SimulationService.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.shop.ai.tool.AiTool.row;

/**
 * 경영 시뮬레이터(#14)의 도구. 화면의 [계산]과 같은 {@link SimulationService}를 부르므로 같은 조건이면 같은 값이다.
 * <ul>
 * <li>안을 셋까지 한 번에 받고, 안끼리의 차이도 서버가 뺀다. 모델은 숫자를 더하거나 빼지 못한다.</li>
 * <li>말하지 않은 가정은 채우지 않는다. 주문량 변화를 말하지 않았으면 예상 금액은 비우고, 주문이 그대로일 때의 금액(sameQty로 시작하는 칸)과 매출이 그대로이려면 필요한 주문 증가를 준다.</li>
 * <li>이번 질문에 없는 가정은 앞 대화에서 찾아 이어 쓴 값이라고 적고, 거기에도 없으면 그 사실을 적는다: 모델이 지어낸 값일 수 있다.</li>
 * <li>원가율은 사람이 말한 가정이다. 안마다 다르게 넣을 수 있고, 어느 원가율로 계산했는지 줄마다 적는다.</li>
 * </ul>
 */
public class SimulationTools {

    private static final Set<String> FIELDS = Set.of("plan", "cutAmt", "setPriceAmt", "targetAmt", "neededQtyChangeRt", "neededQty", "discountRt", "qtyChangeRt", "projectedQty", "projectedSalesAmt", "salesDiffAmt", "salesDiffRt", "fromFirstPlanAmt", "discountGivenAmt", "stockLimitedAmt", "sellOutAmt", "sellOutQty", "breakEvenRt", "costRt", "afterCostAmt", "afterCostDiffAmt", "afterCostFromFirstAmt", "breakEvenAfterCostRt",
            "newPrices", "firstSoldOut", "firstSoldOutDt", "sameQtySalesAmt", "sameQtyDiffAmt", "sameQtyDiffRt", "sameQtyAfterCostAmt", "sameQtyAfterCostDiffAmt",
            "soldQty", "salesAmt", "netSales", "baseAmt", "priceChangeAmt", "listPrice", "limitRt", "orderableQty", "baseAfterCostAmt");
    private static final String CATEGORY = "category", TOP = "topBy";
    private static final String NOTE = "할인율과 주문량 변화는 사람이 넣은 가정이고 예측이 아니다. 실제 자료는 soldQty, salesAmt, netSales, listPrice, orderableQty이고 나머지 금액은 가정으로 계산한 값이다. soldQty와 salesAmt, 계산한 금액은 취소와 반품을 빼기 전이다."
            + " 비교는 지금 판매가로 다시 곱한 baseAmt와 한다. 상품 판매가의 합계라 할인과 환불을 빼기 전 금액이다.";
    private static final List<String> SUFFIX = List.of("", "B", "C"), PLAN = List.of("첫째 안", "둘째 안", "셋째 안");

    /** 사람이 말한 안 하나. 말하지 않은 가정은 null이다. 할인은 할인율, 깎는 금액, 새 판매가 가운데 하나로 말한다. costRt는 이 안에서만 쓰는 원가율 */
    private record Said(Integer discountRt, Integer cutAmt, Integer setPriceAmt, Integer qtyChangeRt, Integer costRt) {
        Assumption assumption() { return new Assumption(discountRt == null ? 0 : discountRt, qtyChangeRt == null ? 0 : qtyChangeRt, cutAmt == null ? null : Long.valueOf(cutAmt), setPriceAmt == null ? null : Long.valueOf(setPriceAmt), costRt); }

        boolean discounted() { return discountRt != null || cutAmt != null || setPriceAmt != null; }

        boolean empty() { return !discounted() && qtyChangeRt == null; }

        /** 다른 원가율로 같은 안을 견준다 */
        Said withCost(Integer rt) { return new Said(discountRt, cutAmt, setPriceAmt, qtyChangeRt, rt); }

        /** 할인율만 말했다. 얼마나 팔릴지는 모른다 */
        boolean unknownQty() { return discounted() && qtyChangeRt == null; }
    }

    private final SimulationService simulation;

    public SimulationTools(SimulationService simulation) { this.simulation = simulation; }

    public List<AiTool> all() {
        String how = " 견줄 안이 둘이면 discountRtB와 qtyChangeRtB, 셋이면 C까지 한 번에 넣는다. fromFirstPlanAmt가 첫째 안과의 차이다. 말하지 않은 가정은 비워 둔다";
        return List.of(ToolKit.tool("simulate_sales", "전체 매출에 할인율과 주문량 변화 가정을 넣어 계산한다." + how, params(false), "SYS_STAT_SALES", Scope.NONE, false, FIELDS, SalesSimulation.SCENARIO_MAX,
                c -> { List<Said> plans = plans(c); return found(c, plans, asked(() -> simulation.sales(c.date("from"), c.date("to"), assumptions(plans), cost(c)))); }),
                ToolKit.tool("simulate_product", "상품 하나나 분류 하나(category)의 실적과 재고에 할인율과 주문량 변화 가정을 넣어 계산하고, 재고로 팔 수 있는 금액과 먼저 떨어지는 사이즈를 구한다." + " 상품은 품번(styleNo)으로, \"가장 많이 팔린 상품\"처럼 순위로 말하면 topBy로 정한다: 서버가 그 기간의 순위에서 찾아 바로 계산한다. \"3만원 깎으면\"은 cutAmt, \"99,000원에 팔면\"은 setPriceAmt에 넣는다." + how, params(true, ToolKit.styleNo(false), Param.code(TOP, "품번 대신 순위로 말했을 때. 많이 팔린 것, 잘 팔린 것, 인기 있는 것은 QTY(판매 수량), 매출이나 금액이 큰 것은 AMT", false, Set.of("QTY", "AMT")), Param.number("topRank", "몇 위인지. 없으면 1위", false, 1, 100),
                        Param.text(CATEGORY, "상품 하나가 아니라 분류 전체일 때. topBy와 함께 넣으면 그 분류 안의 순위. 분류의 한글 이름(예: 아우터)", false, 1, 30)), "SYS_STAT_PRODUCT", Scope.NONE, false, FIELDS, SalesSimulation.SCENARIO_MAX,
                        c -> {
                            List<Said> plans = plans(c);
                            if (c.code(TOP) != null) return top(c, plans);
                            if ((c.code("styleNo") == null) == (c.text(CATEGORY) == null)) throw new BadArgument("상품과 분류 가운데 하나만");
                            if (c.text(CATEGORY) != null) return category(c, plans);
                            View v = asked(() -> simulation.product(ToolKit.admin(c), c.code("styleNo"), c.date("from"), c.date("to"), assumptions(plans), cost(c)));
                            return v == null ? Found.none(row("styleNo", c.code("styleNo"), "note", "이 품번의 상품이 없다.")) : found(c, plans, v);
                        }).withOwnMenus(Set.of("INV_STOCK", "PRD_STYLE")));
    }

    /** 순위로 말한 상품. 품번을 되묻지 않고 상품 통계와 같은 순위에서 찾아 같은 기간으로 계산한다 */
    private Found top(Call c, List<Said> plans) {
        if (c.code("styleNo") != null) throw new BadArgument("품번과 순위 가운데 하나만");
        boolean qty = c.code(TOP).equals("QTY");
        int rank = c.number("topRank", 1);
        String category = c.text(CATEGORY) == null ? null : c.text(CATEGORY).strip(), what = (category == null ? "" : category + "에서 ") + (qty ? "판매 수량 " : "판매 금액 ") + rank + "위";
        SimulationService.Top t = asked(() -> simulation.top(qty, rank, category, c.date("from"), c.date("to")));
        View v = t == null ? null : asked(() -> simulation.product(ToolKit.admin(c), t.styleNo(), t.from(), t.to(), assumptions(plans), cost(c)));
        if (v == null) return Found.none(row(TOP, what, "note", "그 기간에 그 순위의 상품이 없거나 없는 분류 이름이다."));
        Found f = found(c, plans, v);
        Map<String, Object> cond = new java.util.LinkedHashMap<>(f.conditions());
        cond.put("styleNo", t.styleNo());
        cond.remove(CATEGORY);
        cond.put("found", what + "로 찾은 상품. 답에 상품 이름과 품번, 몇 위인지를 함께 쓴다." + (t.whole() ? "" : " 상품이 많아 판매 금액이 큰 상품 안에서만 골랐다."));
        return new Found(f.rows(), f.totalCnt(), f.summary(), cond);
    }

    private Found category(Call c, List<Said> plans) {
        String name = c.text(CATEGORY).strip();
        if (plans.stream().anyMatch(p -> p.cutAmt() != null || p.setPriceAmt() != null)) throw new BadArgument("분류의 할인은 할인율로만");
        View v = asked(() -> simulation.category(ToolKit.admin(c), name, c.date("from"), c.date("to"), assumptions(plans), cost(c)));
        return v == null ? Found.none(row(CATEGORY, name, "note", "그런 이름의 분류가 없다. 분류 이름을 다시 묻는다.")) : found(c, plans, v);
    }

    private static List<Param> params(boolean product, Param... first) {
        List<Param> l = new ArrayList<>(List.of(first));
        for (int i = 0; i < SUFFIX.size(); i++) {
            String which = i == 0 ? "" : PLAN.get(i) + "의 ";
            l.add(Param.number("discountRt" + SUFFIX.get(i), which + "할인율 가정(%). 지금 판매가에서. 사용자가 말한 값만, 말하지 않았으면 비운다", false, 0, SalesSimulation.DISCOUNT_MAX));
            if (product) {
                l.add(Param.number("cutAmt" + SUFFIX.get(i), which + "한 장에 깎는 금액(원). 할인율 대신 금액으로 말했을 때만", false, 1, 99_999_999));
                l.add(Param.number("setPriceAmt" + SUFFIX.get(i), which + "새 판매가(원). 얼마에 팔면이라고 말했을 때만", false, 1, 99_999_999));
            }
            if (i > 0) l.add(Param.number("costRt" + SUFFIX.get(i), which + "원가율이 costRt와 다를 때만(%). 원가율만 다른 안이면 이것만 넣는다", false, 1, 99).notKept());
            l.add(Param.number("qtyChangeRt" + SUFFIX.get(i), which + "주문량 변화 가정(%). 30% 늘면 30, 10% 줄면 -10, 두 배면 100, 그대로면 0. 사용자가 말한 값만, 말하지 않았으면 비운다", false, SalesSimulation.CHANGE_MIN, SalesSimulation.CHANGE_MAX));
        }
        l.addAll(List.of(Param.number("targetSalesRt", "목표로 말한 매출 변화(%). 10% 올리려면 10. 필요한 주문 변화를 거꾸로 구한다. 주문량 변화 가정이 아니다", false, SalesSimulation.CHANGE_MIN, SalesSimulation.CHANGE_MAX),
                Param.number("targetSalesManwon", "목표로 말한 금액(만원). 5억이면 50000", false, 1, 2_000_000_000), Param.number("costRt", "가정하는 원가율(%). 지금 판매가 대비. 사용자가 말했을 때만", false, 1, 99).notKept(),
                Param.date("from", "실적 시작일. 없으면 끝나는 날까지 28일", false), Param.date("to", "실적 끝나는 날. 어제까지. 없으면 어제", false)));
        return l;
    }

    /** 말한 안들. 하나도 말하지 않았으면 가정 없는 안 하나로 실적과 재고만 본다 */
    private static List<Said> plans(Call c) {
        List<Said> l = new ArrayList<>();
        for (String x : SUFFIX) {
            Said s = new Said((Integer) c.args().get("discountRt" + x), (Integer) c.args().get("cutAmt" + x), (Integer) c.args().get("setPriceAmt" + x), (Integer) c.args().get("qtyChangeRt" + x), x.isEmpty() ? null : (Integer) c.args().get("costRt" + x));
            if (java.util.stream.Stream.of(s.discountRt(), s.cutAmt(), s.setPriceAmt()).filter(java.util.Objects::nonNull).count() > 1) throw new BadArgument("한 안에 할인을 두 가지로");
            if (!s.empty()) l.add(s);
            else if (s.costRt() != null) {   // 원가율만 다르다: 첫째 안을 그 원가율로 다시. 첫째 안도 없으면 지금 그대로를 견준다
                if (l.isEmpty()) l.add(new Said(null, null, null, 0, null));
                l.add(l.getFirst().withCost(s.costRt()));
            }
        }
        return l.isEmpty() ? List.of(new Said(null, null, null, null, null)) : l;
    }

    private static List<Assumption> assumptions(List<Said> plans) { return plans.stream().map(Said::assumption).toList(); }

    private static Integer cost(Call c) { return c.number("costRt", 0) == 0 ? null : (Integer) c.number("costRt", 0); }

    private static Found found(Call c, List<Said> plans, View v) {
        List<String> notes = new ArrayList<>(List.of(NOTE));
        notes.addAll(v.notes());
        boolean bare = plans.getFirst().empty();
        if (bare) notes.add("가정을 말하지 않아 실적과 재고만 보였다. firstSoldOut은 이 기간의 판매 속도가 이어진다고 가정한 것이다.");
        else {
            if (plans.stream().anyMatch(Said::unknownQty)) notes.add("주문량 변화를 말하지 않은 안은 예상 금액 대신 주문이 그대로라고 가정한 금액(sameQtySalesAmt, 기준값과의 차이 sameQtyDiffAmt)을 계산했다. 예측이 아니다. 할인하면 얼마나 더 팔릴지는 자료로 알 수 없다. breakEvenRt만큼 주문이 늘어야 매출이 그대로다.");
            if (plans.stream().anyMatch(p -> !p.discounted())) notes.add("할인율을 말하지 않은 안은 지금 판매가 그대로 계산했다.");
        }
        List<String> gone = v.sizes().stream().filter(SimulationTools::none).filter(z -> z.soldQty() > 0).map(z -> z.color() + " / " + z.size()).toList();
        if (!gone.isEmpty()) notes.add("이 기간에 팔렸지만 지금 이미 재고가 없는 사이즈: " + String.join(", ", gone.subList(0, Math.min(5, gone.size()))) + (gone.size() > 5 ? " 등" : "")
                + ". 앞으로 떨어지는 것이 아니라 이미 없는 것이고, firstSoldOut은 이 사이즈를 빼고 골랐다. stockLimitedAmt는 사이즈마다 모자란 몫을 뺀 것이라 예상 금액보다 적어도 재고 전체가 모자란다는 뜻이 아니다. 전체는 orderableQty와 projectedQty를 견준다.");
        java.math.BigDecimal target = target(c, v);
        if (target != null) notes.add("neededQtyChangeRt와 neededQty는 목표에 닿으려면 필요한 주문이고, 그만큼 팔린다는 예상이 아니다. 목표는 실적과 같은 " + v.days() + "일 동안의 상품 판매가 합계로 보았다.");
        if (v.scenarios().stream().anyMatch(s -> s.cost() != null) || cost(c) != null) notes.add("원가율은 사용자가 말한 가정이고 회사의 원가 자료가 아니다. 지금 판매가 대비이고, 원가를 뺀 금액은 부가세를 포함하고 취소와 환불을 빼기 전이다. 순매출에서 구한 매출총이익과는 기준이 달라 금액이 다르다.");
        String unsaid = unsaid(c);
        if (unsaid != null) notes.add(unsaid);
        Map<String, Object> cond = row(c.text(CATEGORY) == null ? "styleNo" : CATEGORY, v.styleNo() != null ? v.styleNo() : v.styleNm() == null ? "전체" : v.styleNm(), "from", v.from(), "to", v.to(), "note", String.join(" ", notes));
        if (v.styleNo() != null && v.styleNm() != null) cond.put("styleNm", v.styleNm());
        Map<String, Object> actual = row("soldQty", v.actual().soldQty(), "salesAmt", v.actual().productSalesAmt(), "netSales", v.actual().netSalesAmt(), "listPrice", v.actual().listPriceAmt(),
                "limitRt", v.actual().discountLimitRt(), "orderableQty", v.actual().orderableQty());
        if (v.base() == null) return new Found(List.of(), 0, actual, cond);
        actual.putAll(row("baseAmt", v.base().amt(), "priceChangeAmt", v.base().priceChangeAmt(), "baseAfterCostAmt", v.base().afterCostAmt()));
        if (cost(c) != null) actual.put("costRt", cost(c));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = 0; i < plans.size(); i++) {
            Map<String, Object> r = plan(plans, i, v, bare);
            if (target != null) needed(r, v, i, target);
            rows.add(r);
        }
        return new Found(rows, rows.size(), actual, cond);
    }

    /** 목표 금액. 목표를 말하지 않았거나 기준값이 없으면 null */
    private static java.math.BigDecimal target(Call c, View v) {
        Integer rate = (Integer) c.args().get("targetSalesRt"), manwon = (Integer) c.args().get("targetSalesManwon");
        if (rate != null && manwon != null) throw new BadArgument("목표를 두 가지로");
        if (v.base() == null || rate == null && manwon == null) return null;
        return manwon != null ? java.math.BigDecimal.valueOf(manwon * 10_000L) : java.math.BigDecimal.valueOf(v.base().amt()).multiply(java.math.BigDecimal.valueOf(100 + rate)).movePointLeft(2);
    }

    private static void needed(Map<String, Object> r, View v, int i, java.math.BigDecimal target) {
        SalesSimulation.Needed n = SalesSimulation.needed(v.scenarios().get(i).sameQtyAmt(), v.actual().soldQty() - v.base().droppedQty(), target);
        r.putAll(row("targetAmt", target.setScale(0, java.math.RoundingMode.HALF_UP).longValueExact(), "neededQtyChangeRt", n.changeRt(), "neededQty", n.qty()));
    }

    private static boolean none(SizeRow z) { return z.orderableQty() != null && z.orderableQty() <= 0; }

     
    private static SoldOut next(Scenario s, View v) {
        Set<String> gone = v.sizes().stream().filter(SimulationTools::none).map(SizeRow::skuNo).collect(java.util.stream.Collectors.toSet());
        if (s.firstSoldOut() == null || !gone.contains(s.firstSoldOut().skuNo())) return s.firstSoldOut();
        return s.soldOut().stream().filter(x -> x.days() != null && !gone.contains(x.skuNo())).min(java.util.Comparator.comparingLong(SoldOut::days)).orElse(null);
    }

    /** 안 하나의 줄. 주문량을 모르면 주문량이 있어야 하는 값을, 가정이 없으면 계산한 금액을 비운다 */
    private static Map<String, Object> plan(List<Said> plans, int i, View v, boolean bare) {
        Said p = plans.get(i);
        Scenario s = v.scenarios().get(i);
        boolean amounts = !p.unknownQty() && !bare, first = plans.getFirst().unknownQty();
        SoldOut next = p.unknownQty() ? null : next(s, v);
        SalesSimulation.Cost k = s.cost(), k1 = v.scenarios().getFirst().cost();
        Map<String, Object> r = row("plan", bare ? "가정 없음" : PLAN.get(i), "discountRt", p.discountRt(), "cutAmt", p.cutAmt(), "setPriceAmt", p.setPriceAmt(), "qtyChangeRt", p.qtyChangeRt(), "projectedQty", amounts ? s.projectedQty() : null, "projectedSalesAmt", amounts ? s.projectedAmt() : null,
                "salesDiffAmt", amounts ? s.diffAmt() : null, "salesDiffRt", amounts ? s.diffRt() : null, "fromFirstPlanAmt", amounts && !first && i > 0 ? s.projectedAmt() - v.scenarios().getFirst().projectedAmt() : null,
                "discountGivenAmt", amounts ? s.discountGivenAmt() : null, "stockLimitedAmt", amounts ? s.stockLimitedAmt() : null, "sellOutAmt", s.sellOutAmt(), "sellOutQty", s.sellOutQty(),
                "breakEvenRt", !p.discounted() ? null : s.breakEvenRt(), "afterCostAmt", null, "newPrices", s.prices().stream().map(SimulationTools::price).toList(),
                "firstSoldOut", next == null ? null : next.color() + " / " + next.size(), "firstSoldOutDt", next == null ? null : next.soldOutDt());
        if (p.unknownQty()) r.putAll(row("sameQtySalesAmt", s.projectedAmt(), "sameQtyDiffAmt", s.diffAmt(), "sameQtyDiffRt", s.diffRt()));
        if (p.unknownQty() && k != null) r.putAll(row("sameQtyAfterCostAmt", k.afterAmt(), "sameQtyAfterCostDiffAmt", k.diffAmt()));
        if (k != null) r.putAll(row("costRt", k.rt(), "afterCostAmt", amounts ? k.afterAmt() : null, "afterCostDiffAmt", amounts ? k.diffAmt() : null,
                "afterCostFromFirstAmt", amounts && !first && i > 0 && k1 != null ? k.afterAmt() - k1.afterAmt() : null, "breakEvenAfterCostRt", p.discounted() ? k.breakEvenRt() : null));
        return r;
    }

    private static Map<String, Object> price(NewPrice p) {
        return row("color", p.color(), "currentPrice", p.currentAmt(), "newPrice", p.newAmt(), "discountRt", p.fromListPriceRt(), "overLimit", p.overLimit());
    }

    private static final java.util.regex.Pattern TIMES = java.util.regex.Pattern.compile("(?<![0-9.가-힣])(두|세|네|다섯|[0-9]{1,2}(?:[.][0-9])?) ?배"), TENTHS = java.util.regex.Pattern.compile("(?<![0-9.])([1-9]) ?할(?!인)"),
            SINO = java.util.regex.Pattern.compile("(?<![가-힣])([이삼사오육칠팔구]?)십([일이삼사오육칠팔구]?)(?= ?(?:%|퍼센트|프로))");
    private static final Map<String, String> TIMES_KO = Map.of("두", "2", "세", "3", "네", "4", "다섯", "5");

    /** 말로 쓴 비율을 숫자로 덧붙인다: "두 배"는 100% 늘어난 것, "절반"은 50, "3할"은 30. 뜻이 하나인 말만 */
    private static String spelled(String said) {
        if (said == null || said.isBlank()) return "";
        StringBuilder b = new StringBuilder(said);
        for (java.util.regex.Matcher m = TIMES.matcher(said); m.find(); ) b.append(' ').append(new java.math.BigDecimal(TIMES_KO.getOrDefault(m.group(1), m.group(1))).subtract(java.math.BigDecimal.ONE).movePointRight(2).stripTrailingZeros().toPlainString()).append('%');
        for (java.util.regex.Matcher m = TENTHS.matcher(said); m.find(); ) b.append(' ').append(m.group(1)).append("0%");
        String ko = "영일이삼사오육칠팔구";
        for (java.util.regex.Matcher m = SINO.matcher(said); m.find(); ) b.append(' ').append((m.group(1).isEmpty() ? 1 : ko.indexOf(m.group(1))) * 10 + (m.group(2).isEmpty() ? 0 : ko.indexOf(m.group(2)))).append('%');
        if (said.matches("(?s).*(?:절반|반값|반토막|반으로).*")) b.append(" 50%");
        return b.toString();
    }

    /** 가정으로 넣은 값을 이번 질문과 앞 대화에서 찾은 결과의 말. 모두 이번 질문에 있으면 null. 단추나 화면에서 온 질문이라 글이 비었으면 보지 않는다 */
    static String unsaid(Call c) {
        if (c.talk().said() == null || c.talk().said().isBlank()) return null;
        String said = spelled(c.talk().said()), earlier = spelled(c.talk().earlier());
        List<String> before = new ArrayList<>(), none = new ArrayList<>();
        for (Map.Entry<String, Object> a : c.args().entrySet()) {
            String name = a.getKey().startsWith("discountRt") ? "할인율" : a.getKey().startsWith("qtyChangeRt") ? "주문량 변화" : a.getKey().startsWith("costRt") ? "원가율" : a.getKey().startsWith("cutAmt") ? "깎는 금액" : a.getKey().startsWith("setPriceAmt") ? "새 판매가" : null;
            if (name == null || !(a.getValue() instanceof Integer n) || n == 0) continue;
            boolean won = a.getKey().contains("Amt");
            if (!mentions(said, n, won)) (mentions(earlier, n, won) ? before : none).add(name + " " + (won ? String.format("%,d원", n) : n + "%"));
        }
        List<String> l = new ArrayList<>();
        if (!before.isEmpty()) l.add("앞 대화에서 이어 쓴 가정: " + String.join(", ", before.stream().distinct().toList()) + ". 답에 이 가정을 함께 쓴다.");
        if (!none.isEmpty()) l.add("이번 질문과 앞 대화에서 숫자로 찾지 못한 가정: " + String.join(", ", none.stream().distinct().toList()) + ". 사용자가 말로 쓴 값이면 그대로 쓰고, 아니면 이 결과를 쓰지 말고 값을 묻는다.");
        return l.isEmpty() ? null : String.join(" ", l);
    }

    private static boolean mentions(String text, int n, boolean won) {
        String t = won ? text.replaceAll("(?<=[0-9]),(?=[0-9]{3})", "") : text, number = "(?<![0-9.])" + Math.abs(n) + "(?![0-9]|\\.[0-9])";
        if (won && n % 10_000 == 0) number += "|(?<![0-9.])" + n / 10_000 + " ?만";
        return java.util.regex.Pattern.compile(number).matcher(t).find();
    }

    /** 서비스가 받지 않는 기간은 인자 거절로 바꾼다. 가정의 범위는 관문이 먼저 본다 */
    private static <T> T asked(java.util.function.Supplier<T> q) {
        try {
            return q.get();
        } catch (BusinessException e) {
            throw new BadArgument("기간");
        }
    }
}
