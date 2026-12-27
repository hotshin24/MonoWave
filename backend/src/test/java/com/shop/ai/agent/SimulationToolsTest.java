package com.shop.ai.agent;

import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Call;
import com.shop.ai.tool.AiTool.Rows;
import com.shop.ai.tool.AiTool.Talk;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.stat.service.SalesSimulation;
import com.shop.stat.service.SalesSimulation.Assumption;
import com.shop.stat.service.SimulationService;
import com.shop.stat.service.SimulationService.Actual;
import com.shop.stat.service.SimulationService.Base;
import com.shop.stat.service.SimulationService.NewPrice;
import com.shop.stat.service.SimulationService.Scenario;
import com.shop.stat.service.SimulationService.SizeRow;
import com.shop.stat.service.SimulationService.SoldOut;
import com.shop.stat.service.SimulationService.View;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 도구는 서비스의 값을 옮기기만 한다. 식은 SalesSimulationTest, 자료와 권한은 SimulationDbTest가 본다 */
class SimulationToolsTest {

    private static final LocalDate FROM = LocalDate.of(2026, 11, 26), TO = LocalDate.of(2026, 12, 23);
    private final SimulationService service = mock(SimulationService.class);

    private static Call call(String said, Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return new Call(new AiSubject.Admin(7, 1), m, null, null, new Talk(said, null));
    }

    private Rows run(String name, Call c) { return new SimulationTools(service).all().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow().query().run(c); }

    private static View view(Base base, List<Scenario> scenarios, String... notes) {
        return new View("MW26FWJK102", "Blazer", FROM, TO, 28, LocalDateTime.of(2026, 12, 24, 9, 0), null, new Actual(2, 2_580_000, null, 1_290_000L, 40, 50L, null), base, scenarios, List.of(), List.of(notes));
    }

    @Test
    @DisplayName("상품: 가정과 계산은 줄에, 실제 자료와 기준값은 요약에 나눠 준다. 가정은 사람이 넣은 것이라는 말이 늘 붙는다")
    void product() {
        SoldOut l = new SoldOut("S-L", "Black", "L", 452L, LocalDate.of(2028, 3, 20));
        Scenario s = new Scenario(20, 30, new BigDecimal("2.6"), 2_683_200, 103_200, new BigDecimal("4.0"), 670_800, 2_683_200L, new BigDecimal("25.0"), true, null,
                List.of(new NewPrice("Black", 1_290_000, new BigDecimal("1032000"), new BigDecimal("20.0"), false, true)), l, List.of(l), List.of());
        when(service.product(7, "MW26FWJK102", null, null, List.of(new Assumption(20, 30)), null)).thenReturn(view(new Base(2_580_000, 0, 0, null), List.of(s), "앞으로 들어올 재고는 자료가 없어 넣지 않았습니다."));
        Rows r = run("simulate_product", call("MW26FWJK102를 20% 할인하고 주문이 30% 늘면?", "styleNo", "MW26FWJK102", "discountRt", 20, "qtyChangeRt", 30));
        assertThat(r.rows()).singleElement().satisfies(m -> assertThat(m).containsEntry("projectedSalesAmt", 2_683_200L).containsEntry("salesDiffAmt", 103_200L).containsEntry("discountRt", 20)
                .containsEntry("firstSoldOut", "Black / L").containsEntry("firstSoldOutDt", "2028-03-20").containsEntry("afterCostAmt", null));
        assertThat(r.summary()).containsEntry("soldQty", 2L).containsEntry("salesAmt", 2_580_000L).containsEntry("baseAmt", 2_580_000L).containsEntry("limitRt", 40);
        assertThat(r.conditions()).containsEntry("from", "2026-11-26").containsEntry("to", "2026-12-23");
        assertThat(r.conditions().get("note").toString()).contains("예측이 아니다", "들어올 재고").doesNotContain("찾지 못한", "부가세를 포함");

        when(service.product(7, "MW26FWJK102", null, null, List.of(new Assumption(20, 30)), 35)).thenReturn(view(new Base(2_580_000, 0, 0, 1_677_000L), List.of(s)));
        Rows cost = run("simulate_product", call("MW26FWJK102를 원가율 35%로 보고 20% 할인하고 주문이 30% 늘면?", "styleNo", "MW26FWJK102", "discountRt", 20, "qtyChangeRt", 30, "costRt", 35));
        assertThat(cost.conditions().get("note").toString()).contains("지금 판매가 대비", "부가세를 포함", "취소와 환불을 빼기 전");
    }

