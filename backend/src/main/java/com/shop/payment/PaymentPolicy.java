package com.shop.payment;

import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 결제 정책값. 값은 공통코드 PAYMENT_POLICY에서 읽는다 (로 확정한 값, 허용 범위).
 * 취소 조회 간격·횟수는 승인 조회의 inquiryInterval·inquiryMaxCount를 함께 쓴다.
 */
@Component
public class PaymentPolicy {

    private final PolicyValues p;

    public PaymentPolicy(PolicyValues p) {
        this.p = p;
    }

    /** 인증 뒤 PG 승인 제한 시간 (PG_APPROVAL_TIME_LIMIT) */
    public Duration pgApprovalTimeLimit() { return p.duration(PolicyKey.PAY_PG_APPROVAL_TIME_LIMIT); }

    /** 승인 요청 뒤 결과 불명으로 바꾸는 시간 (APPROVAL_PENDING_TIMEOUT) */
    public Duration approvalPendingTimeout() { return p.duration(PolicyKey.PAY_APPROVAL_PENDING_TIMEOUT); }

    /** 주문별 결제 시도 상한 (ORDER_PAYMENT_ATTEMPT_MAX) */
    public int orderAttemptMax() { return p.number(PolicyKey.PAY_ORDER_ATTEMPT_MAX); }

    /** 반복 실패를 세는 시간 창 (PAYMENT_FAIL_WINDOW) */
    public Duration failWindow() { return p.duration(PolicyKey.PAY_FAIL_WINDOW); }

    /** 회원별·카드별 실패 허용 횟수 (PAYMENT_FAIL_LIMIT) */
    public int failLimit() { return p.number(PolicyKey.PAY_FAIL_LIMIT); }

    /** IP별 실패 허용 횟수 (PAYMENT_FAILURE_IP_LIMIT) */
    public int failIpLimit() { return p.number(PolicyKey.PAY_FAIL_IP_LIMIT); }

    /** PG 조회 간격 (INQUIRY_INTERVAL) */
    public Duration inquiryInterval() { return p.duration(PolicyKey.PAY_INQUIRY_INTERVAL); }

    /** PG 조회 최대 횟수 (INQUIRY_MAX_COUNT) */
    public int payoutTransferRetryMax() { return p.number(PolicyKey.PAY_PAYOUT_TRANSFER_RETRY_MAX); }

    public int inquiryMaxCount() { return p.number(PolicyKey.PAY_INQUIRY_MAX_COUNT); }

    /** 웹훅 재시도 최대 횟수 (WEBHOOK_RETRY_MAX) */
    public int webhookRetryMax() { return p.number(PolicyKey.PAY_WEBHOOK_RETRY_MAX); }

    /** 웹훅 재시도 간격 (WEBHOOK_RETRY_INTERVAL) */
    public Duration webhookRetryInterval() { return p.duration(PolicyKey.PAY_WEBHOOK_RETRY_INTERVAL); }

    /** 웹훅 처리 선점 기한 (WEBHOOK_PROCESS_TIMEOUT) */
    public Duration webhookProcessTimeout() { return p.duration(PolicyKey.PAY_WEBHOOK_PROCESS_TIMEOUT); }

    /** 웹훅 중복 방지 규칙 버전 (WEBHOOK_DEDUP_RULE_VER, 화면 수정 불가) */
    public String webhookDedupRuleVer() { return p.text(PolicyKey.PAY_WEBHOOK_DEDUP_RULE_VER); }

    /** 취소 재시도 횟수 (CANCEL_RETRY_MAX) */
    public int cancelRetryMax() { return p.number(PolicyKey.PAY_CANCEL_RETRY_MAX); }

    /** 취소 재시도 간격 (CANCEL_RETRY_INTERVAL) */
    public Duration cancelRetryInterval() { return p.duration(PolicyKey.PAY_CANCEL_RETRY_INTERVAL); }

    /** 취소 응답 대기 (CANCEL_RESPONSE_WAIT) */
    public Duration cancelResponseWait() { return p.duration(PolicyKey.PAY_CANCEL_RESPONSE_WAIT); }

    /** 환불 요청 선점 기한 (REFUND_REQUEST_CLAIM_TIMEOUT) */
    public Duration refundRequestClaimTimeout() { return p.duration(PolicyKey.PAY_REFUND_REQUEST_CLAIM_TIMEOUT); }
}
