package com.shop.admin.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 인증번호 SYS_VERIFICATION_CODE. 관리자 로그인 2차 인증은 목적 ADMIN_LOGIN, 대상 ADMIN. */
public class VerificationCodeRow extends Audited {
    public Long verificationCodeId;
    public String verificationPurposeCd;
    public String verificationChannelCd;
    public String verificationTargetTypeCd;
    public Long targetId;
    public byte[] recipientHash;
    public byte[] recipientEnc;
    public String hashKeyVer;
    public byte[] verificationCodeHash;
    public LocalDateTime expiresAt;
    public int attemptLimitCnt;
    public int failedAttemptCnt;
    public LocalDateTime verifiedAt;
    public LocalDateTime invalidatedAt;
    public String invalidationReasonCd;
}
