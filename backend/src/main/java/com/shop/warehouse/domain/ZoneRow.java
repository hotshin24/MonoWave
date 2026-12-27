package com.shop.warehouse.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 창고 구역 1행 (SCM_ZONE, 창고) */
public class ZoneRow extends Audited {
    public Long zoneId;
    public Long warehouseId;
    public String zoneCd;
    public String zoneNm;
    public String zoneKindCd;
    public Integer floorVal;
    public Integer pickSequenceSn;
    public Integer maxPickerCnt;
    public String useYn;
    public LocalDateTime useStatusChangedAt;
    public String zoneStopReasonCd;
    public String zoneStopReasonCn;
    public Long rowVer;
}
