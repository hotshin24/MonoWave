package com.shop.warehouse.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 실사 줄 1행: 선반 × 로트에서 센 수량 (SCM_STOCKTAKE_LINE, 창고) */
public class StocktakeLineRow extends Audited {
    public Long stocktakeLineId;
    public Long stocktakeId;
    public Long warehouseLocationId;
    public Long stockLotId;
    /** 세기 시작할 때의 장부 수량. 선반 재고를 켜기 전에 처음 세는 줄은 장부가 없어 NULL */
    public Integer bookQty;
    public LocalDateTime countStartedAt;
    public Integer firstCountedQty;
    public LocalDateTime firstCountedAt;
    public Long firstCountedByAdminUserId;
    public Integer secondCountedQty;
    public LocalDateTime secondCountedAt;
    public Long secondCountedByAdminUserId;
    public Integer confirmedQty;
    public LocalDateTime lineConfirmedAt;
    public Long stockExceptionId;

    public boolean needsRecount() { return firstCountedQty != null && bookQty != null && !firstCountedQty.equals(bookQty) && secondCountedQty == null; }

    public int counted() { return secondCountedQty != null ? secondCountedQty : firstCountedQty; }
}
