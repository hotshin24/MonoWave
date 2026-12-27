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
 * <li>말하지 않은 가정은 채우지 않는다. 주문량 변화를 말하지 않았으면 주문량이 있어야 하는 값은 비우고, 할인율만으로 정해지는 값(새 판매가, 한도, 매출이 그대로이려면 필요한 주문 증가)만 준다.</li>
 * <li>질문에서 숫자로 찾지 못한 가정이면 그 사실을 결과에 적는다: 말로 쓴 수나 앞 대화의 값일 수도 있고 모델이 지어낸 값일 수도 있다.</li>
 * </ul>
 */
public class SimulationTools {

    private static final Set<String> FIELDS = Set.of("plan", "discountRt", "qtyChangeRt", "projectedQty", "projectedSalesAmt", "salesDiffAmt", "salesDiffRt", "fromFirstPlanAmt", "discountGivenAmt", "stockLimitedAmt", "sellOutAmt", "sellOutQty", "breakEvenRt", "afterCostAmt",
            "newPrices", "firstSoldOut", "firstSoldOutDt",
            "soldQty", "salesAmt", "netSales", "baseAmt", "priceChangeAmt", "listPrice", "limitRt", "orderableQty", "baseAfterCostAmt");
    private static final String NOTE = "할인율과 주문량 변화는 사람이 넣은 가정이고 예측이 아니다. 실제 자료는 soldQty, salesAmt, netSales, listPrice, orderableQty이고 나머지 금액은 가정으로 계산한 값이다."
            + " 비교는 지금 판매가로 다시 곱한 baseAmt와 한다. 상품 판매가의 합계라 할인과 환불을 빼기 전 금액이다.";
    private static final List<String> SUFFIX = List.of("", "B", "C"), PLAN = List.of("첫째 안", "둘째 안", "셋째 안");

    /** 사람이 말한 안 하나. 말하지 않은 가정은 null이다 */
    private record Said(Integer discountRt, Integer qtyChangeRt) {
        Assumption assumption() { return new Assumption(discountRt == null ? 0 : discountRt, qtyChangeRt == null ? 0 : qtyChangeRt); }

        /** 할인율만 말했다. 얼마나 팔릴지는 모른다 */
        boolean unknownQty() { return discountRt != null && qtyChangeRt == null; }
    }

    private final SimulationService simulation;

    public SimulationTools(SimulationService simulation) { this.simulation = simulation; }

    public List<AiTool> all() {
        String how = " 견줄 안이 둘이면 discountRtB와 qtyChangeRtB, 셋이면 C까지 한 번에 넣는다. fromFirstPlanAmt가 첫째 안과의 차이다. 말하지 않은 가정은 비워 둔다";
        return List.of(ToolKit.tool("simulate_sales", "전체 매출에 할인율과 주문량 변화 가정을 넣어 계산한다." + how, params(), "SYS_STAT_SALES", Scope.NONE, false, FIELDS, SalesSimulation.SCENARIO_MAX,
                c -> { List<Said> plans = plans(c); return found(c, plans, asked(() -> simulation.sales(c.date("from"), c.date("to"), assumptions(plans), cost(c)))); }),
                ToolKit.tool("simulate_product", "상품 하나의 실적과 재고에 할인율과 주문량 변화 가정을 넣어 계산하고, 재고로 팔 수 있는 금액과 먼저 떨어지는 사이즈를 구한다." + how, params(ToolKit.styleNo(true)), "SYS_STAT_PRODUCT", Scope.NONE, true, FIELDS, SalesSimulation.SCENARIO_MAX,
                        c -> {
                            List<Said> plans = plans(c);
                            View v = asked(() -> simulation.product(ToolKit.admin(c), c.code("styleNo"), c.date("from"), c.date("to"), assumptions(plans), cost(c)));
                            return v == null ? Found.none(row("styleNo", c.code("styleNo"), "note", "이 품번의 상품이 없다.")) : found(c, plans, v);
                        }).withOwnMenus(Set.of("INV_STOCK", "PRD_STYLE")));
    }