    @Test
    @DisplayName("이번 질문에서 숫자로 찾지 못한 가정이면 그 사실을 알린다. 다른 숫자의 일부는 말한 것이 아니다")
    void unsaid() {
        assertThat(SimulationTools.unsaid(call("20% 할인하면 어때?", "discountRt", 20, "qtyChangeRt", 30))).contains("주문량 변화 30%").doesNotContain("할인율");
        assertThat(SimulationTools.unsaid(call("주문이 10% 줄고 20% 할인이면", "discountRt", 20, "qtyChangeRt", -10))).isNull();
        assertThat(SimulationTools.unsaid(call("2026년에 120장 팔렸는데", "discountRt", 20, "qtyChangeRt", 0))).contains("할인율 20%");
        assertThat(SimulationTools.unsaid(call("12.5% 할인", "discountRt", 12, "qtyChangeRt", 0))).contains("할인율 12%");
        assertThat(SimulationTools.unsaid(call("원가율 35, 20%, 변화 없음", "discountRt", 20, "qtyChangeRt", 0, "costRt", 35))).isNull();
        for (Object[] x : new Object[][]{{"주문이 두 배가 되면", 100}, {"주문이 1.5배로 늘면", 50}, {"주문이 절반으로 줄면", -50}, {"삼십 퍼센트 늘면", 30}, {"3할쯤 늘면", 30}}) assertThat(SimulationTools.unsaid(call((String) x[0], "qtyChangeRt", x[1]))).as((String) x[0]).isNull();
        assertThat(SimulationTools.unsaid(call("주문이 많이 늘면", "qtyChangeRt", 100))).contains("주문량 변화 100%", "그대로 쓰고");
        assertThat(SimulationTools.unsaid(call("20%와 30%를 견줘", "discountRt", 20, "discountRtB", 35))).contains("할인율 35%").doesNotContain("20%");
        assertThat(SimulationTools.unsaid(call("", "discountRt", 20, "qtyChangeRt", 30))).as("단추로 온 질문").isNull();
    }

    @Test
    @DisplayName("이어 묻기: 앞 대화에서 말한 가정은 이어 쓴 값이라고 적고, 앞에도 없는 값만 찾지 못했다고 한다")
    void carriedOver() {
        Call c = new Call(new AiSubject.Admin(7, 1), new LinkedHashMap<>(Map.of("discountRt", 15, "qtyChangeRt", 30, "costRt", 35, "costRtB", 48)), null, null, new Talk("할인만 15%로 바꾸면?", null, "20% 할인에 주문이 30% 늘면? 원가율은 35%로 봐 줘\n답"));
        assertThat(SimulationTools.unsaid(c)).contains("앞 대화에서 이어 쓴 가정", "주문량 변화 30%", "원가율 35%", "숫자로 찾지 못한 가정: 원가율 48%").doesNotContain("할인율");
    }

