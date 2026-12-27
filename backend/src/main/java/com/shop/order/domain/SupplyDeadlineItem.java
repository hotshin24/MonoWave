package com.shop.order.domain;

import java.time.LocalDate;

/** 공급 조치 기한에 걸린 미출고 주문 상품 1행 (주문). 개인정보 없음 */
public class SupplyDeadlineItem {
    public long orderItemId;
    public long orderId;
    /** 비회원 주문이면 null. 화면에는 주지 않는다: 밖의 AI로 보내지 않을 회원을 가르는 데만 쓴다 */
    public Long memberId;
    public String orderNo;
    public String orderItemNo;
    public String styleNm;
    public String colorDisplayNm;
    public String sizeNm;
    public LocalDate supplyActionDueDt;
    public int orderQty;
    public int canceledQty;
    public int shippedQty;
    public Long shipmentRequestId;
    public String shipmentRequestStatusCd;
    public String holdReasonCd;
    /** NO_REQUEST, CONTRACT_NOT_ISSUED, REQUEST_HELD, WAITING_STOCK, NOT_RELEASED, SHORTAGE_PENDING, WAREHOUSE_WORKING */
    public String blockReasonCd;

    public int remainingQty() {
        return orderQty - canceledQty - shippedQty;
    }
}
