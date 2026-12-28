package com.shop.settlement;

import com.shop.settlement.RevenueMapper.SettlementMonth;
import com.shop.settlement.RevenueRows.*;
import com.shop.payment.pg.PgClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.stream.Collectors;

/**
 * 매출 인식. 주문 하나의 배송 완료, 되돌림, 반품을 기록한 차례로 읽어, 원장에 없는 것만 넣는다.
 * 주문과 배송 행은 잠그지 않는다. 고객 업무가 정산을 기다리지 않게 하기 위해서다. 읽은 뒤에 생긴 일은 다음 실행이 넣는다.
 * 넣는 달은 일이 생긴 달이고, 그 달이 이미 가마감됐으면 다음 열린 달에 원래 달을 적어 넣는다. 달을 공유로 잠가 넣는 동안 가마감할 수 없다.
 */
@Service
public class RevenueService {

    private static final DateTimeFormatter YM = DateTimeFormatter.ofPattern("yyyyMM");

    private boolean includeFake;

    @Autowired
    void configurePayments(@Value("${shop.settlement.include-fake:false}") boolean enabled,
                           @Value("${shop.environment:}") String environment, List<PgClient> clients) {
        if (enabled && (!"test".equals(environment) || clients.isEmpty()
                || clients.stream().anyMatch(c -> !"FAKE".equals(c.environmentCode()))))
            throw new IllegalStateException("가짜 결제를 넣는 정산은 가짜 결제사만 연결한 시험 환경에서만 가능합니다.");
        includeFake = enabled;
    }

    private final RevenueMapper mapper;
    private final SettlementRules rules;
    private final Clock clock;

    public RevenueService(RevenueMapper mapper, SettlementRules rules, Clock clock) {
        this.mapper = mapper;
        this.rules = rules;
        this.clock = clock;
    }

    /** 사람이 봐야 하는 자료. 짐작해서 넣지 않고 그 주문을 통째로 되돌린다 */
    public static class UnclearException extends RuntimeException {
        public UnclearException(String m) { super(m); }
    }

    /**
     * 장부를 시작한 달부터 이번 달까지 정산 달을 연다. 첫 달은 처음 값을 승인한 뒤 사람이 열어야 하므로 여기서 만들지 않는다.
     * @return 첫 달. 아직 시작하지 않았으면 null
     */
    @Transactional
    public YearMonth openMonths() {
        List<Month> have = mapper.findMonths();
        if (have.isEmpty()) return null;
        YearMonth now = YearMonth.now(clock);
        for (YearMonth m = YearMonth.parse(have.getLast().closingYm, YM).plusMonths(1); !m.isAfter(now); m = m.plusMonths(1)) {
            SettlementMonth row = new SettlementMonth();
            row.closingYm = m.format(YM);
            mapper.insertMonth(row);
        }
        return YearMonth.parse(have.getFirst().closingYm, YM);
    }

    @Transactional(readOnly = true)
    public List<Long> pendingOrders(LocalDateTime from, YearMonth first, long after, int limit) {
        return mapper.findPendingOrders(from, first.atDay(1).atStartOfDay(), after, limit);
    }

    /**
     * 주문 하나 = 트랜잭션 하나.
     * @param notice 넣을 수 있는 줄은 넣었지만 사람이 알아야 하는 것. 주문을 멈추는 것은 UnclearException이다
     * @return 넣은 줄 수
     */
    @Transactional
    public int recognize(long orderId, YearMonth first, Consumer<String> notice) {
        Order o = mapper.findOrder(orderId);
        if (o == null || !countable(o, notice)) return 0;
        Map<Long, Item> items = mapper.findItems(orderId).stream().collect(Collectors.toMap(i -> i.orderItemId, i -> i));
        Book book = new Book(o, mapper.findLines(orderId), items, notice);
        LocalDateTime start = first.atDay(1).atStartOfDay();
        if (mapper.hasUndetailedRefund(orderId, start))
            throw new UnclearException("판매 후 환불 상세가 없거나 금액 표현 승인을 기다리는 환불이 있음: 주문 " + orderId);
        for (Event e : events(orderId, items, book, start)) {
            Item it = items.get(e.orderItemId);
            if (it == null) throw new UnclearException("주문 상품이 없음: " + e.orderItemId);
            // 장부를 열기 전에 끝난 일. 열기 전 날짜라도 연 뒤에 적은 것은 열 때 몰랐던 것이라 열린 달에 넣는다
            if (e.occurredAt.isBefore(start) && e.recordedAt.isBefore(start)) {
                book.beforeBooks(it, e);
                continue;
            }
            switch (e.kind) {
                case "DELIVERED" -> delivered(book, it, e);
                case "REVERTED" -> reverted(book, it, e);
                default -> returned(book, it, e);
            }
        }
        shortageFees(book, start);
        return book.added;
    }

