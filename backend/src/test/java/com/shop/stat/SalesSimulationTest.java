package com.shop.stat;

import com.shop.stat.service.SalesSimulation;
import com.shop.stat.service.SalesSimulation.Assumption;
import com.shop.stat.service.SalesSimulation.Outcome;
import com.shop.stat.service.SalesSimulation.Result;
import com.shop.stat.service.SalesSimulation.Sku;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 정답은 2장과 9장: 서비스 코드와 따로 만든 계산기와 손풀이로 구했다 */
class SalesSimulationTest {

    private static Sku sku(long id, long sold, Integer price, long extra, long stock) { return new Sku(id, sold, price == null ? null : price.longValue(), extra, stock); }

    private static Outcome run(int discount, int change, Integer cost, long days, Sku... skus) { return SalesSimulation.product(List.of(skus), days, List.of(new Assumption(discount, change)), cost); }

    private static void check(Outcome o, long base, long projected, long given, long diff, Long byStock, String breakEven, Long... days) {
        Result r = o.results().getFirst();
        assertThat(o.base().amt()).isEqualTo(base);
        assertThat(r.projectedAmt()).isEqualTo(projected);
        assertThat(r.discountGivenAmt()).isEqualTo(given);
        assertThat(r.diffAmt()).isEqualTo(diff);
        assertThat(r.stockLimitedAmt()).isEqualTo(byStock);
        assertThat(r.breakEvenRt()).isEqualByComparingTo(new BigDecimal(breakEven));
        assertThat(r.soldOut()).extracting(SalesSimulation.SoldOut::days).containsExactly(days);
    }

    @Test
    @DisplayName("T1·T2: 20% 할인하고 30% 더 팔리는 예와, 매출이 그대로인 25%")
    void basic() {
        check(run(20, 30, null, 28, sku(1, 4, 260_000, 0, 211)), 1_040_000, 1_081_600, 270_400, 41_600, 1_081_600L, "25.0", 1136L);
        check(run(20, 25, null, 28, sku(1, 4, 260_000, 0, 211)), 1_040_000, 1_040_000, 260_000, 0, 1_040_000L, "25.0", 1181L);
    }

    @Test
    @DisplayName("T3·T8: 재고가 모자라면 수요대로의 금액과 재고로 팔 수 있는 금액이 다르다. 재고가 0이면 0원이고 오늘 떨어진 것이다")
    void stock() {
        check(run(20, 30, null, 28, sku(1, 8, 100_000, 0, 4), sku(2, 2, 100_000, 0, 20)), 1_000_000, 1_040_000, 260_000, 40_000, 528_000L, "25.0", 10L, 215L);
        check(run(10, 50, null, 28, sku(1, 4, 100_000, 0, 0)), 400_000, 540_000, 60_000, 140_000, 0L, "11.1", 0L);
    }

    @Test
    @DisplayName("T4·T5: 지난 금액이 아니라 지금 판매가로 다시 곱한 값이 기준이다. 가정이 모두 0이면 차이도 0이다")
    void currentPrice() {
        check(run(20, 0, null, 28, sku(1, 10, 160_000, 0, 100)), 1_600_000, 1_280_000, 320_000, -320_000, 1_280_000L, "25.0", 280L);
        check(run(0, 0, null, 28, sku(1, 10, 160_000, 0, 100)), 1_600_000, 1_600_000, 0, 0, 1_600_000L, "0.0", 280L);
    }

    @Test
    @DisplayName("T6: 사이즈 추가 금액은 할인하지 않는다. 그래서 본전이 되는 주문 증가도 25%가 아니다")
    void extraPrice() { check(run(20, 0, null, 28, sku(1, 1, 160_000, 0, 10), sku(2, 1, 160_000, 10_000, 10)), 330_000, 266_000, 64_000, -64_000, 266_000L, "24.1", 280L, 280L); }

    @Test
    @DisplayName("T7·T9: 이제 팔지 않는 사이즈는 빼고 몇 장인지 알린다. 판매가 없으면 0원이 아니라 계산하지 않는다")
    void notSelling() {
        Outcome o = run(10, 0, null, 28, sku(1, 4, 100_000, 0, 10), sku(2, 6, null, 0, 5));
        check(o, 400_000, 360_000, 40_000, -40_000, 360_000L, "11.1", 70L);
        assertThat(o.base().droppedQty()).isEqualTo(6);
        assertThat(run(10, 0, null, 28, sku(1, 0, 100_000, 0, 10)).base()).isNull();
        assertThat(run(10, 0, null, 28, sku(2, 6, null, 0, 5)).results()).isEmpty();
        assertThat(SalesSimulation.total(0, 0, List.of(new Assumption(10, 0)), null).base()).isNull();
    }

