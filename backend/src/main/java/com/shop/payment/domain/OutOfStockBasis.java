package com.shop.payment.domain;

 
public class OutOfStockBasis {
    public long orderId;
    public long orderItemId;
    public long itemPaymentAmt;
    public int orderQty;
    public String taxationTypeCd;
    /** 순 배송비 = 기본 + 도서산간 − 배송비 할인 */
    public long netDeliveryFeeAmt;
}
