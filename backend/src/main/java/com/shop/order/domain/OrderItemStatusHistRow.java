package com.shop.order.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/**
 * 주문 상품 상태 이력 ORD_ORDER_ITEM_STATUS_HIST. 주문 생성은 첫 행(이전 상태 NULL → 결제 대기, 사유 ORDER_CREATED),
 * 결제는 결제 완료(PAYMENT_APPROVED, 결제 ID)·승인 직전 기한 경과(PAYMENT_TIMEOUT, 계기 APPROVAL_GATE)·시도 상한 만료(PAYMENT_FAILED, 결제 ID) 행을 쓴다.
 */
public class OrderItemStatusHistRow extends Audited {
    public Long orderItemStatusHistId;
    public Long orderItemId;
    public long afterOrderItemRowVer;
    public String beforeStatusCd;
    public String afterStatusCd;
    public String statusChangeReasonCd;
    public LocalDateTime statusChangedAt;
    public Long paymentId;
    public String paymentExpiryTriggerCd;
    public Long batchRunId;
    public Long shipmentRequestId;
    public Long sourceShipmentId;
    public Integer changeShippedQty;
    /** 결품 취소(OUT_OF_STOCK_CANCELED): 원인 출고 요청 상품·결품 처리 키·이번 취소 수량  */
    public Long sourceShipmentRequestItemId;
    public String outOfStockProcessKeyVal;
    public Integer changeCanceledQty;
    /** 상태 변경 상세 사유 (고객 비노출). 관리자가 넣는 배송 반영이면 필수  */
    public String statusChangeReasonCn;
    /** 배송 완료 판정 근거 8칸 (사유 DELIVERY_UPDATE, 다음 상태 DELIVERED일 때만, CK_ORD_ORDER_ITEM_STATUS_HIST_DELIVERY_JUDGMENT) */
    public String deliveryJudgmentTriggerCd;
    public Long deliveryBasisShipmentWaybillId;
    public Integer judgmentDeliveredQty;
    public Integer judgmentRequiredQty;
    public Integer judgmentContributingWaybillCnt;
    public Integer judgmentConfirmedShortageQty;
    public Integer judgmentReshipDeliveredQty;
    public Integer judgmentDamageReshipExcludedQty;
    /** 미수령 재확정 근거 4칸: 되돌림(RECEIPT_SHORTAGE)·복귀(SHORTAGE_QTY_DECREASED) 행만 (CK_…_SHORTAGE_RECONFIRM) */
    public Long shortageReconfirmShipmentWaybillId;
    public Long shortageReconfirmShipmentRequestItemId;
    public LocalDateTime shortageReconfirmedAt;
    public Integer shortageDeltaQty;
    /** 정정 유형 (사유 CORRECTION일 때만) */
    public String statusCorrectionTypeCd;
    /** 자동 구매 확정 기준 배송 완료 일시·이력 행  */
    public LocalDateTime autoConfirmBasisDeliveredAt;
    public Long autoConfirmBasisOrderItemStatusHistId;
}