    @Test
    @DisplayName("T10: 원가율은 지금 판매가 대비다. 할인해도 한 장의 원가는 그대로라 같은 매출이면 남는 금액이 준다")
    void cost() {
        Outcome o = SalesSimulation.total(10, 1_000_000, List.of(new Assumption(20, 25)), 35);
        assertThat(o.base().afterCostAmt()).isEqualTo(650_000);
        assertThat(o.results().getFirst()).satisfies(r -> {
            assertThat(r.projectedAmt()).isEqualTo(1_000_000);
            assertThat(r.afterCostAmt()).isEqualTo(562_500);
            assertThat(r.stockLimitedAmt()).isNull();
            assertThat(r.soldOut()).isEmpty();
        });
        assertThat(SalesSimulation.total(10, 1_000_000, List.of(new Assumption(20, 25)), null).base().afterCostAmt()).isNull();
    }

    @Test
    @DisplayName("T11~T15: 끝값, 1원 단위 반올림, 7일 실적")
    void edges() {
        check(run(90, 500, null, 28, sku(1, 4, 260_000, 0, 211)), 1_040_000, 624_000, 5_616_000, -416_000, 624_000L, "900.0", 246L);
        check(run(0, -90, null, 28, sku(1, 4, 260_000, 0, 211)), 1_040_000, 104_000, 0, -936_000, 104_000L, "0.0", 14_770L);
        check(run(15, 7, null, 28, sku(1, 3, 99_999, 0, 10)), 299_997, 272_847, 48_150, -27_150, 272_847L, "17.6", 87L);
        Outcome two = run(20, 30, null, 28, sku(1, 1, 1_290_000, 0, 29), sku(2, 1, 1_290_000, 0, 21));
        check(two, 2_580_000, 2_683_200, 670_800, 103_200, 2_683_200L, "25.0", 624L, 452L);
        assertThat(two.results().getFirst().projectedQty()).isEqualByComparingTo("2.6");
        assertThat(run(0, 0, null, 7, sku(1, 7, 100_000, 0, 10)).results().getFirst().soldOut().getFirst().days()).isEqualTo(10);
    }

    @Test
    @DisplayName("재고를 하나라도 볼 수 없으면 재고로 팔 수 있는 금액을 비운다. 기간에 안 팔린 사이즈의 소진일을 지어내지 않는다")
    void unknownStock() {
        Outcome o = run(20, 0, null, 28, sku(1, 1, 100_000, 0, 10), new Sku(2, 1, 100_000L, 0, null));
        assertThat(o.results().getFirst().stockLimitedAmt()).isNull();
        assertThat(o.results().getFirst().soldOut()).extracting(SalesSimulation.SoldOut::days).containsExactly(280L, null);
        assertThat(run(20, 0, null, 28, sku(1, 1, 100_000, 0, 10), sku(2, 0, 100_000, 0, 9)).results().getFirst().soldOut().get(1).days()).isNull();
    }

    @Test
    @DisplayName("받은 값과 덜 받은 값을 더하면 할인하지 않고 판 금액이다 (추가 금액이 있어도 1원 안)")
    void addsUp() {
        for (int d : new int[]{0, 1, 15, 33, 90}) for (int c : new int[]{-90, -7, 0, 13, 500}) {
            Outcome o = run(d, c, null, 28, sku(1, 3, 99_990, 0, 10), sku(2, 7, 99_990, 5_010, 10)), full = run(0, c, null, 28, sku(1, 3, 99_990, 0, 10), sku(2, 7, 99_990, 5_010, 10));
            assertThat(o.results().getFirst().projectedAmt() + o.results().getFirst().discountGivenAmt()).isBetween(full.results().getFirst().projectedAmt() - 1, full.results().getFirst().projectedAmt() + 1);
        }
    }

    @Test
    @DisplayName("지금 재고가 모두 팔린다고 할 때의 금액: 판매가 없던 사이즈도 넣고, 주문량의 가정과 상관없다. 재고를 볼 수 없으면 비운다 (HACDS)")
    void sellOut() {
        for (int change : new int[]{-90, 0, 500})
            assertThat(run(60, change, null, 28, sku(1, 9, 1_350_000, 0, 3), sku(2, 0, 1_350_000, 10_000, 2), sku(3, 1, null, 0, 5)).results().getFirst().sellOut())
                    .containsExactly(new SalesSimulation.SellOut(1, 3L, 1_620_000L), new SalesSimulation.SellOut(2, 2L, 1_100_000L));
        assertThat(SalesSimulation.product(List.of(new Sku(1, 1, 100_000L, 0, null)), 28, List.of(new Assumption(0, 0)), null).results().getFirst().sellOut()).containsExactly(new SalesSimulation.SellOut(1, null, null));
    }

