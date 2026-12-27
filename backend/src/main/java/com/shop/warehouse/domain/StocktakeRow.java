package com.shop.warehouse.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 실사 작업 1행 (SCM_STOCKTAKE, 창고) */
public class StocktakeRow extends Audited {
    public Long stocktakeId;
    public String stocktakeNo;
    public Long warehouseId;
    public String stocktakeTypeCd;
    public String stocktakeStatusCd;
    public Long zoneId;
    public String workPriorityCd;
    public LocalDateTime targetAt;
    public Long responsibleAdminUserId;
    public LocalDateTime responsibleAssignedAt;
    public Long confirmedByAdminUserId;
    public LocalDateTime startedAt;
    public LocalDateTime completedAt;
    public LocalDateTime canceledAt;
    public String cancelReasonCn;
    public Long rowVer;
}
