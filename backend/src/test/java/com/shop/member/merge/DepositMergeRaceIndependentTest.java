package com.shop.member.merge;

import com.shop.TestcontainersConfiguration;
import com.shop.common.web.BusinessException;
import com.shop.batch.SumCheckMapper;
import com.shop.member.RowCopy;
import com.shop.member.merge.AccountMergeService.Request;
import com.shop.payment.deposit.DepositLedgerService;
import com.shop.payment.deposit.DepositPayoutMapper;
import com.shop.payment.deposit.DepositPayoutService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 보안 M3 : 예치금 출금 신청, 취소와 계정 병합이 겹쳐도 돈이 늘거나 사라지지 않고, 합쳐진 계정으로 돈이 나가지 않는다.
 * 출금은 고객 API가 부르는 서비스, 병합은 관리자 승인이 부르는 서비스를 그대로 쓴다. 끝나면 DB를 버린다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, DepositMergeRaceIndependentTest.Clocks.class})
@DirtiesContext
class DepositMergeRaceIndependentTest {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final long ASKER = 7, APPROVER = 1, CASH = 10_000;
    static final int ROUNDS = 20;
    static final AtomicLong SEQ = new AtomicLong(System.nanoTime() % 1_000_000 * 1000);
     
    static final byte[] PAPER = com.shop.EvidencePdfTestConfiguration.document();

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean
        @Primary
        Clock judgeClock() { return Clock.fixed(NOW.atZone(KST).toInstant(), KST); }
    }

    @TempDir static Path papers;

    @DynamicPropertySource
    static void evidenceRoot(DynamicPropertyRegistry r) { r.add("shop.member.merge.evidence-root", papers::toString); }

    @Autowired JdbcTemplate jdbc;
    @Autowired AccountMergeService merges;
    @Autowired DepositPayoutService payouts;
    @Autowired DepositLedgerService deposits;
    @Autowired SumCheckMapper sums;
    @Autowired TransactionTemplate tx;
    @Autowired com.shop.common.crypto.FieldCipher cipher;

    long s, t;

    @BeforeEach
    void members() {
        s = member();
        t = member();
    }

    // ---------------------------------------------------------------- 준비

    private long member() {
        long id = RowCopy.copy(jdbc, SEQ, "MBR_MEMBER", "MEMBER_ID = 1", Map.of());
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("MEMBER_ID", id);
        d.put("DEFAULT_DELIVERY_ADDRESS_ID", null);
        d.put("NICKNAME_NM", null);
        d.put("EMAIL_ENC", cipher.encrypt("judge" + id + "@example.com"));   // 탈퇴 확정이 읽어 따로 보관한다
        d.put("MOBILE_PHONE_NUMBER_ENC", cipher.encrypt("01077770000"));
        RowCopy.copy(jdbc, SEQ, "MBR_MEMBER_DETAIL", "MEMBER_ID = 1", d);
        jdbc.update("INSERT INTO MBR_MEMBER_ELIGIBILITY (MEMBER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'SYSTEM', 'test')", id);
        jdbc.update("INSERT INTO MBR_MEMBER_SETTING (MEMBER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'SYSTEM', 'test')", id);
        return id;
    }

    private long ask() {
        return merges.request(new Request(s, t, "judge-" + SEQ.incrementAndGet(), "CUSTOMER_SERVICE_DOCUMENT", NOW.minusMinutes(5), NOW.minusMinutes(5), "DUPLICATE_SIGNUP", "같은 사람의 두 계정", "BASIC_CERTIFICATE", PAPER, true), ASKER);
    }

    private String opened(long id) { return jdbc.queryForObject("SELECT LOWER(HEX(EVIDENCE_FILE_HASH)) FROM MBR_ACCOUNT_MERGE_HIST WHERE ACCOUNT_MERGE_HIST_ID = ?", String.class, id); }
    private String approve(long id) { return merges.approve(id, APPROVER, merges.preview(id).fingerprint(), opened(id)).mergeStatusCd; }
    private String state(long id) { return jdbc.queryForObject("SELECT MERGE_STATUS_CD FROM MBR_ACCOUNT_MERGE_HIST WHERE ACCOUNT_MERGE_HIST_ID = ?", String.class, id); }
    private String status(long m) { return jdbc.queryForObject("SELECT MEMBER_STATUS_CD FROM MBR_MEMBER WHERE MEMBER_ID = ?", String.class, m); }
    /** 업무가 거절한 것(409 등)은 그 코드로, 잠금 충돌이나 그 밖의 오류는 "오류:"로 */
    private static String outcome(Callable<?> c) {
        try {
            return String.valueOf(c.call());
        } catch (BusinessException e) {
            return "거절:" + e.code();
        } catch (Throwable e) {
            Throwable r = e;
            while (r.getCause() != null) r = r.getCause();
            return "오류:" + e.getClass().getSimpleName() + ":" + r.getMessage();
        }
    }

    /** 두 일을 같은 때에 시작한다 @param lateMs 둘째를 늦게 시작할 밀리초. 음수면 첫째를 늦춘다 */
    private static List<String> together(Callable<?> a, Callable<?> b, int lateMs) throws Exception {
        CountDownLatch go = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<String> x = pool.submit(() -> { go.await(); Thread.sleep(Math.max(0, -lateMs)); return outcome(a); });
            Future<String> y = pool.submit(() -> { go.await(); Thread.sleep(Math.max(0, lateMs)); return outcome(b); });
            go.countDown();
            return List.of(x.get(60, TimeUnit.SECONDS), y.get(60, TimeUnit.SECONDS));
        }
    }

    private void give(long member, long amt) {
        tx.execute(x -> deposits.credit(new DepositLedgerService.Credit(member, "S23:" + UUID.randomUUID(), "REFUND_CREDIT", "CASH_LIKE", amt, "보안 시험", null, SEQ.incrementAndGet(), null, null, null, null)));
    }

    private String payout(long member, long amt) {
        DepositPayoutMapper.Row r = payouts.request(member, UUID.randomUUID().toString(), amt);
        return "신청:" + r.id;
    }

    private long n(String sql, Object... a) { return jdbc.queryForObject(sql, Long.class, a); }

    /** 두 회원의 남은 예치금 + 아직 보내지 않은 출금 신청 = 처음 넣은 돈. 원장의 합과 매일 검증도 맞는다 */
    private void sound(long all, Object why) {
        assertThat(deposits.balance(s) + deposits.balance(t) + n("SELECT COALESCE(SUM(PAYOUT_AMT), 0) FROM PAY_DEPOSIT_PAYOUT_REQUEST WHERE MEMBER_ID IN (?, ?) AND PAYOUT_STATUS_CD = 'REQUESTED'", s, t))
                .as("돈의 합 %s", why).isEqualTo(all);
        for (long m : new long[]{s, t}) {
            assertThat(n("SELECT COALESCE(SUM(DEPOSIT_AMT), 0) FROM PAY_DEPOSIT_LEDGER WHERE MEMBER_ID = ?", m)).as("원장의 합 = 잔액 %s", why).isEqualTo(deposits.balance(m)).isNotNegative();
        }
        for (String rule : List.of("DEPOSIT_BALANCE_SUM", "DEPOSIT_RESTORE_SUM")) assertThat(sums.find(rule, 0, Long.MAX_VALUE, null, 100)).as("%s %s", rule, why).isEmpty();
    }

    private void finish(long id, Object why) {
        assertThat(outcome(() -> approve(id))).as("%s", why).isEqualTo("COMPLETED");
        assertThat(status(s)).isEqualTo("MERGED");
        assertThat(deposits.balance(s)).as("합쳐진 회원에게 남은 돈 %s", why).isZero();
    }

    // ---------------------------------------------------------------- 시험

    @Test
    @DisplayName("없어지는 회원의 출금 신청 셋과 병합 승인을 겹쳐도: 신청은 많아야 하나만 되고, 하나라도 되면 병합이 기다리며, 병합이 먼저면 옛 계정으로 돈이 나가지 않는다")
    void requestVersusMerge() throws Exception {
        List<String> seen = new ArrayList<>();
        for (int i = 0; i < ROUNDS; i++) {
            if (i > 0) members();
            give(s, CASH);
            give(t, 5_000);
            long id = ask(), from = s;
            String fp = merges.preview(id).fingerprint(), hash = opened(id);
            Callable<?> three = () -> together(() -> payout(from, 6_000), () -> together(() -> payout(from, 6_000), () -> payout(from, 6_000), 0), 0);
            List<String> r = together(() -> merges.approve(id, APPROVER, fp, hash).mergeStatusCd, three, 10 - i * 4);
            long made = n("SELECT COUNT(*) FROM PAY_DEPOSIT_PAYOUT_REQUEST WHERE MEMBER_ID = ? AND PAYOUT_STATUS_CD = 'REQUESTED'", s);
            seen.add(r + " " + state(id) + " " + made);
            assertThat(r.toString()).as("%d번째 %s", i, seen).doesNotContain("오류:");
            sound(15_000, seen);
            if (state(id).equals("COMPLETED")) {
                assertThat(made).as("합쳐진 계정의 출금 신청 %s", seen).isZero();
                assertThat(deposits.balance(t)).isEqualTo(15_000);
            } else {
                assertThat(made).as("병합이 물러난 까닭은 출금 신청이다 %s", seen).isEqualTo(1);
                long p = n("SELECT DEPOSIT_PAYOUT_REQUEST_ID FROM PAY_DEPOSIT_PAYOUT_REQUEST WHERE MEMBER_ID = ? AND PAYOUT_STATUS_CD = 'REQUESTED'", s);
                assertThat(outcome(() -> approve(id))).as("신청이 남아 있으면 다시 승인해도 거절").startsWith("거절:");
                payouts.cancel(s, p);
                finish(id, seen);
            }
            // 합쳐진 뒤 옛 로그인으로 들어온 신청과 취소는 돈을 움직이지 못한다
            assertThat(outcome(() -> payout(from, 1_000))).as("옛 계정의 신청 %s", seen).startsWith("거절:");
            assertThat(deposits.balance(t)).isEqualTo(15_000);
            sound(15_000, seen);
        }
        System.out.println("[M3] 신청 " + seen);
        assertThat(seen).as("병합이 먼저인 차례").anyMatch(x -> x.contains(" COMPLETED 0")).as("신청이 먼저인 차례").anyMatch(x -> x.contains(" REQUESTED 1"));
    }

    @Test
    @DisplayName("출금 취소와 병합 승인을 겹쳐도: 돌려준 돈은 한 번만이고, 끝나면 남는 회원이 전부 갖는다. 남이 취소하지 못한다")
    void cancelVersusMerge() throws Exception {
        List<String> seen = new ArrayList<>();
        for (int i = 0; i < ROUNDS; i++) {
            if (i > 0) members();
            give(s, CASH);
            long p = payouts.request(s, UUID.randomUUID().toString(), 7_000).id, id = ask(), from = s, other = t;
            assertThat(outcome(() -> payouts.cancel(other, p))).startsWith("거절:");
            String fp = merges.preview(id).fingerprint(), hash = opened(id);
            List<String> r = together(() -> merges.approve(id, APPROVER, fp, hash).mergeStatusCd, () -> together(() -> payouts.cancel(from, p).status, () -> payouts.cancel(from, p).status, 0), 10 - i * 3);
            seen.add(r + " " + state(id));
            assertThat(r.toString()).as("%d번째 %s", i, seen).doesNotContain("오류:");
            sound(CASH, seen);
            assertThat(n("SELECT COUNT(*) FROM PAY_DEPOSIT_LEDGER WHERE DEPOSIT_PAYOUT_REQUEST_ID = ? AND DEPOSIT_TRANSACTION_TYPE_CD = 'PAYOUT_CANCEL'", p)).as("%s", seen).isEqualTo(1);
            if (!state(id).equals("COMPLETED")) finish(id, seen);
            assertThat(deposits.balance(t)).isEqualTo(CASH);
            sound(CASH, seen);
        }
        System.out.println("[M3] 취소 " + seen);
    }

    @Test
    @DisplayName("남는 회원이 합친 뒤의 돈까지 출금하려는 신청과 병합을 겹쳐도: 있는 돈을 넘겨 나가지 않는다")
    void survivorVersusMerge() throws Exception {
        List<String> seen = new ArrayList<>();
        for (int i = 0; i < ROUNDS; i++) {
            if (i > 0) members();
            give(s, CASH);
            give(t, 5_000);
            long id = ask(), to = t;
            String fp = merges.preview(id).fingerprint(), hash = opened(id);
            List<String> r = together(() -> merges.approve(id, APPROVER, fp, hash).mergeStatusCd, () -> together(() -> payout(to, 12_000), () -> payout(to, 4_000), 0), 10 - i * 4);
            seen.add(r + " " + state(id));
            assertThat(r.toString()).as("%d번째 %s", i, seen).doesNotContain("오류:");
            sound(15_000, seen);
        }
        System.out.println("[M3] 남는 회원 " + seen);
    }
}