    private static List<Param> params(Param... first) {
        List<Param> l = new ArrayList<>(List.of(first));
        for (int i = 0; i < SUFFIX.size(); i++) {
            String which = i == 0 ? "" : PLAN.get(i) + "의 ";
            l.add(Param.number("discountRt" + SUFFIX.get(i), which + "할인율 가정(%). 지금 판매가에서. 사용자가 말한 값만, 말하지 않았으면 비운다", false, 0, SalesSimulation.DISCOUNT_MAX));
            l.add(Param.number("qtyChangeRt" + SUFFIX.get(i), which + "주문량 변화 가정(%). 30% 늘면 30, 10% 줄면 -10, 두 배면 100, 그대로면 0. 사용자가 말한 값만, 말하지 않았으면 비운다", false, SalesSimulation.CHANGE_MIN, SalesSimulation.CHANGE_MAX));
        }
        l.addAll(List.of(Param.number("costRt", "가정하는 원가율(%). 지금 판매가 대비. 사용자가 말했을 때만", false, 1, 99).notKept(),
                Param.date("from", "실적 시작일. 없으면 끝나는 날까지 28일", false), Param.date("to", "실적 끝나는 날. 어제까지. 없으면 어제", false)));
        return l;
    }

    /** 말한 안들. 하나도 말하지 않았으면 가정 없는 안 하나로 실적과 재고만 본다 */
    private static List<Said> plans(Call c) {
        List<Said> l = new ArrayList<>();
        for (String x : SUFFIX) {
            Said s = new Said((Integer) c.args().get("discountRt" + x), (Integer) c.args().get("qtyChangeRt" + x));
            if (s.discountRt() != null || s.qtyChangeRt() != null) l.add(s);
        }
        return l.isEmpty() ? List.of(new Said(null, null)) : l;
    }

    private static List<Assumption> assumptions(List<Said> plans) { return plans.stream().map(Said::assumption).toList(); }

    private static Integer cost(Call c) { return c.number("costRt", 0) == 0 ? null : (Integer) c.number("costRt", 0); }