    /** 배송 완료, 되돌림, 반품을 기록한 차례로. 상품 → 이력 → 반품 순으로 읽으므로 반품이 상품보다 새것일 수는 있어도 옛것일 수는 없다 */
    private List<Event> events(long orderId, Map<Long, Item> items, Book book, LocalDateTime start) {
        List<Event> all = new ArrayList<>(mapper.findEvents(orderId));
        Map<Long, Integer> known = new HashMap<>();   // 처음 줄의 수량. 정정은 기록만 고치므로 주문의 반품 수량은 처음 줄과 맞는다
        Set<Long> detailedAfter = new HashSet<>();   // 장부를 연 뒤에 적은 금액 상세가 있는 주문 상품
        for (ReturnDetail d : mapper.findReturns(orderId)) {
            if (d.invalidSource) throw new UnclearException("환불 요청이나 신청 상품이 맞지 않음: 반품 상세 " + d.returnDetailId);
            List<ReturnDetail> chain = book.chains.computeIfAbsent(d.processKeyVal, k -> new ArrayList<>());
            if (d.correctionSn != chain.size() || !chain.isEmpty() && chain.getFirst().orderItemId != d.orderItemId)
                throw new UnclearException("반품 상세의 순번이나 주문 상품이 맞지 않음: " + d.returnDetailId);
            chain.add(d);
            if (d.correctionSn == 0 && d.claimItemId != null) known.merge(d.orderItemId, d.qty, Integer::sum);
            if (d.correctionSn == 0 && !d.recordedAt.isBefore(start)) detailedAfter.add(d.orderItemId);
            LocalDateTime at = d.correctionSn == 0 && rules.returnOnRefund() ? d.refundedAt : d.confirmedAt;
            if (at == null) continue;   // 환불한 날에 빼기로 했고 아직 환불 전
            Event e = new Event();
            e.kind = "RETURNED";
            e.sourceId = d.returnDetailId;
            e.orderItemId = d.orderItemId;
            e.qty = d.qty;
            e.occurredAt = d.correctionSn == 0 ? at : d.recordedAt;
            e.recordedAt = d.recordedAt;
            e.detail = d;
            all.add(e);
        }
        for (Item i : items.values()) {
            int missing = i.returnedQty - known.getOrDefault(i.orderItemId, 0);
            // 개장 전에 이미 끝났다고 확인되는 반품만 과거 수량에서 뺀다.
            if (i.missingClaimAt != null && !i.missingClaimAt.isBefore(start)
                    || missing > 0 && !endedBefore(i, start, detailedAfter.contains(i.orderItemId)))
                throw new UnclearException("금액 상세가 없는 반품이 있음: 주문 상품 " + i.orderItemId + " " + i.returnedQty + "/" + known.getOrDefault(i.orderItemId, 0));
            if (missing > 0) book.returnedBefore(i.orderItemId, missing);
        }
        all.sort(Comparator.comparing((Event e) -> e.recordedAt).thenComparing(e -> e.sourceId));
        return all;
    }

    /**
     * 상세가 없는 반품이 장부를 열기 전에 끝났나. 일부 반품은 반품 완료 이력을 남기지 않으므로 신청이 끝난 때를 먼저 본다.
     * 연 뒤에 전량 반품이 됐으면 연 뒤에 적은 상세가 있어야 한다. 없으면 상세 없는 반품이 연 뒤에도 있었던 것이다. 끝난 때를 모르면 아니라고 본다
     */
    private static boolean endedBefore(Item i, LocalDateTime start, boolean detailedAfter) {
        boolean claimBefore = i.missingClaimAt != null && i.missingClaimAt.isBefore(start);
        if (i.lastReturnedAt == null) return claimBefore;
        return i.lastReturnedAt.isBefore(start) || claimBefore && detailedAfter;
    }

    /** 계정 종류와 관계없이 승인 당시의 연결만 본다. */
    boolean countable(Order o, Consumer<String> notice) {
        if ("LIVE".equals(o.pgEnvironmentCd) || includeFake && "FAKE".equals(o.pgEnvironmentCd)) return true;
        if (!"FAKE".equals(o.pgEnvironmentCd) && !"PG_TEST".equals(o.pgEnvironmentCd))
            throw new UnclearException("승인 결제 구분이 없거나 섞인 주문 " + o.orderId);
        notice.accept("정산 제외 " + o.pgEnvironmentCd + " 주문 " + o.orderId + " 결제 " + o.paymentCount + "건 " + o.approvedAmt + "원");
        return false;
    }

    private void delivered(Book b, Item it, Event e) {
        String key = "RECOGNIZE:" + e.sourceId;
        if (b.has(key)) return;
        // 열기 전에 반품된 수량은 원장에 줄이 없으므로 따로 뺀다
        int required = e.qty > 0 ? e.qty : it.orderQty - it.canceledQty, qty = required - b.returned(it.orderItemId) - b.oldClaimReturned.getOrDefault(it.orderItemId, 0);
        if (b.held(it.orderItemId) != 0) throw new UnclearException("이미 매출로 넣은 상품이 다시 배송 완료됨: 주문 상품 " + it.orderItemId);
        if (qty < 1) return;
        Line l = b.line(key, "RECOGNITION", e, monthOf(e.occurredAt));
        l.orderItemStatusHistId = e.sourceId;
        fill(l, it, RevenueAmounts.recognized(sold(it), qty), qty);
        b.insert(l);
        if (!b.feeLive() && b.old.isEmpty()) deliveryFee(b, e);   // 장부를 열기 전에 배송 완료된 상품이 있으면 배송비도 그때의 것이다
    }

