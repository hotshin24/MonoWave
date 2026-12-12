package com.shop.admin.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 관리자 작업 로그 SYS_ADMIN_ACTION_LOG (월 파티션 3년). 1차 DDL에는 통계 내려받기 기록으로 들어왔다 (통계). */
public class ActionLogRow extends Audited {
    public LocalDateTime loggedAt;
    public Long adminUserId;
    public String actionTypeCd;
    public String screenFunctionCd;
    public String targetTableNm;
    public Long targetId;
    public String requestIp;
    public String resultCd;
    public String referenceJson;
}
