package com.shop.payable;

import com.shop.common.excel.ExcelForm;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.media.MediaStorage;
import com.shop.settlement.BankService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 협력사 지급과 통장 자료. 통장 자료는 시험이 만든 엑셀이고 실제 은행과 이어지지 않는다 */
class SupplierBankTransferTest extends PayableTestSupport {

    static final long SUM = 4_180_000;   // 100장 × 38,000원 + 세액 10%

    @Autowired BankService bank;
    @Autowired MediaStorage storage;
    long priorRun;

    @BeforeEach
    void mark() { priorRun = jdbc.queryForObject("SELECT COALESCE(MAX(SETTLEMENT_RUN_ID), 0) FROM SCM_SETTLEMENT_RECONCILIATION_RUN", Long.class); }

    @AfterEach
    void cleanBank() {
        jdbc.update("DELETE FROM SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE WHERE SETTLEMENT_RUN_ID > ? ORDER BY RECONCILIATION_DIFFERENCE_ID DESC", priorRun);
        jdbc.update("DELETE FROM SCM_SETTLEMENT_RECONCILIATION_RUN WHERE SETTLEMENT_RUN_ID > ?", priorRun);
        jdbc.update("UPDATE SCM_SETTLEMENT_BANK_TRANSACTION SET MATCH_STATUS_CD = 'UNMATCHED', PAIRED_BANK_TRANSACTION_ID = NULL WHERE MATCH_STATUS_CD = 'RETURNED' AND BANK_TRANSACTION_NO LIKE 's28-%'");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_BANK_TRANSACTION WHERE BANK_TRANSACTION_NO LIKE 's28-%'");
        for (String u : jdbc.queryForList("SELECT FILE_URL FROM SCM_SETTLEMENT_EXTERNAL_FILE WHERE FILE_NM LIKE 's28-%'", String.class)) storage.delete(u);
        jdbc.update("DELETE FROM SCM_SETTLEMENT_EXTERNAL_FILE WHERE FILE_NM LIKE 's28-%'");
    }

    // ---------------------------------------------------------------- 도우미

    private static List<String> row(String no, String time, String inOut, long amt, String ref) { return Arrays.asList("OPERATING", no, "2026-12-06 " + time, inOut, String.valueOf(amt), null, "적요", null, ref); }

    @SafeVarargs
    private void upload(List<String>... rows) { as(BOSS, () -> bank.upload(BOSS, NOW.toLocalDate(), NOW.toLocalDate(), "s28-bank.xlsx", ExcelForm.write("은행 거래", BankService.HEADERS, List.of(rows)))); }

    private long tx(String no) { return jdbc.queryForObject("SELECT BANK_TRANSACTION_ID FROM SCM_SETTLEMENT_BANK_TRANSACTION WHERE BANK_TRANSACTION_NO = ?", Long.class, no); }

    private String matched(String no) {
        return jdbc.queryForObject("SELECT CONCAT_WS('/', MATCH_STATUS_CD, COALESCE(BANK_MATCH_TARGET_CD, '-'), COALESCE(MATCHED_ROW_ID, '-')) FROM SCM_SETTLEMENT_BANK_TRANSACTION WHERE BANK_TRANSACTION_NO = ?", String.class, no);
    }

    private long pid(String p) { return jdbc.queryForObject("SELECT SUPPLIER_PAYMENT_ID FROM SCM_SUPPLIER_PAYMENT WHERE SUPPLIER_PAYMENT_NO = ?", Long.class, p); }

    private List<String> differences(String p) {
        return jdbc.queryForList("SELECT CONCAT_WS('/', DIFFERENCE_TYPE_CD, COALESCE(OUR_AMT, '-'), COALESCE(COUNTERPART_AMT, '-')) FROM SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE"
                + " WHERE SETTLEMENT_RUN_ID > ? AND TARGET_TABLE_NM = 'SCM_SUPPLIER_PAYMENT' AND TARGET_ROW_ID = ? ORDER BY RECONCILIATION_DIFFERENCE_ID", String.class, priorRun, pid(p));
    }

    private void start(String p) { as(BOSS, () -> { payments.startTransfer(BOSS, p, ver(p)); return null; }); }

    private void complete(String p) { as(BOSS, () -> { payments.complete(BOSS, p, ver(p), true, PDF, null); return null; }); }

    private BusinessException refuseFail(String p) { return code(BOSS, () -> { payments.fail(BOSS, p, ver(p), "나가지 않은 것 같음", true); return null; }, ErrorCode.SUPPLIER_PAYMENT_STATE_CONFLICT); }