    @Test
    @DisplayName("할인율 0~90%, 주문량 변화 -90~500% 밖은 받지 않는다")
    void range() {
        for (int[] a : new int[][]{{-1, 0}, {91, 0}, {0, -91}, {0, 501}}) assertThatThrownBy(() -> new Assumption(a[0], a[1])).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("금액으로 말한 할인: 컬러마다 값이 달라도 한 장에 3만원을 깎거나 같은 값에 판다. 추가 금액은 그대로다. 손풀이")
    void byAmount() {
        // 10만원 3장 + 20만원 1장(추가 1만원) = 510,000. 3만원씩 깎으면 7만×3 + 18만 = 390,000 → 두 배면 780,000, 할인으로 덜 받는 돈 3만×4×2
        Sku[] skus = {sku(1, 3, 100_000, 0, 100), sku(2, 1, 200_000, 10_000, 100)};
        Result cut = SalesSimulation.product(List.of(skus), 28, List.of(new Assumption(0, 100, 30_000L, null)), null).results().getFirst();
        assertThat(List.of(cut.projectedAmt(), cut.diffAmt(), cut.discountGivenAmt())).containsExactly(780_000L, 270_000L, 240_000L);
        assertThat(cut.breakEvenRt()).isEqualByComparingTo("30.8");   // 510,000 ÷ 390,000
        // 모두 9만9천원이면 99,000×4 + 10,000 = 406,000
        Result set = SalesSimulation.product(List.of(skus), 28, List.of(new Assumption(0, 0, null, 99_000L)), null).results().getFirst();
        assertThat(set.projectedAmt()).isEqualTo(406_000);
        // 10만원에서 2만원은 20%와 같다
        assertThat(SalesSimulation.product(List.of(skus[0]), 28, List.of(new Assumption(0, 30, 20_000L, null)), 40).results().getFirst()).usingRecursiveComparison().ignoringFields("assumption").withEqualsForType((a, b) -> a.compareTo(b) == 0, BigDecimal.class)
                .isEqualTo(run(20, 30, 40, 28, skus[0]).results().getFirst());
        assertThat(List.of(SalesSimulation.fits(99_000, new Assumption(0, 0, null, 99_000L)), SalesSimulation.fits(98_000, new Assumption(0, 0, null, 99_000L)), SalesSimulation.fits(30_000, new Assumption(0, 0, 30_000L, null)))).containsExactly(true, false, false);
        for (Runnable bad : List.<Runnable>of(() -> new Assumption(10, 0, 1_000L, null), () -> new Assumption(0, 0, 1_000L, 2_000L), () -> new Assumption(0, 0, 0L, null))) assertThatThrownBy(bad::run).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("목표에서 거꾸로: 필요한 주문 변화를 다시 넣으면 목표 금액이 나온다. 수량은 모자라지 않게 올린다")
    void needed() {
        Result r = run(20, 0, null, 28, sku(1, 10, 100_000, 0, 100)).results().getFirst();   // 기준 1,000,000, 할인 뒤 800,000
        SalesSimulation.Needed n = SalesSimulation.needed(r.sameQtyAmt(), 10, new BigDecimal("1100000"));
        assertThat(n.changeRt()).isEqualByComparingTo("37.5");
        assertThat(n.qty()).isEqualTo(14);   // 13.75장
        assertThat(SalesSimulation.needed(r.sameQtyAmt(), 10, new BigDecimal("1000000")).changeRt()).isEqualByComparingTo(r.breakEvenRt());
        assertThat(SalesSimulation.needed(r.sameQtyAmt(), 10, new BigDecimal("400000")).changeRt()).isEqualByComparingTo("-50");
    }

    @Test
    @DisplayName("원가율: 안마다 다르게 넣을 수 있고, 원가를 뺀 금액이 그대로이려면 필요한 주문 증가를 거꾸로 구한다. 새 판매가가 원가보다 높지 않으면 닿을 수 없다")
    void costs() {
        List<Result> r = SalesSimulation.total(2, 2_580_000, List.of(new Assumption(20, 30), new Assumption(20, 30, null, null, 45), new Assumption(70, 0)), 35).results();
        assertThat(r.getFirst().cost()).isEqualTo(new SalesSimulation.Cost(35, 1_509_300, -167_700, new java.math.BigDecimal("44.4")));
        assertThat(r.getFirst().afterCostAmt()).isEqualTo(1_509_300);
        assertThat(r.get(1).cost()).isEqualTo(new SalesSimulation.Cost(45, 1_173_900, -245_100, new java.math.BigDecimal("57.1")));
        assertThat(r.get(2).cost().breakEvenRt()).isNull();
        assertThat(SalesSimulation.total(2, 2_580_000, List.of(new Assumption(20, 30)), null).results().getFirst().cost()).isNull();
        assertThatThrownBy(() -> new Assumption(20, 30, null, null, 100)).isInstanceOf(IllegalArgumentException.class);
    }
}
