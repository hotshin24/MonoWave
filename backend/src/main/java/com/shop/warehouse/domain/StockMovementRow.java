package com.shop.warehouse.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 선반 이동 기록 1행 (SCM_STOCK_MOVEMENT, 창고). 고치거나 지우지 않는다 */
public class StockMovementRow extends Audited {
    public Long stockMovementId;
    public Long stockLotId;
    public String stockMovementReasonCd;
    public Long fromWarehouseLocationId;
    public Long toWarehouseLocationId;
    public Integer movedQty;
    public LocalDateTime movedAt;
    public Long movedByAdminUserId;
    public Long stocktakeLineId;
}
