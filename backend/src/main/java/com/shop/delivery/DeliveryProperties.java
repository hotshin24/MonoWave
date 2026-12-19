package com.shop.delivery;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 배송 설정값.
 *
 * @param carrierVendorCd         택배사 외부 업체 코드. 운송장에는 SYS_EXTERNAL_VENDOR에서 찾은 ID를 FK로 넣는다 (시드 업체 41 DEMO_COURIER)
 * @param carrierNm               고객 화면에 보일 택배사 이름. 외부 업체 마스터가 1차 DDL 밖이라 데모 상수
 * @param carrierTrackingUrl      택배사 배송 조회 주소. {trackingNo} 자리에 송장번호를 넣는다. 데모 상수
 */
@ConfigurationProperties("shop.delivery")
public record DeliveryProperties(String carrierVendorCd, String carrierNm, String carrierTrackingUrl) {
}
