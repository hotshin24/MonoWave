package com.shop.warehouse.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 선반 재고 1행: 선반 한 칸에 놓인 로트 하나의 수량 (SCM_LOCATION_STOCK, 창고) */
public class LocationStockRow extends Audited {
    public Long locationStockId;
    public Long warehouseLocationId;
    public Long stockLotId;
    public Long skuId;
    public Long freebieItemId;
    public Long supplyItemId;
    public Integer onHandQty;
    public Integer pickReservedQty;
    public Long countingStocktakeLineId;
    /** 고칠 때만: 지금 시각과 마지막 실사 일시 */
    public LocalDateTime now;
    public LocalDateTime lastCountedAt;
}
