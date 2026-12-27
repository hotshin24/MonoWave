package com.shop.sourcing.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 부자재 1행 (SCM_MATERIAL, 생산, 소싱) */
public class MaterialRow extends Audited {
    public Long materialId;
    public String materialCd;
    public String materialKindCd;
    public String materialNm;
    public String specDesc;
    public String colorDesc;
    public String stockUnitCd;
    public String useYn;
    public LocalDateTime useStatusChangedAt;
    public String materialStopReasonCd;
    public String materialStopReasonCn;
    public Long substituteMaterialId;
    public long rowVer;
}
