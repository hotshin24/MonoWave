package com.shop.payable.service;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.history.StatusHistory;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payable.domain.SupplierPaymentRow;
import com.shop.payable.mapper.PayableRowMapper;
import com.shop.settlement.BankTransferOwner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * 협력사 지급과 통장의 출금을 잇는다. 사람이 완료로 적은 지급(PAID)만 "은행과 맞춤"(RECONCILED)으로 넘어간다.
 * 송금 중이거나 결과를 모르는 지급은 통장에 나간 것이 보여도 저절로 완료하지 않는다. 증거 파일과 책임자가 없기 때문이고, 까닭을 차이 건에 남긴다.
 * 완료 일시(PAID_AT)는 바꾸지 않는다. 회계 전기의 달이 이 칸으로 정해진다.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class SupplierBankTransfer implements BankTransferOwner {

    private static final String TABLE = "SCM_SUPPLIER_PAYMENT", STATUS = "SUPPLIER_PAYMENT_STATUS_CD";

    private final PayableRowMapper rows;
    private final StatusHistory statusHistory;
    private final AccountProof proof;
    private final Clock clock;

    public SupplierBankTransfer(PayableRowMapper rows, StatusHistory statusHistory, AccountProof proof, Clock clock) {
        this.rows = rows;
        this.statusHistory = statusHistory;
        this.proof = proof;
        this.clock = clock;
    }

    @Override public String targetCd() { return "SUPPLIER_PAYMENT"; }

    @Override public String tableNm() { return TABLE; }

    @Override
    public Transfer lock(String transferReferenceNo) {
        Long id = rows.findPaymentIdByTransfer(transferReferenceNo);
        if (id == null) return null;
        SupplierPaymentRow p = row(id);
        if (!transferReferenceNo.equals(p.transferReferenceNo)) return null;   // 잠그는 사이 다시 보내려고 번호를 비웠다
        Long amt = "KRW".equals(p.currencyCd) || p.paidAt != null ? p.paymentKrwAmt.longValueExact() : null;   // 외화는 완료로 적을 때 실제 나간 원화를 안다
        return new Transfer(id, amt, blocked(p), p.paidByAdminUserId);
    }

    private String blocked(SupplierPaymentRow p) {
        return switch (p.supplierPaymentStatusCd) {
            case "PAID" -> proof.changedSinceStart(p) ? "송금을 시작한 때와 지급 내용이 다르거나 확인할 수 없습니다. 재무 책임자가 확인해 주세요." : null;
            case "RECONCILED" -> null;
            case "SENDING", "RESULT_UNKNOWN" -> "통장에서 나갔습니다. 은행 증거와 함께 지급 완료로 적은 뒤 다시 맞춰 주세요.";
            case "FAILED" -> "송금 실패로 적은 지급인데 통장에서 나갔습니다. 다시 보내지 말고 확인해 주세요.";
            default -> "송금할 수 없는 상태의 지급입니다: " + p.supplierPaymentStatusCd;
        };
    }

    @Override
    public void reconciled(long rowId, long bankTransactionId, LocalDateTime transactedAt) {
        SupplierPaymentRow p = row(rowId);
        if ("RECONCILED".equals(p.supplierPaymentStatusCd)) return;
        if (!"PAID".equals(p.supplierPaymentStatusCd)) throw new IllegalStateException("완료로 적지 않은 지급을 통장과 맞추려 함: " + p.supplierPaymentNo + " " + p.supplierPaymentStatusCd);
        move(p, "RECONCILED", "통장 거래 " + bankTransactionId + "번(" + transactedAt + ")의 출금과 번호, 금액이 맞음");
    }

    /** 다시 보내려면 요청과 승인을 새로 받아야 하고, 그때 새 이체 번호가 붙는다 */
    @Override
    public void returned(long rowId, long bankTransactionId, LocalDateTime returnedAt) {
        SupplierPaymentRow p = row(rowId);
        if (!"RECONCILED".equals(p.supplierPaymentStatusCd))
            throw new BusinessException(ErrorCode.SUPPLIER_PAYMENT_STATE_CONFLICT, "통장과 맞춘 지급이 아니라 되돌릴 수 없습니다: " + p.supplierPaymentNo);
        Actor by = ActorContext.current();
        if (by.type() != ActorType.ADMIN) throw new IllegalStateException("되돌아온 돈은 관리자가 묶는다");
        String why = "통장 거래 " + bankTransactionId + "번(" + returnedAt + ")으로 되돌아옴";
        SupplierPaymentService.ended(statusHistory, p, "RETURNED", why, null, Long.parseLong(by.id()), now());
        p.paidAt = null;
        p.paidByAdminUserId = null;
        if (!"KRW".equals(p.currencyCd)) p.paymentKrwAmt = null;
        move(p, "FAILED", why);
    }

    @Override
    public List<Transfer> findUnseen(LocalDateTime paidBefore) {
        return rows.findPaidBefore(paidBefore).stream().map(p -> new Transfer(p.supplierPaymentId, p.paymentKrwAmt.longValueExact(), null, p.paidByAdminUserId)).toList();
    }

    private SupplierPaymentRow row(long id) { return rows.lockSupplierPayments(List.of(id)).getFirst(); }

    private void move(SupplierPaymentRow p, String next, String why) {
        String before = p.supplierPaymentStatusCd;
        p.supplierPaymentStatusCd = next;
        rows.updateSupplierPayment(p);
        statusHistory.record(TABLE, p.supplierPaymentId, STATUS, before, next, why, now());
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
}
