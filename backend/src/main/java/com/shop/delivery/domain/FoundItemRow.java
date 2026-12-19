package com.shop.delivery.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 창고에서 찾은 상품의 운송장 상품 갱신 인자  */
public class FoundItemRow extends Audited {
    public long waybillId;
    public long shipmentRequestItemId;
    public int qty;
    public LocalDateTime now;
    public long expectRowVer;
}