    // ---------------------------------------------------------------- 시험

    @Test
    @DisplayName("완료로 적은 지급만 번호와 금액이 같은 출금과 맞춰진다. 완료 일시와 완료로 적은 사람은 그대로이고, 같은 번호의 둘째 출금은 주인이 없다")
    void onlyPaidIsReconciled() {
        String p = approved(supplier("SME"));
        start(p);
        complete(p);
        upload(row("s28-a", "10:00:00", "출금", SUM, p), row("s28-b", "10:01:00", "출금", SUM, p));
        assertThat(state(p)).isEqualTo("RECONCILED");
        List<String> both = List.of(matched("s28-a"), matched("s28-b"));
        assertThat(both).containsExactlyInAnyOrder("MATCHED/SUPPLIER_PAYMENT/" + pid(p), "UNMATCHED/-/-");
        assertThat(jdbc.queryForObject("SELECT CONCAT(PAID_AT, '/', PAID_BY_ADMIN_USER_ID) FROM SCM_SUPPLIER_PAYMENT WHERE SUPPLIER_PAYMENT_NO = ?", String.class, p)).startsWith("2026-12-06 12:00:00").endsWith("/" + BOSS);
        assertThat(detail(p, BOSS).get("statusHistory").toString()).contains("RECONCILED", "통장 거래");
        assertThat(differences(p)).isEmpty();
        refuseFail(p);   // 통장과 맞춘 뒤에는 손으로 실패로 적지 못한다
    }

    @Test
    @DisplayName("송금 중이거나 결과를 모르는 지급은 통장에 나간 것이 보여도 저절로 완료되지 않고 실패로도 적지 못한다. 증거와 함께 완료로 적고 다시 돌리면 맞는다")
    void sendingIsNotCompletedByItself() {
        String p = approved(supplier("SME"));
        start(p);
        upload(row("s28-a", "10:00:00", "출금", SUM, p));
        assertThat(state(p)).isEqualTo("SENDING");
        assertThat(matched("s28-a")).startsWith("DIFFERENT");
        assertThat(differences(p)).containsExactly("AMOUNT_MISMATCH/" + SUM + "/" + SUM);
        assertThat(refuseFail(p).getMessage()).as("실패로 적고 다시 보내면 두 번 나간다").contains("통장 자료에");
        as(BOSS, () -> { payments.markUnknown(BOSS, p, ver(p), "은행 화면이 멈춤"); return null; });
        refuseFail(p);
        assertThat(state(p)).isEqualTo("RESULT_UNKNOWN");
        complete(p);
        as(BOSS, () -> { bank.reconcile(NOW.toLocalDate(), NOW.toLocalDate(), BOSS, null); return null; });
        assertThat(state(p)).isEqualTo("RECONCILED");
        assertThat(matched("s28-a")).isEqualTo("MATCHED/SUPPLIER_PAYMENT/" + pid(p));
    }

    @Test
    @DisplayName("1원이 다르거나, 번호가 비었거나, 입금으로 적힌 것은 맞추지 않는다. 자료에 출금이 없으면 실패로 적을 수 있다")
    void notTheSame() {
        String p = approved(supplier("SME"));
        start(p);
        complete(p);
        upload(row("s28-a", "10:00:00", "출금", SUM - 1, p), row("s28-b", "10:01:00", "출금", SUM, null), row("s28-c", "10:02:00", "입금", SUM, p));
        assertThat(state(p)).isEqualTo("PAID");
        assertThat(differences(p)).containsExactly("AMOUNT_MISMATCH/" + SUM + "/" + (SUM - 1));
        String q = approved(supplier("SME"));
        start(q);
        as(BOSS, () -> { payments.fail(BOSS, q, ver(q), "은행에서 거절", true); return null; });
        assertThat(state(q)).isEqualTo("FAILED");
    }

