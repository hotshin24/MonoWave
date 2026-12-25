package com.shop.delivery.mapper;

import com.shop.delivery.domain.CustomerWaybillLine;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** 고객 화면용 배송 조회. 읽기만 한다 */
@Mapper
public interface CustomerDeliveryMapper {

    /** 주문의 창고를 떠난 출고에 담긴 유효 운송장 줄 (운송장 × 출고 요청 상품) */
    List<CustomerWaybillLine> findWaybillLines(@Param("orderId") long orderId);

     
    record Parcel(boolean pickup, long waybillId) {}
    Parcel findParcel(@Param("memberId") long memberId, @Param("orderNo") String orderNo, @Param("trackingNo") String trackingNo);

    record Event(long eventId, java.time.LocalDateTime occurredAt, String statusCd, String locationNm) {}
    /** 최신부터. 무효로 한 기록과 우리 상태로 바꾸지 못한 기록은 뺀다. cursor는 앞 쪽의 마지막 기록 */
    List<Event> findEvents(@Param("p") Parcel parcel, @Param("cursor") Long cursor, @Param("limit") int limit);

    /** 주문의 출고 요청 상태 (취소 포함) */
    List<String> findRequestStatuses(@Param("orderId") long orderId);
}