    /** 고객이 낸 배송비를 첫 배송 완료 때 한 번. 할인은 기본 배송비에서 먼저 뺀다 */
    private void deliveryFee(Book b, Event e) {
        Order o = b.order;
        long offBase = Math.min(o.deliveryFeeDiscountAmt, o.baseDeliveryFeeAmt);
        fee(b, "DELIVERY_FEE:BASE:" + o.orderId + ":" + e.sourceId, "BASE", o.baseDeliveryFeeAmt - offBase, e, null);
        fee(b, "DELIVERY_FEE:REMOTE_AREA:" + o.orderId + ":" + e.sourceId, "REMOTE_AREA", o.remoteAreaDeliveryFeeAmt - (o.deliveryFeeDiscountAmt - offBase), e, null);
    }

    private void fee(Book b, String key, String type, long amt, Event e, Line original) { fee(b, key, "DELIVERY_FEE", type, amt, e, original, null); }

    private void fee(Book b, String key, String event, String type, long amt, Event e, Line original, ReturnDetail d) {
        if (amt == 0 || b.has(key)) return;
        Line l = b.line(key, event, e, original == null ? monthOf(e.occurredAt) : original.originalRecognitionYm);
        l.feeTypeCd = type;
        l.taxationTypeCd = "TAXABLE";
        l.originalRevenueLedgerId = original == null ? null : original.revenueLedgerId;
        l.grossSalesAmt = l.netRevenueAmt = amt;
        long had = original == null ? 0 : b.feeLeft(original);   // 남은 배송비의 부가세가 달라진 만큼. 다 돌려주면 합이 0이다
        l.vatAmt = rules.vat(had + amt) - rules.vat(had);
        if (d != null) {
            l.claimItemId = d.claimItemId;
            l.refundRequestId = d.refundRequestId;
        }
        l.supplyRevenueAmt = amt - l.vatAmt;
        b.insert(l);
    }

    private void reverted(Book b, Item it, Event e) {
        // 재배송 매출이 생긴 뒤에도 앞선 이행 조정은 다시 되돌리지 않는다.
        if (b.has("PRE_OPENING_REVERSAL:" + e.sourceId)) return;
        if (b.lastRecognition(it.orderItemId) == null && b.old.containsKey(it.orderItemId)) {
            preOpeningReverted(b, it, e);
            return;
        }
        String key = "REVERSE:" + e.sourceId;
        if (b.has(key)) return;
        int held = b.held(it.orderItemId);
        if (held == 0) return;   // 이미 다 반품된 것
        Line original = b.lastRecognition(it.orderItemId);
        // 다시 배송 완료된 것을 앞의 되돌림으로 지우지 않는다. 되돌림은 그 전의 인식만 되돌린다
        if (original.orderItemStatusHistId != null && original.orderItemStatusHistId > e.sourceId) throw new UnclearException("되돌림이 나중 배송 완료보다 늦게 들어옴: 주문 상품 " + it.orderItemId);
        Line l = b.line(key, "RECOGNITION_REVERSAL", e, original.originalRecognitionYm);
        l.orderItemStatusHistId = e.sourceId;
        cost(l, original, -held);
        fill(l, it, b.left(it.orderItemId).negate(), -held);
        b.insert(l);
        if (b.nothingDelivered()) for (Line f : b.liveFees()) fee(b, "REVERSE_FEE:" + f.revenueLedgerId + ":" + e.sourceId, f.feeTypeCd, -b.feeLeft(f), e, f);
    }

    /** 반품 금액 상세의 한 줄. 순번 0이면 새 줄, 그 뒤는 바로 앞 줄과의 차이만  */
    private void returned(Book b, Item it, Event e) {
        ReturnDetail d = e.detail;
        Line root = b.root(d);
        if (d.correctionSn > 0) {
            corrected(b, it, e, root);
            return;
        }
        if (root != null) return;   // 이 줄에서 나오는 원장 줄은 한 트랜잭션에서 모두 들어간다
        Line original = b.lastRecognition(it.orderItemId);
        if (original == null && b.old.containsKey(it.orderItemId)) preOpeningReturned(b, it, e);
        else {
            if (original == null) throw new UnclearException("매출로 넣은 적이 없는 상품의 반품: 주문 상품 " + it.orderItemId);
            int held = b.held(it.orderItemId);
            if (d.qty > held) throw new UnclearException("갖고 있는 수량보다 많은 반품: 주문 상품 " + it.orderItemId + " " + d.qty + "/" + held);
            Line l = b.line((d.claimItemId == null ? "MISSING_REFUND:" : "RETURN:") + d.returnDetailId, "RETURN", e, original.originalRecognitionYm);
            l.originalRevenueLedgerId = original.revenueLedgerId;
            l.claimItemId = d.claimItemId;
            cost(l, original, -d.qty);
            fill(l, it, minus(it, d, b.left(it.orderItemId)), -d.qty);
            b.insert(l);
        }
        claimFee(b, e, "RETURN_DELIVERY", d.returnFeeAmt);
        claimFee(b, e, "POINT_SHORTAGE", d.pointShortageAmt);
        waivedFee(b, e, d.waivedDeliveryFeeAmt);
        refundFee(b, e, d.deliveryFeeRefundAmt);
    }

    /** 장부를 열기 전에 판 상품. 없던 매출 줄을 지어내지 않고 이행 조정으로 따로 적는다. 단가는 처음 값에서 월 준비가 채운다 */
    private void preOpeningReturned(Book b, Item it, Event e) {
        ReturnDetail d = e.detail;
        String prefix = d.claimItemId == null ? "PRE_OPENING_RETURN:MISSING:" : "PRE_OPENING_RETURN:";
        Line l = preOpening(b, it, e, prefix + d.returnDetailId, d.qty);
        l.claimItemId = d.claimItemId;
        l.refundRequestId = d.refundRequestId;
        fill(l, it, minus(it, d, null), -d.qty);
        b.insert(l);
    }

