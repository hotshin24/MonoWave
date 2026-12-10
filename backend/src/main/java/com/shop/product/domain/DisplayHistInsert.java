package com.shop.product.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 표시 내용 이력 첫 버전 행 (PRD_DISPLAY_CONTENT_HIST) */
public class DisplayHistInsert extends Audited {
    public Long displayContentHistId;
    public Long styleId;
    public Long styleColorId;
    public Long skuId;
    public String displayContentTypeCd;
    public int contentVersionNo;
    public String contentJson;
    public byte[] contentHash;
    public int contentSchemaVer = 1;
    public String mediaEvidenceJson;
    public LocalDateTime displayStartAt;
    public String displayChangeReasonCd = "INITIAL_PUBLICATION";
    public Long contentAuthorAdminId;
    public Long approvedByAdminId;      // 검수 승인 관리자
    public Long approvalStatusHistId;   // 근거 검수 상태 이력 (SYS_STATUS_HIST)
    public String itemNoticeGroupCd;
    public LocalDate noticeRegulationRevisionDt;
    public String sourceVersionRefsJson;
}
