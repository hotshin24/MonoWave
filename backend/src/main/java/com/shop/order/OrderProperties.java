package com.shop.order;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 주문 정책값. 공통코드 정책 그룹 시드가 생기면 그 값을 읽게 바꾼다 (재고 와 같은 방식).
 *
 * @param baseDeliveryFee       기본 배송비 (원). 정책값이 없어 제안값 [확인 필요]
 * @param returnDeliveryFee     주문 당시 단순 변심 반품 배송비 편도 (원) [확인 필요]
 * @param freeShippingThreshold 몰 전체 무료배송 기준 금액 (ORDER_POLICY FREE_SHIPPING_THRESHOLD [예]). null이면 기준 없음
 * @param paymentDueDefault     통합 결제창 공통 결제 기한 (ORDER_POLICY PAYMENT_DUE_DEFAULT, 값 [미정]이라 제안값)
 * @param listDefaultMonths     고객 주문 목록 기본 조회 기간 ("기본 조회는 최근 3개월", ORDER_POLICY ORDER_LIST_DEFAULT_PERIOD)
 * @param listMaxMonths         고객 주문 목록 한 번에 조회할 수 있는 최대 개월 (ORDER_POLICY ORDER_LIST_MAX_PERIOD 12개월)
 * @param listMaxStartYears     조회 시작일이 오늘에서 몇 년 안이어야 하는지 (같은 정책값의 "시작일은 최근 5년 안")
 * @param autoPurchaseConfirmDays 자동 구매 확정 일수 (ORDER_POLICY AUTO_PURCHASE_CONFIRM_DAYS 값 [미정], 하한 7, 제안값 7 [확인 필요]).
 *                              확정 가능 시각 = 배송 완료 날짜 + 일수 + 1일 0시. 7 미만이면 기동 때 멈춘다 (주문 상품 상세 CHECK 하한과 같음)
 */
@ConfigurationProperties("shop.order")
public record OrderProperties(long baseDeliveryFee, long returnDeliveryFee, Long freeShippingThreshold,
                              Duration paymentDueDefault, int listDefaultMonths, int listMaxMonths, int listMaxStartYears,
                              int autoPurchaseConfirmDays) {

    public OrderProperties {
        if (autoPurchaseConfirmDays < 7)
            throw new IllegalArgumentException("shop.order.auto-purchase-confirm-days는 7 이상이어야 합니다: " + autoPurchaseConfirmDays);
    }
}