    private void preOpeningReverted(Book b, Item it, Event e) {
        String key = "PRE_OPENING_REVERSAL:" + e.sourceId;
        int left = b.oldLeft(it.orderItemId);
        if (left == 0) return;
        Line l = preOpening(b, it, e, key, left);
        // 열기 전에 이미 반품된 것이 있으면 그때 얼마를 돌려줬는지 여기서 알 수 없다
        if (left != b.oldDeliveredQty(it.orderItemId)) throw new UnclearException("일부 반품된, 장부를 열기 전 판매의 배송 완료를 되돌림: 주문 상품 " + it.orderItemId);
        fill(l, it, RevenueAmounts.recognized(sold(it), left).negate(), -left);
        b.insert(l);
    }

    private Line preOpening(Book b, Item it, Event e, String key, int qty) {
        Event delivered = b.old.get(it.orderItemId);
        if (qty > b.oldLeft(it.orderItemId)) throw new UnclearException("장부를 열기 전에 판 수량보다 많은 반품: 주문 상품 " + it.orderItemId);
        Line l = b.line(key, "PRE_OPENING_RETURN", e, monthOf(delivered.occurredAt));
        l.orderItemStatusHistId = delivered.sourceId;
        return l;
    }

    /** 정정은 기록만 고친 것이다. 처음 줄을 먼저 넣은 뒤 구분마다 차이만 넣고, 처음에 0원이라 줄이 없던 구분은 새 줄을 만든다 */
    private void corrected(Book b, Item it, Event e, Line root) {
        ReturnDetail d = e.detail, before = b.chains.get(d.processKeyVal).stream().filter(x -> x.correctionSn == d.correctionSn - 1).findFirst()
                .orElseThrow(() -> new UnclearException("앞 줄이 없는 반품 정정: " + d.returnDetailId));
        if (root == null) {   // 처음 줄이 아직 들어가지 않았거나(환불 전), 장부를 열기 전에 끝난 반품이다
            if (b.closedBefore.contains(d.processKeyVal)) b.notice.accept("장부를 열기 전에 끝난 반품의 정정이라 넣지 않음: 반품 상세 " + d.returnDetailId);
            return;
        }
        long gross = d.grossSalesAmt - before.grossSalesAmt, discount = d.discountAmt - before.discountAmt, point = d.pointAmt - before.pointAmt;
        int qty = d.qty - before.qty;
        String key = "CORRECT:" + root.revenueLedgerId + ":" + d.correctionSn;
        if ((gross != 0 || discount != 0 || point != 0 || qty != 0) && !b.has(key)) {
            if (qty > (Book.preOpening(root) ? b.oldLeft(it.orderItemId) : b.held(it.orderItemId))) throw new UnclearException("갖고 있는 수량보다 많은 반품 정정: 주문 상품 " + it.orderItemId);
            Line l = b.line(key, "CORRECTION", e, root.originalRecognitionYm);
            l.originalRevenueLedgerId = root.revenueLedgerId;
            l.claimItemId = d.claimItemId;
            cost(l, root, -qty);
            long net = gross - discount - point, vat = Book.preOpening(root) ? vat(it, d.netAmt()) - vat(it, before.netAmt()) : 0;
            if (!Book.preOpening(root)) {
                RevenueAmounts left = b.left(it.orderItemId);
                if (net > left.net()) throw new UnclearException("남은 매출보다 많은 반품 정정: 주문 상품 " + it.orderItemId);
                vat = left.vat() - vat(it, left.net() - net);
            }
            fill(l, it, new RevenueAmounts(-gross, -discount, -point, -net, -vat), -qty);
            b.insert(l);
        }
        correctFee(b, e, "CLAIM_FEE:RETURN_DELIVERY:", d.returnFeeAmt - before.returnFeeAmt, amt -> claimFee(b, e, "RETURN_DELIVERY", amt));
        correctFee(b, e, "CLAIM_FEE:POINT_SHORTAGE:", d.pointShortageAmt - before.pointShortageAmt, amt -> claimFee(b, e, "POINT_SHORTAGE", amt));
        long waived = d.waivedDeliveryFeeAmt - before.waivedDeliveryFeeAmt;
        Line w = b.find("DELIVERY_FEE:WAIVED:" + b.order.orderId);
        boolean here = w != null && w.occurredAt.equals(e.occurredAt) && Objects.equals(w.claimItemId, d.claimItemId);   // 이 정정이 앞서 만든 줄
        boolean earlier = b.chains.get(d.processKeyVal).stream().anyMatch(x -> x.correctionSn < d.correctionSn && x.waivedDeliveryFeeAmt != 0);
        if (waived != 0 && w != null && earlier) fee(b, "CORRECT:" + w.revenueLedgerId + ":" + d.correctionSn, "CORRECTION", w.feeTypeCd, waived, e, w, d);
        else if (waived != 0 && !here) waivedFee(b, e, waived);
        // 돌려준 처음 배송비는 줄이 여럿일 수 있고, 정정은 돈을 움직이지 않는다. 어느 줄을 고칠지 짐작하지 않는다
        if (d.deliveryFeeRefundAmt != before.deliveryFeeRefundAmt) throw new UnclearException("돌려준 배송비의 정정: 반품 상세 " + d.returnDetailId);
    }

