package com.shop.settlement;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RevenueWaivedRefundTest {
    @Test
    @DisplayName("반품에서 다시 받은 배송비를 뒤 환불로 돌려주면 원래 배송비 행을 가리켜 한 번만 차감한다")
    void refundRebilledFee() {
        RevenueReturnsTest t = new RevenueReturnsTest();
        var item = t.item(8, 10000, 0, 0, 3);
        t.event("DELIVERED", 1, item, RevenueReturnsTest.DAY);
        assertThat(t.run()).isOne();
        var first = t.back(item, 1, RevenueReturnsTest.DAY.plusDays(1));
        first.waivedDeliveryFeeAmt = 3000;
        assertThat(t.run()).isEqualTo(2);
        assertThat(t.net()).isEqualTo(23000);
        var second = t.back(item, 1, RevenueReturnsTest.DAY.plusDays(2));
        second.deliveryFeeRefundAmt = 3000;
        assertThat(t.run()).isEqualTo(2);
        assertThat(t.net()).isEqualTo(10000);
        var rebill = t.ledger.stream().filter(l -> "DELIVERY_FEE:WAIVED:7".equals(l.ledgerKeyVal)).findFirst().orElseThrow();
        var refund = t.ledger.stream().filter(l -> "WAIVED_REBILL".equals(l.feeTypeCd) && l.netRevenueAmt < 0).findFirst().orElseThrow();
        assertThat(refund.originalRevenueLedgerId).isEqualTo(rebill.revenueLedgerId);
        assertThat(refund.netRevenueAmt).isEqualTo(-3000);
        assertThat(refund.supplyRevenueAmt + refund.vatAmt).isEqualTo(-3000);
        assertThat(t.run()).isZero();
        t.back(item, 1, RevenueReturnsTest.DAY.plusDays(3));
        assertThat(t.run()).isOne();
        assertThat(t.net()).isZero();
    }

    // ---------------------------------------------------------------- 결품과 구매 확정 전 미수령 (: 상세 없음)

    static final LocalDateTime DAY = RevenueReturnsTest.DAY;

    /** 코트 351,820원. sent는 두 벌을 배송, other는 qty벌. 첫 반품에서 3,000원을 뺀 데까지 */
    private static RevenueReturnsTest afterChange(int qty) {
        RevenueReturnsTest t = new RevenueReturnsTest();
        var sent = t.item(8, 351820, 0, 0, 2);
        t.item(9, 351820, 0, 0, qty);
        t.event("DELIVERED", 1, sent, DAY);
        t.back(sent, 1, DAY.plusDays(1)).waivedDeliveryFeeAmt = 3000;   // 환불 요청 91
        return t;
    }

    private static long vat(RevenueReturnsTest t) { return t.ledger.stream().mapToLong(l -> l.vatAmt).sum(); }

    @Test
    @DisplayName("변심 뒤 결품: 결품 환불 354,820원의 3,000원만 앞에서 뺀 배송비 줄을 가리켜 되돌리고, 마지막 반품까지 끝나면 매출과 부가세가 0원. 다시 돌려도 늘지 않음")
    void shortageAfterChange() {
        RevenueReturnsTest t = afterChange(1);
        t.run();
        assertThat(t.net()).isEqualTo(354820);
        t.shortage(200, t.items.get(1), 1, 354820, DAY.plusDays(2));
        assertThat(t.run()).isOne();
        var back = t.ledger.getLast();
        assertThat(back.ledgerKeyVal).isEqualTo("FEE_REFUND:102:200");
        assertThat(back.originalRevenueLedgerId).isEqualTo(102);
        assertThat(t.ledger.get(2).ledgerKeyVal).isEqualTo("DELIVERY_FEE:WAIVED:7");
        assertThat(t.net()).isEqualTo(351820);
        assertThat(t.run()).isZero();
        t.back(t.items.getFirst(), 1, DAY.plusDays(3));
        assertThat(t.run()).isOne();
        assertThat(t.net()).isZero();
        assertThat(vat(t)).isZero();
        assertThat(t.run()).isZero();
        assertThat(t.notices).isEmpty();
    }

    @Test
    @DisplayName("한 번에 몰아 넣어도 처리마다 넣은 것과 원장이 같다")
    void sameLedgerWhenLate() {
        RevenueReturnsTest a = afterChange(1), b = afterChange(1);
        a.run();
        for (RevenueReturnsTest t : java.util.List.of(a, b)) t.shortage(200, t.items.get(1), 1, 354820, DAY.plusDays(2));
        a.run();
        for (RevenueReturnsTest t : java.util.List.of(a, b)) {
            t.back(t.items.getFirst(), 1, DAY.plusDays(3));
            t.run();
        }
        assertThat(b.net()).isEqualTo(a.net()).isZero();
        assertThat(b.rows(0).stream().sorted().toList()).isEqualTo(a.rows(0).stream().sorted().toList());
    }

    @Test
    @DisplayName("결품이 먼저면 빼지 않았으므로 되돌릴 것도 없다")
    void shortageFirst() {
        RevenueReturnsTest t = new RevenueReturnsTest();
        var sent = t.item(8, 351820, 0, 0, 2);
        var other = t.item(9, 351820, 0, 0, 1);
        t.shortage(90, other, 1, 351820, DAY.minusDays(1));
        t.event("DELIVERED", 1, sent, DAY);
        t.back(sent, 1, DAY.plusDays(1));
        t.back(sent, 1, DAY.plusDays(2));
        assertThat(t.run()).isEqualTo(3);
        assertThat(t.net()).isZero();
        assertThat(t.ledger).noneMatch(l -> l.feeTypeCd != null);
    }

    @Test
    @DisplayName("세 벌 중 한 벌만 결품이라 상품이 남아도 그때 3,000원을 되돌리고, 나머지가 결품으로 끝나도 다시 되돌리지 않음")
    void partlyShort() {
        RevenueReturnsTest t = afterChange(3);
        var other = t.items.get(1);
        other.discountAmt = 1;   // 1,055,459원 ÷ 3 = 351,819.67원, 버림
        t.shortage(200, other, 1, 351819 + 3000, DAY.plusDays(2));
        t.run();
        assertThat(t.rows(3)).containsExactly("FEE_REFUND:102:200 0 -3000");
        t.shortage(201, other, 2, 1055459 - 351819, DAY.plusDays(3));
        assertThat(t.run()).isZero();
        assertThat(t.net()).isEqualTo(351820);
    }

    @Test
    @DisplayName("결제 금액과 적립금의 몫을 따로 버린 부분 결품: 합쳐 나눈 값보다 1원 적게 환불해도 원장에는 뺀 3,000원 그대로 되돌리고, 끝나면 나머지까지 맞음")
    void partlyShortWithPoints() {
        RevenueReturnsTest t = afterChange(3);
        var other = t.items.get(1);
        other.unitPriceAmt = 10000;
        other.discountAmt = 999;
        other.pointAmt = 500;   // 결제 28,501원 ÷ 3 = 9,500.33, 적립금 500원 ÷ 3 = 166.67. 따로 버리면 9,666원, 합쳐 나누면 9,667원
        t.shortage(200, other, 1, 9500 + 166 + 3000, DAY.plusDays(2));
        t.run();
        assertThat(t.rows(3)).containsExactly("FEE_REFUND:102:200 0 -3000");
        t.shortage(201, other, 2, 29001 - 9666, DAY.plusDays(3));
        assertThat(t.run()).isZero();
        assertThat(t.net()).isEqualTo(351820);
    }

    @Test
    @DisplayName("변심보다 앞선 결품 환불이 아니라 뺀 뒤의 환불에 적는다")
    void laterRefundGetsTheFee() {
        RevenueReturnsTest t = afterChange(1);
        t.items.get(1).orderQty = 2;
        t.shortage(90, t.items.get(1), 1, 351820, DAY);   // 뺀 반품의 환불 요청 91보다 앞
        t.shortage(200, t.items.get(1), 1, 354820, DAY.plusDays(2));
        t.run();
        assertThat(t.rows(3)).containsExactly("FEE_REFUND:102:200 0 -3000");
    }

    @Test
    @DisplayName("상세의 돌려준 배송비 7,000원(뺐던 3,000 + 처음 낸 도서산간 4,000)은 뺀 줄에서 3,000, 도서산간 줄에서 4,000을 되돌림")
    void remoteAreaTogetherInDetail() {
        RevenueReturnsTest t = remote();
        var last = t.back(t.items.getFirst(), 1, DAY.plusDays(2));
        last.deliveryFeeRefundAmt = 7000;
        t.run();
        assertThat(t.rows(5)).containsExactlyInAnyOrder("FEE_REFUND:103:92 0 -3000", "FEE_REFUND:101:92 0 -4000");
        assertThat(t.net()).isZero();
        assertThat(vat(t)).isZero();
        assertThat(t.run()).isZero();
    }

    /** 두 벌 배송(기본 배송비 면제, 도서산간 4,000원은 냄), 한 벌 변심에서 3,000원을 뺌. 줄: 100 인식, 101 도서산간, 102 반품, 103 다시 받은 배송비 */
    private static RevenueReturnsTest remote() {
        RevenueReturnsTest t = new RevenueReturnsTest();
        t.order.baseDeliveryFeeAmt = t.order.deliveryFeeDiscountAmt = 3000;
        t.order.remoteAreaDeliveryFeeAmt = 4000;
        var sent = t.item(8, 351820, 0, 0, 2);
        t.event("DELIVERED", 1, sent, DAY);
        t.back(sent, 1, DAY.plusDays(1)).waivedDeliveryFeeAmt = 3000;
        return t;
    }

    @Test
    @DisplayName("도서산간비를 낸 주문의 결품: 3,000원만 돌려주면 도서산간 줄은 그대로, 7,000원이면 둘 다 되돌림. 그 밖의 금액은 멈춤")
    void remoteAreaWithShortage() {
        for (long fee : new long[]{3000, 7000}) {
            RevenueReturnsTest t = remote();
            t.shortage(200, t.item(9, 351820, 0, 0, 1), 1, 351820 + fee, DAY.plusDays(2));
            t.run();
            assertThat(t.ledger.stream().filter(l -> "REMOTE_AREA".equals(l.feeTypeCd)).mapToLong(l -> l.netRevenueAmt).sum()).isEqualTo(fee == 7000 ? 0 : 4000);
            assertThat(t.ledger.stream().filter(l -> "WAIVED_REBILL".equals(l.feeTypeCd)).mapToLong(l -> l.netRevenueAmt).sum()).isZero();
            assertThat(t.run()).isZero();
        }
        for (long wrong : new long[]{-1, 2999, 3001, 4000, 7001}) {
            RevenueReturnsTest t = remote();
            t.shortage(200, t.item(9, 351820, 0, 0, 1), 1, 351820 + wrong, DAY.plusDays(2));
            assertThatThrownBy(t::run).as("" + wrong).isInstanceOf(RevenueService.UnclearException.class).hasMessageContaining("설명되지 않는 환불");
        }
    }

    @Test
    @DisplayName("상품이 남은 결품도 상품 값이나 뺀 배송비로 설명되지 않으면 멈추고, 상세에서 이미 돌려준 3,000원을 또 돌려준 것도 멈춘다")
    void stillStops() {
        RevenueReturnsTest t = afterChange(3);
        t.shortage(200, t.items.get(1), 1, 351820 + 1500, DAY.plusDays(2));
        assertThatThrownBy(t::run).isInstanceOf(RevenueService.UnclearException.class).hasMessageContaining("설명되지 않는 환불");

        RevenueReturnsTest twice = afterChange(1);
        twice.back(twice.items.getFirst(), 1, DAY.plusDays(2)).deliveryFeeRefundAmt = 3000;
        twice.shortage(200, twice.items.get(1), 1, 354820, DAY.plusDays(3));
        assertThatThrownBy(twice::run).isInstanceOf(RevenueService.UnclearException.class).hasMessageContaining("설명되지 않는 환불");
    }

    @Test
    @DisplayName("환불한 날에 빼는 정책: 뺀 반품이나 결품의 환불이 끝나기 전에는 되돌리지 않고, 끝나면 한 번 되돌림")
    void onRefundDay() {
        RevenueReturnsTest t = afterChange(1);
        var cut = t.details.getFirst();
        cut.refundedAt = null;
        var r = t.shortage(200, t.items.get(1), 1, 354820, DAY.plusDays(2));
        r.completedAt = DAY.plusDays(3);
        assertThat(t.run(true)).as("배송 완료만").isOne();
        cut.refundedAt = DAY.plusDays(4);
        r.completedAt = null;
        assertThat(t.run(true)).as("반품과 뺀 배송비").isEqualTo(2);
        r.completedAt = DAY.plusDays(5);
        assertThat(t.run(true)).isOne();
        assertThat(t.net()).isEqualTo(351820);
        assertThat(t.run(true)).isZero();
    }
}
