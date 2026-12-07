package com.shop.admin.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 개인정보 접속 기록 SYS_PII_ACCESS_LOG. 이번에는 관리자 로그인 계열 5개 유형만 쓴다. */
public class AccessLogRow extends Audited {
    public LocalDateTime accessedAt;
    public Long adminUserId;
    public String attemptedLoginIdVal;
    public Long adminSessionId;
    public String accessIp;
    public String userAgentVal;
    public String accessTypeCd;
    public String resultCd;
    public String failureReasonCd;
}