    private void correctFee(Book b, Event e, String prefix, long diff, LongConsumer fresh) {
        if (diff == 0) return;
        ReturnDetail d = e.detail;
        Line first = b.chains.get(d.processKeyVal).stream().filter(x -> x.correctionSn < d.correctionSn).map(x -> b.find(prefix + x.returnDetailId)).filter(Objects::nonNull).findFirst().orElse(null);
        if (first == null) fresh.accept(diff);
        else fee(b, "CORRECT:" + first.revenueLedgerId + ":" + d.correctionSn, "CORRECTION", first.feeTypeCd, diff, e, first, d);
    }

    private void claimFee(Book b, Event e, String type, long amt) { fee(b, "CLAIM_FEE:" + type + ":" + e.detail.returnDetailId, "CLAIM_FEE", type, amt, e, null, e.detail); }

    /** 무료배송 조건이 깨져 다시 받은 처음 배송비. 주문마다 한 번이다 */
    private void waivedFee(Book b, Event e, long amt) {
        String key = "DELIVERY_FEE:WAIVED:" + b.order.orderId;
        if (amt == 0) return;
        if (b.has(key)) throw new UnclearException("무료배송비를 두 번 다시 받음: 주문 " + b.order.orderNo);
        fee(b, key, "DELIVERY_FEE", "WAIVED_REBILL", amt, e, null, e.detail);
    }

    /** 돌려준 배송비. 뺐다가 돌려준 무료배송비의 줄을 먼저, 그다음 처음 낸 기본, 도서산간 줄에서 뺀다  */
    private void refundFee(Book b, Event e, long amt) { refundFee(b, e, amt, b.refundableFees()); }

    private void refundFee(Book b, Event e, long amt, List<Line> fees) {
        long left = amt;
        for (Line f : fees) {
            long take = Math.min(left, b.feeLeft(f));
            if (take > 0) fee(b, "FEE_REFUND:" + f.revenueLedgerId + ":" + e.detail.refundRequestId, "DELIVERY_FEE", f.feeTypeCd, -take, e, f, e.detail);
            left -= Math.max(take, 0);
        }
        // 장부를 열기 전의 배송비는 되돌릴 줄이 없다. 상품 줄은 넣고 알린다 (확정_판매후환불상세, 건수를 센 뒤 정함)
        if (left > 0 && !b.old.isEmpty()) b.notice.accept("장부를 열기 전에 받은 배송비를 돌려줌, 넣지 않음: 주문 " + b.order.orderNo + " " + left);
        else if (left > 0) throw new UnclearException("돌려준 배송비가 매출로 넣은 배송비보다 많음: 주문 " + b.order.orderNo + " " + left);
    }