    private static Found found(Call c, List<Said> plans, View v) {
        List<String> notes = new ArrayList<>(List.of(NOTE));
        notes.addAll(v.notes());
        boolean bare = plans.getFirst().discountRt() == null && plans.getFirst().qtyChangeRt() == null;
        if (bare) notes.add("가정을 말하지 않아 실적과 재고만 보였다. firstSoldOut은 이 기간의 판매 속도가 이어진다고 가정한 것이다.");
        else {
            if (plans.stream().anyMatch(Said::unknownQty)) notes.add("주문량 변화를 말하지 않은 안은 예상 금액을 계산하지 않았다. 할인하면 얼마나 더 팔릴지는 자료로 알 수 없다. breakEvenRt만큼 주문이 늘어야 매출이 그대로다.");
            if (plans.stream().anyMatch(p -> p.discountRt() == null)) notes.add("할인율을 말하지 않은 안은 지금 판매가 그대로 계산했다.");
        }
        String unsaid = unsaid(c);
        if (unsaid != null) notes.add(unsaid);
        Map<String, Object> cond = row("styleNo", v.styleNo() == null ? "전체" : v.styleNo(), "from", v.from(), "to", v.to(), "note", String.join(" ", notes));
        Map<String, Object> actual = row("soldQty", v.actual().soldQty(), "salesAmt", v.actual().productSalesAmt(), "netSales", v.actual().netSalesAmt(), "listPrice", v.actual().listPriceAmt(),
                "limitRt", v.actual().discountLimitRt(), "orderableQty", v.actual().orderableQty());
        if (v.base() == null) return new Found(List.of(), 0, actual, cond);
        actual.putAll(row("baseAmt", v.base().amt(), "priceChangeAmt", v.base().priceChangeAmt(), "baseAfterCostAmt", v.base().afterCostAmt()));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = 0; i < plans.size(); i++) rows.add(plan(plans, i, v, bare));
        return new Found(rows, rows.size(), actual, cond);
    }

    /** 안 하나의 줄. 주문량을 모르면 주문량이 있어야 하는 값을, 가정이 없으면 계산한 금액을 비운다 */
    private static Map<String, Object> plan(List<Said> plans, int i, View v, boolean bare) {
        Said p = plans.get(i);
        Scenario s = v.scenarios().get(i);
        boolean amounts = !p.unknownQty() && !bare, first = plans.getFirst().unknownQty();
        return row("plan", bare ? "가정 없음" : PLAN.get(i), "discountRt", p.discountRt(), "qtyChangeRt", p.qtyChangeRt(), "projectedQty", amounts ? s.projectedQty() : null, "projectedSalesAmt", amounts ? s.projectedAmt() : null,
                "salesDiffAmt", amounts ? s.diffAmt() : null, "salesDiffRt", amounts ? s.diffRt() : null, "fromFirstPlanAmt", amounts && !first && i > 0 ? s.projectedAmt() - v.scenarios().getFirst().projectedAmt() : null,
                "discountGivenAmt", amounts ? s.discountGivenAmt() : null, "stockLimitedAmt", amounts ? s.stockLimitedAmt() : null, "sellOutAmt", s.sellOutAmt(), "sellOutQty", s.sellOutQty(),
                "breakEvenRt", p.discountRt() == null ? null : s.breakEvenRt(), "afterCostAmt", amounts ? s.afterCostAmt() : null, "newPrices", s.prices().stream().map(SimulationTools::price).toList(),
                "firstSoldOut", p.unknownQty() || s.firstSoldOut() == null ? null : s.firstSoldOut().color() + " / " + s.firstSoldOut().size(), "firstSoldOutDt", p.unknownQty() || s.firstSoldOut() == null ? null : s.firstSoldOut().soldOutDt());
    }

    private static Map<String, Object> price(NewPrice p) {
        return row("color", p.color(), "currentPrice", p.currentAmt(), "newPrice", p.newAmt(), "discountRt", p.fromListPriceRt(), "overLimit", p.overLimit());
    }

    /** 가정으로 넣은 숫자가 이번 질문에 숫자로 없으면 그 말. 버리라고 하지 않는다: "두 배", "삼십 퍼센트", 앞 대화의 값은 모델만 알아볼 수 있다. 단추나 화면에서 온 질문이라 글이 비었으면 보지 않는다 */
    static String unsaid(Call c) {
        String said = c.talk().said();
        if (said == null || said.isBlank()) return null;
        List<String> none = new ArrayList<>();
        for (Map.Entry<String, Object> a : c.args().entrySet()) {
            String name = a.getKey().startsWith("discountRt") ? "할인율" : a.getKey().startsWith("qtyChangeRt") ? "주문량 변화" : a.getKey().equals("costRt") ? "원가율" : null;
            if (name == null || !(a.getValue() instanceof Integer n) || n == 0) continue;
            if (!said.matches("(?s).*(?<![0-9.])" + Math.abs(n) + "(?![0-9]|\\.[0-9]).*")) none.add(name + " " + n + "%");
        }
        return none.isEmpty() ? null : "이번 질문에서 숫자로 찾지 못한 가정: " + String.join(", ", none) + ". 사용자가 말로 썼거나(예: 두 배) 앞 대화에서 말한 값이면 그대로 쓰고, 둘 다 아니면 이 결과를 쓰지 말고 값을 묻는다.";
    }

    /** 서비스가 받지 않는 기간은 인자 거절로 바꾼다. 가정의 범위는 관문이 먼저 본다 */
    private static View asked(java.util.function.Supplier<View> q) {
        try {
            return q.get();
        } catch (BusinessException e) {
            throw new BadArgument("기간");
        }
    }
}
