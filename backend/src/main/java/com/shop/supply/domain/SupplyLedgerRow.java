package com.shop.supply.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;

/** 운영자재 원장 1행 (INV_SUPPLY_LEDGER, 재고). 고치지 않고 되돌린 뒤 다시 적는다 */
public class SupplyLedgerRow extends Audited {
    public Long supplyLedgerId;
    public long supplyStockId;
    public String supplyLedgerReasonCd;
    public String ledgerKeyVal;
    public LocalDate businessDt;
    public int normalDeltaQty;
    public Long receiptId;
    public Long inboundPlanId;
    public Long stockExceptionId;
    public Long reversedSupplyLedgerId;
    public String adjustmentDetailReasonCd;
    public Long requestedByAdminUserId;
    public Long approvedByAdminUserId;
    public Integer approvalThresholdQty;
    public String reasonNoteCn;
    /** 창고 이동 번호 TF + 연월일 6자리 + - + 순번 4자리  */
    public String stockTransferNo;
    public Long counterpartSupplyStockId;
    public Long disposalWorkId;
    /** 조회할 때만: 이미 되돌린 행인지 */
    public boolean reversed;
}
