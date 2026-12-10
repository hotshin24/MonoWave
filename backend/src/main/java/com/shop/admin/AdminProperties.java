package com.shop.admin;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 관리자 인증 정책값. 정의서 정책 그룹 ADMIN_POLICY·SYSTEM_POLICY의 값이 [미정]이라 제안값을 설정으로 두고 [확인 필요].
 * 공통코드 정책 그룹 시드가 생기면 같은 키 이름으로 읽게 바꾼다.
 *
 * @param loginFailLimit           ADMIN_POLICY LOGIN_FAIL_LIMIT: 비밀번호·인증번호 연속 실패가 이 수에 닿으면 잠금
 * @param passwordExpirePeriod     ADMIN_POLICY PASSWORD_EXPIRE_PERIOD: 변경 일시 + 이 기간이 지나면 비밀번호 변경 전까지 다른 API를 막음
 * @param passwordHistoryCount     ADMIN_POLICY PASSWORD_HISTORY_COUNT: 지금 비밀번호와 최근 n개를 다시 쓸 수 없음
 * @param passwordMinLength        ADMIN_POLICY PASSWORD_MIN_LENGTH
 * @param passwordMinCharTypes     ADMIN_POLICY PASSWORD_MIN_CHAR_TYPES: 대문자·소문자·숫자·특수문자 중 섞을 종류 수
 * @param sessionIdleTimeout       ADMIN_POLICY SESSION_IDLE_TIMEOUT (안전성 확보조치 기준 6조 4항)
 * @param sessionAbsoluteTimeout   ADMIN_POLICY SESSION_ABSOLUTE_TIMEOUT
 * @param verificationExpiry       SYSTEM_POLICY VERIFICATION_EXPIRY_ADMIN_LOGIN
 * @param verificationAttemptLimit SYSTEM_POLICY VERIFICATION_ATTEMPT_LIMIT_ADMIN_LOGIN
 * @param resendMinInterval        SYSTEM_POLICY VERIFICATION_RESEND_MIN_INTERVAL
 * @param dailySendLimit           SYSTEM_POLICY VERIFICATION_DAILY_SEND_LIMIT
 * @param cookieSecure             세션·CSRF 쿠키 Secure 속성. 로컬 http 개발만 false
 * @param longInactiveLockPeriod   ADMIN_POLICY LONG_INACTIVE_LOCK_PERIOD: 마지막 로그인(없으면 발급) 뒤 이 기간이 지난 사용 중 계정을 매일 배치가 잠금 (값 [미정])
 * @param retiredContactRetention  ADMIN_POLICY RETIRED_PII_RETENTION_PERIOD: 퇴사일 + 이 기간이 파기 예정일 (0일 = 퇴사 다음 날 파기)
 * @param temporaryPasswordLength  발급·재설정 임시 비밀번호 길이 (작성 규칙 최소 길이 이상)
 */
@ConfigurationProperties("shop.admin")
public record AdminProperties(int loginFailLimit, Duration passwordExpirePeriod, int passwordHistoryCount, int passwordMinLength,
                              int passwordMinCharTypes, Duration sessionIdleTimeout, Duration sessionAbsoluteTimeout,
                              Duration verificationExpiry, int verificationAttemptLimit, Duration resendMinInterval, int dailySendLimit,
                              boolean cookieSecure, Duration longInactiveLockPeriod, Duration retiredContactRetention,
                              int temporaryPasswordLength) {
    public AdminProperties {
        if (loginFailLimit < 1 || passwordMinLength < 1 || passwordMinCharTypes < 1 || passwordMinCharTypes > 4 || verificationAttemptLimit < 1
                || temporaryPasswordLength < passwordMinLength || longInactiveLockPeriod.isNegative() || retiredContactRetention.isNegative())
            throw new IllegalStateException("shop.admin 정책값 범위가 틀림");
    }
}