    /**
     * 결품이나 구매 확정 전 미수령의 환불에 더해 돌려준 배송비. 그 환불은 판매 후 환불 상세에 적지 않으므로 환불 요청에서 찾는다.
     * <ul>
     *   <li>처음 낸 배송비 : 상품이 모두 끝나면 상품 값의 환불 합계는 끝수까지 낸 상품 값과 같다. 그보다 많은 만큼이 배송비이고, 마지막 환불에만 더해진다.</li>
     *   <li>변심 반품에서 뺐다가 돌려준 무료배송비 : 뺀 뒤 처음 확정된 판매자 귀책 환불에 더해진다. 상품이 아직 남아도 그때 나갔으므로 끝난 수량의 상품 값과 견준다.</li>
     * </ul>
     * 뺀 금액이나 낸 배송비로 설명되지 않으면 짐작하지 않고 멈춘다.
     */
    private void shortageFees(Book b, LocalDateTime start) {
        List<Line> fees = b.refundableFees();
        Line rebill = b.waivedRebill();
        ReturnDetail cut = b.waivedCut();
        if (rebill == null && cut != null) {   // 뺀 배송비가 아직 매출에 들어가지 않았으면(환불 전) 들어간 뒤에 센다. 장부를 열기 전에 뺐으면 되돌릴 줄이 없다
            if (b.closedBefore.contains(cut.processKeyVal) && mapper.findShortageRefunds(b.order.orderId).stream().anyMatch(r -> after(r, cut)))
                b.notice.accept("장부를 열기 전에 뺀 배송비를 돌려줬을 수 있음, 넣지 않음: 주문 " + b.order.orderNo);
            return;
        }
        if (rebill == null && fees.stream().allMatch(f -> b.feeLeft(f) <= 0)) return;   // 넣은 배송비가 없거나 이미 다 되돌렸다
        long waived = rebill == null ? 0 : b.rebilled(rebill);
        boolean inDetail = waived > 0 && b.chains.values().stream().anyMatch(c -> c.getLast().deliveryFeeRefundAmt > 0);   // 상세가 있는 환불에서 돌려줬다
        List<Line> original = fees.stream().filter(f -> f != rebill).toList();
        Map<Long, List<ShortageRefund>> byItem = mapper.findShortageRefunds(b.order.orderId).stream().collect(Collectors.groupingBy(r -> r.orderItemId));
        for (Item it : b.items.values()) {
            List<ShortageRefund> refunds = byItem.getOrDefault(it.orderItemId, List.of());
            boolean ended = it.canceledQty + it.returnedQty == it.orderQty;
            if (refunds.isEmpty() || !ended && waived == 0) continue;
            ShortageRefund last = refunds.getLast();
            if (last.requestedAt.isBefore(start)) continue;
            if (b.oldClaimReturned.getOrDefault(it.orderItemId, 0) > 0) {   // 상세가 없는 옛 반품의 금액은 여기서 알 수 없다
                b.notice.accept("장부를 열기 전 반품이 섞여 돌려준 배송비를 셀 수 없음, 넣지 않음: 주문 " + b.order.orderNo + " 환불 요청 " + last.refundRequestId);
                continue;
            }
            long product = it.unitPriceAmt * it.orderQty - it.discountAmt, refunded = refunds.stream().mapToLong(r -> r.refundAmt).sum(), amt;
            List<ReturnDetail> details = b.chains.values().stream().map(List::getFirst).filter(d -> d.orderItemId == it.orderItemId).toList();
            if (ended) amt = refunded + details.stream().mapToLong(d -> d.grossSalesAmt - d.discountAmt).sum() - product;
            else {
                // 구매 확정 뒤 미수령은 취소 수량에 들어 있지만 상세에 따로 있다
                int qty = it.canceledQty - details.stream().filter(d -> d.claimItemId == null).mapToInt(d -> d.qty).sum();
                amt = refunded - Math.floorDiv(product * qty, (long) it.orderQty);
                long rounding = 2L * refunds.size() + 2;   // 환불마다 결제 금액과 적립금의 몫을 한 번씩 버린다
                if (Math.abs(amt) <= rounding) continue;
                if (waived > 2 * rounding && Math.abs(amt - waived) <= rounding) amt = waived;
                else throw new UnclearException("상품 값과 뺀 배송비로 설명되지 않는 환불: 주문 상품 " + it.orderItemId + " " + amt + "/" + waived);
            }
            if (amt == 0) continue;
            // 뺀 배송비가 있으면 그것부터 돌려준 것이다. 단순 변심이 섞인 주문은 처음 낸 배송비를 돌려주지 않는다
            long back = waived > 0 && !inDetail && amt >= waived ? waived : 0, rest = amt - back;
            long paid = b.order.baseDeliveryFeeAmt + b.order.remoteAreaDeliveryFeeAmt - b.order.deliveryFeeDiscountAmt;
            if (rest < 0 || rest > paid || rest > 0 && waived > 0 && rest != paid) throw new UnclearException("상품 값과 낸 배송비로 설명되지 않는 환불: 주문 상품 " + it.orderItemId + " " + amt + "/" + (paid + waived));
            if (back > 0) {
                ShortageRefund first = refunds.stream().filter(r -> after(r, cut)).findFirst()
                        .orElseThrow(() -> new UnclearException("배송비를 뺀 뒤의 환불이 없는데 돌려준 것으로 나옴: 주문 상품 " + it.orderItemId));
                shortageFee(b, first, back, List.of(rebill));
            }
            if (rest > 0) shortageFee(b, last, rest, original);
        }
    }

    /** 배송비를 뺀 반품보다 뒤에 만든 환불. 둘 다 주문을 잠그고 만들어 번호가 처리한 차례와 같다. 뺀 반품의 환불이 0원이라 요청이 없으면 때로 본다 */
    private static boolean after(ShortageRefund r, ReturnDetail cut) {
        return cut.refundRequestId != null ? r.refundRequestId > cut.refundRequestId : !r.requestedAt.isBefore(cut.recordedAt);
    }

    private void shortageFee(Book b, ShortageRefund r, long amt, List<Line> fees) {
        LocalDateTime at = rules.returnOnRefund() ? r.completedAt : r.requestedAt;
        if (at == null || fees.stream().anyMatch(f -> b.has("FEE_REFUND:" + f.revenueLedgerId + ":" + r.refundRequestId))) return;   // 환불 전이거나 이미 넣었다
        ReturnDetail d = new ReturnDetail();
        d.refundRequestId = r.refundRequestId;
        Event e = new Event();
        e.occurredAt = at;
        e.detail = d;
        refundFee(b, e, amt, fees);
    }

    /** 상세의 금액을 뺀다. 부가세는 고객에게 남은 매출의 부가세가 줄어든 만큼이라 다 반품하면 합이 0이다 @param left 남은 매출. 장부를 열기 전 판매면 null */
    private RevenueAmounts minus(Item it, ReturnDetail d, RevenueAmounts left) {
        long net = d.netAmt();
        if (left != null && net > left.net()) throw new UnclearException("남은 매출보다 많은 반품 금액: 주문 상품 " + it.orderItemId + " " + net + "/" + left.net());
        long vat = left == null ? vat(it, net) : left.vat() - vat(it, left.net() - net);
        return new RevenueAmounts(-d.grossSalesAmt, -d.discountAmt, -d.pointAmt, -net, -vat);
    }

    private long vat(Item it, long net) { return "TAXABLE".equals(it.taxationTypeCd) ? rules.vat(net) : 0; }