    @Test
    @DisplayName("원가율: 어느 원가율로 계산했는지와 원가를 뺀 금액의 차이를 서버가 준다. 원가율만 다른 안은 첫째 안을 그 원가율로 다시 계산한다")
    void costs() {
        SalesSimulation.Cost a = new SalesSimulation.Cost(35, 1_509_300, -167_700, new BigDecimal("44.4")), b = new SalesSimulation.Cost(45, 1_173_900, -245_100, new BigDecimal("57.1"));
        java.util.function.Function<SalesSimulation.Cost, Scenario> s = k -> new Scenario(20, 30, new BigDecimal("2.6"), 2_683_200, 103_200, new BigDecimal("4.0"), 670_800, null, new BigDecimal("25.0"), true, k.afterAmt(), List.of(), null, List.of(), List.of(), new BigDecimal("2064000"), k);
        when(service.product(7, "MW26FWJK102", null, null, List.of(new Assumption(20, 30), new Assumption(20, 30, null, null, 45)), 35)).thenReturn(view(new Base(2_580_000, 0, 0, 1_677_000L), List.of(s.apply(a), s.apply(b))));
        Rows r = run("simulate_product", call("20% 할인에 30% 늘면, 원가율 35%와 45%로", "styleNo", "MW26FWJK102", "discountRt", 20, "qtyChangeRt", 30, "costRt", 35, "costRtB", 45));
        assertThat(r.rows()).extracting(m -> m.get("costRt")).containsExactly(35, 45);
        assertThat(r.rows()).extracting(m -> m.get("discountRt")).containsExactly(20, 20);
        assertThat(r.rows().getFirst()).containsEntry("afterCostAmt", 1_509_300L).containsEntry("afterCostDiffAmt", -167_700L).containsEntry("breakEvenAfterCostRt", new BigDecimal("44.4")).containsEntry("afterCostFromFirstAmt", null);
        assertThat(r.rows().get(1)).containsEntry("afterCostFromFirstAmt", -335_400L);
        assertThat(r.summary()).containsEntry("costRt", 35);
        assertThat(r.conditions().get("note").toString()).contains("사용자가 말한 가정", "회사의 원가 자료가 아니다").doesNotContain("찾지 못한");
    }

