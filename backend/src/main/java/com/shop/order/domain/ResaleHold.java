package com.shop.order.domain;

import java.time.LocalDateTime;

/** 재판매 의심으로 보류 중인 주문 1건  */
public class ResaleHold {
    public String orderNo;
    public LocalDateTime heldAt;
}