    /** 처음 인식한 단가로 되돌린다. 아직 모르면 월 준비가 함께 채운다 */
    private static void cost(Line l, Line original, int qty) {
        l.originalRevenueLedgerId = original.revenueLedgerId;
        l.unitCostAmt = original.unitCostAmt;
        if (original.unitCostAmt != null) l.costAmt = original.unitCostAmt.multiply(BigDecimal.valueOf(qty)).setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    private RevenueAmounts.Sold sold(Item i) { return new RevenueAmounts.Sold(i.unitPriceAmt, i.discountAmt, i.pointAmt, i.orderQty, "TAXABLE".equals(i.taxationTypeCd) ? rules.vatRounding() : null); }

    private static void fill(Line l, Item it, RevenueAmounts a, int qty) {
        l.recognizedQty = qty;
        l.grossSalesAmt = a.gross();
        l.discountAmt = a.discount();
        l.pointUsedAmt = a.point();
        l.netRevenueAmt = a.net();
        l.vatAmt = a.vat();
        l.supplyRevenueAmt = a.net() - a.vat();
        l.taxationTypeCd = it.taxationTypeCd;
        l.brandId = it.brandId;
        l.styleId = it.styleId;
        l.skuId = it.skuId;
        l.affiliateId = it.affiliateId;
        l.orderItemId = it.orderItemId;
    }

    private static String monthOf(LocalDateTime at) { return at.format(YM); }

    /** 주문 하나의 원장. 지금까지의 줄에 이번에 넣은 줄을 이어 센다 */
    private class Book {
        final Order order;
        final List<Line> lines;
        final Map<String, String> months = new HashMap<>();
        /** 장부를 열기 전에 배송 완료되고 되돌리지 않은 주문 상품 */
        final Map<Long, Event> old = new HashMap<>();
        final Map<Long, Integer> oldReturned = new HashMap<>();
        /** 그중 신청이 있는 반품만. 미수령 환불은 취소 수량에 들어 있어 다시 배송 완료될 때 또 빼지 않는다 */
        final Map<Long, Integer> oldClaimReturned = new HashMap<>();
        /** 반품 처리 키마다 처음 줄과 정정 줄 */
        final Map<String, List<ReturnDetail>> chains = new HashMap<>();
        final Map<Long, Item> items;
        final Consumer<String> notice;
        /** 장부를 열기 전에 끝난 반품의 처리 키 */
        final Set<String> closedBefore = new HashSet<>();
        int added;

        Book(Order order, List<Line> lines, Map<Long, Item> items, Consumer<String> notice) {
            this.items = items;
            this.notice = notice;
            this.order = order;
            this.lines = new ArrayList<>(lines);
        }

        void beforeBooks(Item it, Event e) {
            if ("DELIVERED".equals(e.kind)) old.put(it.orderItemId, e);
            else if ("REVERTED".equals(e.kind)) old.remove(it.orderItemId);
            else if (e.detail.correctionSn == 0) {
                if (e.detail.claimItemId != null) returnedBefore(it.orderItemId, e.qty);
                else oldReturned.merge(it.orderItemId, e.qty, Integer::sum);
                closedBefore.add(e.detail.processKeyVal);
            }
        }

        /** 장부를 열기 전에 끝난, 신청이 있는 반품 */
        void returnedBefore(long itemId, int qty) {
            oldReturned.merge(itemId, qty, Integer::sum);
            oldClaimReturned.merge(itemId, qty, Integer::sum);
        }

        /** 미수령 환불도 취소 수량에 들어가므로 지금의 취소 수량을 과거 배송에서 빼지 않는다. */
        int oldDeliveredQty(long itemId) {
            Event delivery = old.get(itemId);
            if (delivery == null) throw new UnclearException("열기 전 배송 완료 이력이 없음: 주문 상품 " + itemId);
            int qty = delivery.qty;
            Item i = items.get(itemId);
            if (qty == 0 && i.canceledQty == 0) return i.orderQty;
            if (qty < 1 || qty > i.orderQty)
                throw new UnclearException("열기 전 배송 완료 판정 수량을 확인할 수 없음: 주문 상품 " + itemId);
            return qty;
        }

        int oldLeft(long itemId) {
            return oldDeliveredQty(itemId) - oldReturned.getOrDefault(itemId, 0)
                    + lines.stream().filter(l -> l.orderItemId != null && l.orderItemId == itemId && beforeStart(l)).mapToInt(l -> l.recognizedQty).sum();
        }

        Line find(String key) { return lines.stream().filter(l -> l.ledgerKeyVal.equals(key)).findFirst().orElse(null); }

        static boolean preOpening(Line l) { return "PRE_OPENING_RETURN".equals(l.revenueEventCd); }

        /** 장부를 열기 전 판매의 줄과 그 정정. 원장의 매출과 섞어 세지 않는다 */
        private boolean beforeStart(Line l) {
            return preOpening(l) || "CORRECTION".equals(l.revenueEventCd) && lines.stream().anyMatch(o -> o.revenueLedgerId.equals(l.originalRevenueLedgerId) && preOpening(o));
        }

        /** 그 반품의 처음 상세로 넣은 상품 줄 */
        Line root(ReturnDetail d) {
            long first = chains.get(d.processKeyVal).getFirst().returnDetailId;
            return lines.stream().filter(l -> l.ledgerKeyVal.equals("RETURN:" + first) || l.ledgerKeyVal.equals("PRE_OPENING_RETURN:" + first) || l.ledgerKeyVal.equals("PRE_OPENING_RETURN:MISSING:" + first) || l.ledgerKeyVal.equals("MISSING_REFUND:" + first)).findFirst().orElse(null);
        }

        /** 그 배송비 줄에서 돌려주거나 고치고 남은 금액 */
        long feeLeft(Line f) { return f.netRevenueAmt + lines.stream().filter(l -> f.revenueLedgerId.equals(l.originalRevenueLedgerId)).mapToLong(l -> l.netRevenueAmt).sum(); }

        boolean has(String key) { return lines.stream().anyMatch(l -> l.ledgerKeyVal.equals(key)); }

        int held(long itemId) { return lines.stream().filter(l -> l.orderItemId != null && l.orderItemId == itemId && !beforeStart(l)).mapToInt(l -> l.recognizedQty).sum(); }

        RevenueAmounts left(long itemId) {
            return lines.stream().filter(l -> l.orderItemId != null && l.orderItemId == itemId && !beforeStart(l))
                    .map(l -> new RevenueAmounts(l.grossSalesAmt, l.discountAmt, l.pointUsedAmt, l.netRevenueAmt, l.vatAmt)).reduce(RevenueAmounts.ZERO, RevenueAmounts::plus);
        }

        int returned(long itemId) { return -lines.stream().filter(l -> l.orderItemId != null && l.orderItemId == itemId && !beforeStart(l) && ("RETURN".equals(l.revenueEventCd) || "CORRECTION".equals(l.revenueEventCd))).mapToInt(l -> l.recognizedQty).sum(); }

        Line lastRecognition(long itemId) { return lines.stream().filter(l -> "RECOGNITION".equals(l.revenueEventCd) && l.orderItemId == itemId).reduce((a, x) -> x).orElse(null); }

        /** 되돌리지 않은 첫 배송비 줄. 환불로 줄어든 배송비는 살아 있는 것으로 본다. 다시 넣지 않기 위해서다 */
        List<Line> liveFees() {
            return refundableFees().stream().filter(l -> !"WAIVED_REBILL".equals(l.feeTypeCd)).toList();
        }

        /** 환불은 무료배송 조건이 깨져 다시 받은 배송비도 원래 행을 가리켜 되돌린다. */
        List<Line> refundableFees() {
            return lines.stream().filter(l -> "DELIVERY_FEE".equals(l.revenueEventCd) && l.originalRevenueLedgerId == null)
                    .filter(l -> lines.stream().noneMatch(r -> r.ledgerKeyVal.startsWith("REVERSE_FEE:" + l.revenueLedgerId + ":")))
                    .sorted(Comparator.comparing(l -> !"WAIVED_REBILL".equals(l.feeTypeCd))).toList();
        }

        /** 변심 반품에서 뺀 무료배송비의 매출 줄. 주문에 하나다 */
        Line waivedRebill() { return refundableFees().stream().filter(l -> "WAIVED_REBILL".equals(l.feeTypeCd)).findFirst().orElse(null); }

        /** 그 줄에 정정까지 더한 금액. 돌려준 것은 빼지 않는다 */
        long rebilled(Line w) { return w.netRevenueAmt + lines.stream().filter(l -> "CORRECTION".equals(l.revenueEventCd) && w.revenueLedgerId.equals(l.originalRevenueLedgerId)).mapToLong(l -> l.netRevenueAmt).sum(); }

        /** 무료배송비를 뺀 반품의 처음 상세 */
        ReturnDetail waivedCut() { return chains.values().stream().filter(c -> c.getLast().waivedDeliveryFeeAmt > 0).map(List::getFirst).findFirst().orElse(null); }

        boolean feeLive() { return !liveFees().isEmpty(); }

        /** 배송 완료가 모두 되돌려졌나. 배송된 뒤 반품된 상품은 배송된 것이라 배송비를 되돌리지 않는다 */
        boolean nothingDelivered() {
            Set<Long> live = new HashSet<>();
            for (Line l : lines) {
                if ("RECOGNITION".equals(l.revenueEventCd)) live.add(l.orderItemId);
                else if ("RECOGNITION_REVERSAL".equals(l.revenueEventCd)) live.remove(l.orderItemId);
            }
            return live.isEmpty();
        }

        Line line(String key, String event, Event e, String originalYm) {
            Line l = new Line();
            l.ledgerKeyVal = key;
            l.revenueEventCd = event;
            l.occurredAt = e.occurredAt;
            l.recognitionYm = months.computeIfAbsent(monthOf(e.occurredAt), m -> {
                String open = mapper.lockOpenMonthFrom(m);
                if (open == null) throw new UnclearException("넣을 수 있는 열린 달이 없음: " + m);
                return open;
            });
            l.originalRecognitionYm = originalYm;
            l.orderId = order.orderId;
            l.orderNo = order.orderNo;
            l.salesChannelCd = order.salesChannelCd;
            return l;
        }

        void insert(Line l) {
            mapper.insertLine(l);
            lines.add(l);
            added++;
        }
    }

    /** 열린 달의 월 매출을 원장에서 다시 만든다. 가마감한 달은 건드리지 않는다  */
    @Transactional
    public int aggregateOpenMonths() {
        int n = 0;
        for (Month m : mapper.findMonths()) {
            if (!m.closingYm.equals(mapper.lockOpenMonthFrom(m.closingYm))) continue;
            aggregate(m.closingYm);
            n++;
        }
        return n;
    }

    /** 부르는 쪽이 그 달을 잠그고 미마감인 것을 확인한 뒤에 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void aggregate(String ym) {
        SettlementMonth row = new SettlementMonth();
        row.closingYm = ym;
        row.at = LocalDateTime.now(clock);
        mapper.deleteMonthlyRevenue(ym);
        mapper.insertMonthlyRevenue(row);
    }
}
