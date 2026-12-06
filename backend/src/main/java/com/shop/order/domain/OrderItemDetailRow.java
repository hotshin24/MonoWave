package com.shop.order.domain;

import com.shop.common.persistence.Audited;

import java.math.BigDecimal;

/** 주문 상품 상세 ORD_ORDER_ITEM_DETAIL (상태, 할인, 적립, 모든 주문 상품에 1행). 이번 범위의 할인 출처는 등급 하나. */
public class OrderItemDetailRow extends Audited {
    public Long orderItemId;
    public String orderItemStatusCd = "PAYMENT_PENDING";
    public int orderQty;
    public long itemGradeDiscountAmt;
    public BigDecimal pointAccumulationRt;
    public long expectedPointAmt;
    public String deliveryServiceTypeCd = "STANDARD";
    public long rowVersionNo;
}