    @Test
    @DisplayName("되돌아온 돈: 통장에서 묶으면 지급이 송금 실패가 되고 시도 기록에 반송이 남는다. 승인을 새로 받아 -2로 보낸 출금이 같은 지급과 맞고, 앞 번호의 출금은 이 지급의 것이 아니다")
    void returnedAndResent() {
        String p = approved(supplier("SME"));
        start(p);
        complete(p);
        upload(row("s28-a", "10:00:00", "출금", SUM, p), row("s28-b", "11:00:00", "입금", SUM, null));
        assertThat(state(p)).isEqualTo("RECONCILED");
        as(BOSS, () -> { bank.pairReturned(tx("s28-a"), tx("s28-b")); return null; });
        assertThat(state(p)).isEqualTo("FAILED");
        assertThat(detail(p, BOSS).get("transferAttempt").toString()).contains("\"result\":\"PAID\"", "\"result\":\"RETURNED\"", "되돌아옴", "\"confirmedByAdminUserId\":" + BOSS);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SCM_SUPPLIER_PAYMENT WHERE SUPPLIER_PAYMENT_NO = ? AND PAID_AT IS NULL AND PAID_BY_ADMIN_USER_ID IS NULL", Long.class, p)).isOne();

        as(CLERK, () -> { payments.retryFromConfirmed(p, ver(p)); payments.request(CLERK, p, ver(p), null); return null; });
        as(BOSS, () -> { payments.approve(BOSS, p, ver(p)); return null; });
        start(p);
        complete(p);
        upload(row("s28-c", "11:30:00", "출금", SUM, p + "-2"), row("s28-d", "11:31:00", "출금", SUM, p));
        assertThat(state(p)).isEqualTo("RECONCILED");
        assertThat(matched("s28-c")).isEqualTo("MATCHED/SUPPLIER_PAYMENT/" + pid(p));
        assertThat(matched("s28-d")).isEqualTo("UNMATCHED/-/-");
    }

    @Test
    @DisplayName("송금을 시작한 뒤 DB에서 금액이 바뀐 지급은 바뀐 금액의 출금이 와도 맞추지 않는다")
    void changedAfterStart() {
        String p = approved(supplier("SME"));
        start(p);
        complete(p);
        jdbc.update("UPDATE SCM_SUPPLIER_PAYMENT SET PAYMENT_FOREIGN_AMT = PAYMENT_FOREIGN_AMT + 10, PAYMENT_KRW_AMT = PAYMENT_KRW_AMT + 10, VAT_AMT = VAT_AMT + 10, VAT_BASIS_CN = '시험' WHERE SUPPLIER_PAYMENT_NO = ?", p);
        upload(row("s28-a", "10:00:00", "출금", SUM + 10, p));
        assertThat(state(p)).isEqualTo("PAID");
        assertThat(matched("s28-a")).startsWith("DIFFERENT");
        assertThat(differences(p)).containsExactly("AMOUNT_MISMATCH/" + (SUM + 10) + "/" + (SUM + 10));
    }

    @Test
    @DisplayName("완료로 적힌 지 오래됐는데 통장에 없는 지급은 우리에게만 있는 차이다. 오늘 완료한 것은 기다린다")
    void paidButNotSeen() {
        String old = approved(supplier("SME")), today = approved(supplier("SME"));
        for (String p : List.of(old, today)) { start(p); complete(p); }
        jdbc.update("UPDATE SCM_SUPPLIER_PAYMENT SET PAID_AT = PAID_AT - INTERVAL 20 DAY WHERE SUPPLIER_PAYMENT_NO = ?", old);
        upload(row("s28-a", "10:00:00", "출금", 100, null));
        assertThat(differences(old)).containsExactly("ONLY_OURS/" + SUM + "/-");
        assertThat(differences(today)).isEmpty();
        assertThat(state(old)).isEqualTo("PAID");
    }

    @Test
    @DisplayName("통장 대사와 실패로 적기가 동시에 와도, 맞춘 지급이 실패가 되거나 실패한 지급이 맞춰지지 않는다. 교착도 없다")
    void reconcileAndFailTogether() throws Exception {
        List<String> seen = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            String p = approved(supplier("SME"));
            start(p);
            complete(p);
            long v = ver(p);
            String no = "s28-r" + i;
            List<Object> r = both(BOSS, () -> { upload(row(no, "10:00:00", "출금", SUM, p)); return "올림"; }, BOSS, () -> { payments.fail(BOSS, p, v, "돌아온 것 같음", true); return "실패"; });
            assertThat(r.get(0)).isEqualTo("올림");
            boolean failed = "실패".equals(r.get(1));
            assertThat(state(p)).isEqualTo(failed ? "FAILED" : "RECONCILED");
            assertThat(matched(no)).startsWith(failed ? "DIFFERENT" : "MATCHED/SUPPLIER_PAYMENT");
            seen.add(state(p));
        }
        System.out.println("[28] 대사와 실패 동시: " + seen);
    }

    @Test
    @DisplayName("통장 연결은 트랜잭션 밖에서 부르지 못한다")
    void insideTransactionOnly(@Autowired com.shop.payable.service.SupplierBankTransfer link) {
        assertThatThrownBy(() -> link.lock("SP2612-0001")).isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
    }
}