    @Test
    @DisplayName("답 검사: 가정한 원가율과 계산한 값을 함께 쓴 문장은 남고, 결과에 없는 원가율이나 금액, 계산한 값을 실적처럼 쓴 문장은 남지 않는다")
    void answer() {
        SalesSimulation.Cost k = new SalesSimulation.Cost(35, 1_509_300, -167_700, new BigDecimal("44.4"));
        when(service.product(7, "MW26FWJK102", null, null, List.of(new Assumption(20, 30)), 35)).thenReturn(view(new Base(2_580_000, 0, 0, 1_677_000L), List.of(
                new Scenario(20, 30, new BigDecimal("2.6"), 2_683_200, 103_200, new BigDecimal("4.0"), 670_800, null, new BigDecimal("25.0"), true, k.afterAmt(), List.of(), null, List.of(), List.of(), new BigDecimal("2064000"), k))));
        String asked = "MW26FWJK102를 20% 할인하고 주문이 30% 늘면? 원가율은 35%";
        Rows r = run("simulate_product", call(asked, "styleNo", "MW26FWJK102", "discountRt", 20, "qtyChangeRt", 30, "costRt", 35));
        com.shop.ai.tool.AiToolGate.Outcome o = new com.shop.ai.tool.AiToolGate.Outcome("simulate_product", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 24, 9, 0), r.rows(), r.summary(), r.conditions(), r.totalCnt(), false);
        java.util.function.Function<String, String> read = t -> java.util.Optional.ofNullable(com.shop.ai.answer.AiAnswerReader.read("{\"text\":\"" + t + "\"}", asked, Map.of("r1", o), new com.shop.ai.answer.AiAnswerReader.Rules(List.of(), Map.of(), Map.of(), Map.of(), true))).map(com.shop.ai.answer.AiAnswer::text).orElse("");   // 남은 문장이 없으면 답 자체가 없다
        for (String t : List.of("원가율을 35%로 가정하면 원가를 뺀 금액은 1,509,300원입니다.", "원가를 뺀 금액이 그대로이려면 주문이 44.4% 늘어야 합니다.", "20% 할인하고 주문이 30% 늘어난다고 가정하면 상품 판매가 합계는 2,683,200원입니다."))
            assertThat(read.apply(t)).isEqualTo(t);
        for (String t : List.of("원가율을 38%로 가정하면 원가를 뺀 금액은 1,509,300원입니다.", "원가를 뺀 금액은 1,900,000원입니다.", "실제로 1,509,300원이 남았습니다.")) assertThat(read.apply(t)).isNotEqualTo(t);
    }

    @Test
    @DisplayName("분류로 묻기: 상품과 분류 가운데 하나만 받고, 분류의 할인은 할인율로만, 없는 분류는 줄 없이 그렇게 말한다")
    void category() {
        View v = new View(null, "아우터", FROM, TO, 28, LocalDateTime.of(2026, 12, 24, 9, 0), null, new Actual(2, 2_580_000, null, null, null, 50L, null), new Base(2_580_000, 0, 0, null), List.of(scenario(10, 20, 2_786_400, "11.1")), List.of(), List.of());
        when(service.category(7, "아우터", null, null, List.of(new Assumption(10, 20)), null)).thenReturn(v);
        Rows r = run("simulate_product", call("아우터 10% 할인에 20% 늘면", "category", "아우터", "discountRt", 10, "qtyChangeRt", 20));
        assertThat(r.rows()).singleElement().satisfies(m -> assertThat(m).containsEntry("projectedSalesAmt", 2_786_400L));
        assertThat(r.conditions()).containsEntry("category", "아우터").doesNotContainKey("styleNo");
        assertThat(run("simulate_product", call("", "category", "우주복", "discountRt", 10)).conditions().get("note").toString()).contains("분류가 없다");
        for (Call c : List.of(call("", "discountRt", 10), call("", "category", "아우터", "styleNo", "MW26FWJK102", "discountRt", 10), call("", "category", "아우터", "cutAmt", 10_000)))
            assertThatThrownBy(() -> run("simulate_product", c)).isInstanceOf(AiTool.BadArgument.class);
    }

    @Test
    @DisplayName("판매가 없으면 줄 없이 까닭만, 없는 품번도 줄 없이 그렇게 말한다. 받지 않는 기간은 인자 거절이다")
    void nothing() {
        when(service.product(anyLong(), eq("MW26FWJK102"), any(), any(), any(), any())).thenReturn(view(null, List.of(), "이 기간에 지금 파는 상품의 판매가 없어 계산할 수 없습니다."));
        Rows none = run("simulate_product", call("", "styleNo", "MW26FWJK102", "discountRt", 20, "qtyChangeRt", 0));
        assertThat(none.rows()).isEmpty();
        assertThat(none.summary()).doesNotContainKey("baseAmt");
        assertThat(none.conditions().get("note").toString()).contains("계산할 수 없습니다");
        Rows unknown = run("simulate_product", call("", "styleNo", "MW26FWJK999", "discountRt", 20, "qtyChangeRt", 0));
        assertThat(unknown.rows()).isEmpty();
        assertThat(unknown.conditions().get("note").toString()).contains("상품이 없다");
        when(service.sales(any(), any(), any(), any())).thenThrow(new BusinessException(ErrorCode.STAT_PERIOD_INVALID, "기간"));
        assertThatThrownBy(() -> run("simulate_sales", call("", "discountRt", 20, "qtyChangeRt", 0))).isInstanceOf(AiTool.BadArgument.class);
    }

    private static Scenario scenario(int discount, int change, long amt, String breakEven) {
        SoldOut m = new SoldOut("S-M", "Black", "M", 10L, LocalDate.of(2027, 1, 3));
        return new Scenario(discount, change, new BigDecimal("2.6"), amt, amt - 2_580_000, new BigDecimal("4.0"), 670_800, 2_000_000L, new BigDecimal(breakEven), true, null, List.of(), m, List.of(m), List.of());
    }

    @Test
    @DisplayName("이미 재고가 없는 사이즈는 앞으로 떨어질 사이즈로 주지 않고 이미 없다고 따로 적는다. 오늘 안에 떨어질 만큼 남은 것은 그대로 준다 ")
    void alreadyGone() {
        SoldOut s = new SoldOut("S-S", "Black", "S", 0L, LocalDate.of(2026, 12, 24)), m = new SoldOut("S-M", "Black", "M", 10L, LocalDate.of(2027, 1, 3)), l = new SoldOut("S-L", "Black", "L", 452L, LocalDate.of(2028, 3, 20));
        Scenario plan = new Scenario(20, 30, new BigDecimal("2.6"), 2_683_200, 103_200, new BigDecimal("4.0"), 670_800, 2_000_000L, new BigDecimal("25.0"), true, null, List.of(), s, List.of(l, s, m), List.of());
        java.util.function.LongFunction<Rows> with = left -> {
            View v = view(new Base(2_580_000, 0, 0, null), List.of(plan));
            when(service.product(7, "MW26FWJK102", null, null, List.of(new Assumption(20, 30)), null)).thenReturn(new View(v.styleNo(), v.styleNm(), v.from(), v.to(), v.days(), v.readAt(), null, v.actual(), v.base(), v.scenarios(),
                    List.of(new SizeRow("S-S", "Black", "S", 1, left), new SizeRow("S-M", "Black", "M", 1, 5L), new SizeRow("S-L", "Black", "L", 1, 45L), new SizeRow("S-XL", "Black", "XL", 0, 0L)), v.notes()));
            return run("simulate_product", call("20% 할인하고 주문이 30% 늘면?", "styleNo", "MW26FWJK102", "discountRt", 20, "qtyChangeRt", 30));
        };
        Rows gone = with.apply(0), little = with.apply(1);
        assertThat(gone.rows().getFirst()).containsEntry("firstSoldOut", "Black / M").containsEntry("firstSoldOutDt", "2027-01-03");
        assertThat(gone.conditions().get("note").toString()).contains("이미 재고가 없는 사이즈: Black / S.").doesNotContain("XL");
        assertThat(little.rows().getFirst()).containsEntry("firstSoldOut", "Black / S").containsEntry("firstSoldOutDt", "2026-12-24");
        assertThat(little.conditions().get("note").toString()).doesNotContain("이미 재고가 없는");
    }

    @Test
    @DisplayName("안 셋을 한 번에: 줄마다 어느 안인지 있고, 첫째 안과의 차이는 서버가 뺀다")
    void threePlans() {
        when(service.sales(null, null, List.of(new Assumption(20, 30), new Assumption(30, 50), new Assumption(0, -10)), null))
                .thenReturn(view(new Base(2_580_000, 0, 0, null), List.of(scenario(20, 30, 2_683_200, "25.0"), scenario(30, 50, 2_709_000, "42.9"), scenario(0, -10, 2_322_000, "0.0"))));
        Rows r = run("simulate_sales", call("20% 할인에 30% 늘 때, 30% 할인에 50% 늘 때, 할인 없이 10% 줄 때를 견줘 줘", "discountRt", 20, "qtyChangeRt", 30, "discountRtB", 30, "qtyChangeRtB", 50, "discountRtC", 0, "qtyChangeRtC", -10));
        assertThat(r.totalCnt()).isEqualTo(3);
        assertThat(r.rows()).extracting(m -> m.get("plan")).containsExactly("첫째 안", "둘째 안", "셋째 안");
        assertThat(r.rows()).extracting(m -> m.get("fromFirstPlanAmt")).containsExactly(null, 25_800L, -361_200L);
        assertThat(r.conditions().get("note").toString()).doesNotContain("찾지 못한", "말하지 않은");
    }

    @Test
    @DisplayName("할인율만 말했으면 예상 금액을 지어내지 않고 주문이 그대로일 때의 금액과 필요한 주문 증가를, 주문량만 말했으면 지금 판매가 그대로, 아무것도 말하지 않았으면 실적과 재고만")
    void partial() {
        when(service.product(7, "MW26FWJK102", null, null, List.of(new Assumption(20, 0)), null)).thenReturn(view(new Base(2_580_000, 0, 0, null), List.of(scenario(20, 0, 2_064_000, "25.0"))));
        Rows discount = run("simulate_product", call("MW26FWJK102를 20% 할인하면 어떨까?", "styleNo", "MW26FWJK102", "discountRt", 20));
        assertThat(discount.rows()).singleElement().satisfies(m -> assertThat(m).containsEntry("discountRt", 20).containsEntry("breakEvenRt", new BigDecimal("25.0")).containsEntry("qtyChangeRt", null).containsEntry("projectedSalesAmt", null)
                .containsEntry("salesDiffAmt", null).containsEntry("stockLimitedAmt", null).containsEntry("firstSoldOut", null).containsEntry("sameQtySalesAmt", 2_064_000L).containsKey("sameQtyDiffAmt").doesNotContainKey("sameQtyAfterCostAmt"));
        assertThat(discount.conditions().get("note").toString()).contains("주문이 그대로라고 가정한 금액", "예측이 아니다");

        when(service.product(7, "MW26FWJK102", null, null, List.of(new Assumption(0, 30)), null)).thenReturn(view(new Base(2_580_000, 0, 0, null), List.of(scenario(0, 30, 3_354_000, "0.0"))));
        Rows qty = run("simulate_product", call("주문이 30% 늘면 재고가 버텨?", "styleNo", "MW26FWJK102", "qtyChangeRt", 30));
        assertThat(qty.rows()).singleElement().satisfies(m -> assertThat(m).containsEntry("projectedSalesAmt", 3_354_000L).doesNotContainKey("sameQtySalesAmt").containsEntry("discountRt", null).containsEntry("breakEvenRt", null).containsEntry("firstSoldOut", "Black / M"));
        assertThat(qty.conditions().get("note").toString()).contains("지금 판매가 그대로");

        when(service.product(7, "MW26FWJK102", null, null, List.of(new Assumption(0, 0)), null)).thenReturn(view(new Base(2_580_000, 0, 0, null), List.of(scenario(0, 0, 2_580_000, "0.0"))));
        Rows bare = run("simulate_product", call("이 상품 재고 언제 떨어져?", "styleNo", "MW26FWJK102"));
        assertThat(bare.rows()).singleElement().satisfies(m -> assertThat(m).containsEntry("plan", "가정 없음").containsEntry("projectedSalesAmt", null).containsEntry("firstSoldOut", "Black / M"));
        assertThat(bare.summary()).containsEntry("soldQty", 2L);
        assertThat(bare.conditions().get("note").toString()).contains("판매 속도가 이어진다고 가정");
    }

    @Test
    @DisplayName("순위로 말한 상품: 서버가 찾은 품번을 찾은 기간 그대로 계산하고, 몇 위로 찾았는지 적는다. 분류와 함께면 그 분류 안에서, 없으면 0건, 품번과 함께면 거절")
    void topSeller() {
        LocalDate from = LocalDate.of(2026, 11, 1), to = LocalDate.of(2026, 11, 30);
        when(service.top(true, 1, null, from, to)).thenReturn(new SimulationService.Top("MW26FWJK102", "Blazer", from, to, 2, 2_580_000, true));
        when(service.product(7, "MW26FWJK102", from, to, List.of(new Assumption(10, 20)), 40)).thenReturn(view(new Base(2_580_000, 0, 0, null), List.of(scenario(10, 20, 2_786_400, "11.1"))));
        Rows r = run("simulate_product", call("11월에 가장 많이 팔린 상품의 가격을 10% 내리고 주문이 20% 늘면? 원가율 40%", "topBy", "QTY", "from", from, "to", to, "discountRt", 10, "qtyChangeRt", 20, "costRt", 40));
        assertThat(r.rows()).singleElement().satisfies(m -> assertThat(m).containsEntry("projectedSalesAmt", 2_786_400L));
        assertThat(r.conditions()).containsEntry("styleNo", "MW26FWJK102").containsEntry("styleNm", "Blazer").doesNotContainKey("category");
        assertThat(r.conditions().get("found").toString()).contains("판매 수량 1위").doesNotContain("안에서만");

        when(service.top(false, 2, "아우터", null, null)).thenReturn(new SimulationService.Top("MW26FWJK102", "Blazer", FROM, TO, 2, 2_580_000, false));
        when(service.product(7, "MW26FWJK102", FROM, TO, List.of(new Assumption(10, 0)), null)).thenReturn(view(new Base(2_580_000, 0, 0, null), List.of(scenario(10, 0, 2_322_000, "11.1"))));
        Rows second = run("simulate_product", call("아우터 매출 2위를 10% 내리면?", "topBy", "AMT", "topRank", 2, "category", "아우터", "discountRt", 10));
        assertThat(second.rows()).singleElement().satisfies(m -> assertThat(m).containsEntry("sameQtySalesAmt", 2_322_000L));
        assertThat(second.conditions().get("found").toString()).contains("아우터에서 판매 금액 2위", "안에서만");

        assertThat(run("simulate_product", call("", "topBy", "QTY", "topRank", 99, "discountRt", 10)).rows()).isEmpty();
        assertThatThrownBy(() -> run("simulate_product", call("", "topBy", "QTY", "styleNo", "MW26FWJK102", "discountRt", 10))).hasMessageContaining("품번과 순위");
    }

    @Test
    @DisplayName("둘째 안만 할인율뿐이면 그 안만 예상 금액과 차이가 빈다. 첫째 안의 금액을 모르면 차이도 없다")
    void mixedPlans() {
        when(service.sales(null, null, List.of(new Assumption(20, 30), new Assumption(30, 0)), null)).thenReturn(view(new Base(2_580_000, 0, 0, null), List.of(scenario(20, 30, 2_683_200, "25.0"), scenario(30, 0, 1_806_000, "42.9"))));
        assertThat(run("simulate_sales", call("", "discountRt", 20, "qtyChangeRt", 30, "discountRtB", 30)).rows()).extracting(m -> m.get("projectedSalesAmt")).containsExactly(2_683_200L, null);
        when(service.sales(null, null, List.of(new Assumption(30, 0), new Assumption(20, 30)), null)).thenReturn(view(new Base(2_580_000, 0, 0, null), List.of(scenario(30, 0, 1_806_000, "42.9"), scenario(20, 30, 2_683_200, "25.0"))));
        assertThat(run("simulate_sales", call("", "discountRt", 30, "discountRtB", 20, "qtyChangeRtB", 30)).rows()).extracting(m -> m.get("fromFirstPlanAmt")).containsOnlyNulls();
    }

    @Test
    @DisplayName("금액 할인과 목표: 말한 금액 그대로 서비스에 넘기고, 필요한 주문은 예상이 아니라고 적는다. 할인이나 목표를 두 가지로 말한 안은 받지 않는다")
    void amountsAndTarget() {
        Scenario s = new Scenario(0, 0, new BigDecimal("2.0"), 2_520_000, -60_000, new BigDecimal("-2.3"), 60_000, null, new BigDecimal("2.4"), true, null, List.of(), null, List.of(), List.of(), new BigDecimal("2520000"));
        when(service.product(7, "MW26FWJK102", null, null, List.of(new Assumption(0, 0, 30_000L, null)), null)).thenReturn(view(new Base(2_580_000, 0, 0, null), List.of(s)));
        Rows r = run("simulate_product", call("3만원 깎고 매출을 10% 올리려면?", "styleNo", "MW26FWJK102", "cutAmt", 30_000, "targetSalesRt", 10));
        assertThat(r.rows()).singleElement().satisfies(m -> assertThat(m).containsEntry("cutAmt", 30_000).containsEntry("discountRt", null).containsEntry("projectedSalesAmt", null).containsEntry("breakEvenRt", new BigDecimal("2.4"))
                .containsEntry("targetAmt", 2_838_000L).containsEntry("neededQtyChangeRt", new BigDecimal("12.6")).containsEntry("neededQty", 3L));
        assertThat(r.conditions().get("note").toString()).contains("예상이 아니다", "28일").doesNotContain("찾지 못한");
        assertThat(run("simulate_product", call("", "styleNo", "MW26FWJK102", "cutAmt", 30_000, "targetSalesManwon", 252)).rows().getFirst()).containsEntry("targetAmt", 2_520_000L).containsEntry("neededQty", 2L);
        assertThat(SimulationTools.unsaid(call("99,000원에 팔면", "setPriceAmt", 99_000))).isNull();
        assertThat(SimulationTools.unsaid(call("13만원에 팔면", "setPriceAmt", 30_000))).contains("새 판매가 30,000원");
        assertThatThrownBy(() -> run("simulate_product", call("", "styleNo", "MW26FWJK102", "cutAmt", 30_000, "discountRt", 10))).isInstanceOf(AiTool.BadArgument.class);
        assertThatThrownBy(() -> run("simulate_product", call("", "styleNo", "MW26FWJK102", "cutAmt", 30_000, "targetSalesRt", 10, "targetSalesManwon", 1))).isInstanceOf(AiTool.BadArgument.class);
    }

    @Test
    @DisplayName("가정은 어느 것도 필수가 아니고, 원가율은 도구 기록에 남기지 않는다")
    void params() {
        assertThat(new SimulationTools(service).all()).allSatisfy(t -> {
            assertThat(t.requiredParams()).isEmpty();
            assertThat(t.params()).filteredOn(p -> p.name().startsWith("costRt")).hasSize(3).allSatisfy(p -> assertThat(p.kept()).isFalse());
        });
    }
}
