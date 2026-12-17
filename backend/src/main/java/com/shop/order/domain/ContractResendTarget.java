package com.shop.order.domain;

import java.time.LocalDateTime;

/** 계약 서면을 자동으로 다시 보낼 후보 (주문) */
public class ContractResendTarget {
    public long orderId;
    public String orderNo;
    public long memberId;
    /** 마지막 발송(대체 채널까지)이 실패로 끝난 시각 */
    public LocalDateTime lastFailedAt;
    /** 배치가 지금까지 다시 보낸 수 (관리자 재발송 제외) */
    public int autoResendCnt;
}
