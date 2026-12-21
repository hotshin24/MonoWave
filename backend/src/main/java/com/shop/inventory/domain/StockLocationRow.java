package com.shop.inventory.domain;

import com.shop.common.persistence.Audited;

/** 대표 로케이션 변경 인자 (재고  재확인 A) */
public class StockLocationRow extends Audited {
    public long stockId;
    public Long warehouseLocationId;
}
