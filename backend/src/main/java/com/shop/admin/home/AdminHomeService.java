package com.shop.admin.home;

import com.shop.admin.query.AdminPaymentQueryService;
import com.shop.admin.query.AdminQueryService;
import com.shop.admin.query.AdminQueryService.OrderSearch;
import com.shop.admin.query.AdminQueryService.Paging;
import com.shop.admin.query.AdminQueryService.ShipmentSearch;
import com.shop.admin.service.AdminAuthorization;
import com.shop.claim.service.ReturnListService;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.service.StockExceptionService;
import com.shop.order.service.SupplyDeadlineService;
import com.shop.product.service.PriceChangeService;
import com.shop.product.service.StyleAdminService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;

/**
 * 관리자 홈.
 * <ul>
 *   <li>오늘의 할 일: 권한 있는 칸만 건수. 건수는 그 칸이 여는 목록과 같은 조건의 목록 서비스에서 센다 (담당 창고·브랜드 범위 그대로).
 *       숫자만이라 열람 사유·접속 기록을 남기지 않는다 (출고 정체 건수 와 같음).</li>
 *   <li>주문 처리 현황: 날짜별 결제 완료 주문(테스트 계정 제외)·창고 출발 출고·배송 완료 상품·구매 확정 상품.</li>
 *   <li>최근 발송 실패: 마지막 시도가 실패한 알림 5건, 종류·채널·사유·시각만.</li>
 * </ul>
 */
@Service
public class AdminHomeService {

    public static final int FLOW_MAX_DAYS = 31;
    static final int FAILED_DAYS = 7;
    static final int FAILED_LIMIT = 5;

    private final AdminHomeMapper mapper;
    private final AdminAuthorization authz;
    private final AdminQueryService queries;
    private final AdminPaymentQueryService payments;
    private final SupplyDeadlineService supply;
    private final StockExceptionService stockExceptions;
    private final StyleAdminService styles;
    private final PriceChangeService prices;
    private final ReturnListService returns;
    private final com.shop.admin.query.AdminStockMoveQueryService moves;
    private final Clock clock;

    public AdminHomeService(AdminHomeMapper mapper, AdminAuthorization authz, AdminQueryService queries, AdminPaymentQueryService payments,
                            SupplyDeadlineService supply, StockExceptionService stockExceptions, StyleAdminService styles,
                            PriceChangeService prices, ReturnListService returns, com.shop.admin.query.AdminStockMoveQueryService moves, Clock clock) {
        this.mapper = mapper;
        this.authz = authz;
        this.queries = queries;
        this.payments = payments;
        this.supply = supply;
        this.stockExceptions = stockExceptions;
        this.styles = styles;
        this.prices = prices;
        this.returns = returns;
        this.moves = moves;
        this.clock = clock;
    }

    /** 칸 코드 → 건수. 순서는 화면 순서. 권한이 없는 칸은 빠진다 */
    public record Todo(LocalDate baseDt, String roleNms, Map<String, Long> counts) {}

    @Transactional(readOnly = true)
    public Todo todo(long adminUserId) {
        Map<String, Long> c = new LinkedHashMap<>();
        counters(adminUserId).forEach((k, v) -> c.put(k, v.getAsLong()));
        return new Todo(LocalDate.now(clock), mapper.roleNames(adminUserId), c);
    }

    /** @param counts 읽은 칸 @param unread 볼 권한은 있으나 시간 안에 읽지 못한 칸. 0건이라는 뜻이 아니다 */
    public record TodoPart(Map<String, Long> counts, List<String> unread) {}

    /**
     * 급한 칸부터 읽고, budget이 지나면 남은 칸은 읽지 않고 이름만 돌려준다. 조회 하나가 each를 넘기면 그 칸만 끊고 다음 칸을 읽는다.
     * 부르는 쪽의 시간 제한보다 짧아야 한다: 제한을 넘기면 이미 읽은 칸까지 모두 잃는다
     * @param first 먼저 읽을 칸의 차례. 여기에 없는 칸은 그 뒤에 화면의 차례로
     */
    @Transactional(readOnly = true)
    public TodoPart todoWithin(long adminUserId, List<String> first, java.time.Duration budget, java.time.Duration each) {
        long started = nanos.getAsLong();
        return shortReads == null ? todoWithin(adminUserId, first, budget, started, java.util.function.Supplier::get) : shortReads.within(each, r -> todoWithin(adminUserId, first, budget, started, r::read));
    }

    private interface Read { Long read(java.util.function.Supplier<Long> query); }

    private TodoPart todoWithin(long adminUserId, List<String> first, java.time.Duration budget, long started, Read one) {
        Map<String, LongSupplier> all = counters(adminUserId);
        List<String> order = new ArrayList<>(first.stream().filter(all::containsKey).toList());
        all.keySet().stream().filter(k -> !order.contains(k)).forEach(order::add);
        Map<String, Long> c = new LinkedHashMap<>();
        List<String> unread = new ArrayList<>();
        for (String k : order) {
            Long n = nanos.getAsLong() - started >= budget.toNanos() ? null : one.read(all.get(k)::getAsLong);
            if (n == null) unread.add(k);
            else c.put(k, n);
        }
        return new TodoPart(c, List.copyOf(unread));
    }

    private com.shop.common.persistence.ShortReads shortReads;

    /** DB 없는 시험에서는 넣지 않는다. 그때는 조회를 끊지 않는다 */
    @org.springframework.beans.factory.annotation.Autowired
    void shortReads(com.shop.common.persistence.ShortReads shortReads) { this.shortReads = shortReads; }

    /** 흐른 시간. 시험에서 바꾼다 */
    LongSupplier nanos = System::nanoTime;

    /** 칸마다 세는 방법. 순서는 화면 순서이고, 권한이 없는 칸은 없다 */
    private Map<String, LongSupplier> counters(long adminUserId) {
        Set<String> perms = Set.copyOf(authz.permissions(adminUserId));
        LocalDate today = LocalDate.now(clock);
        Map<String, LongSupplier> c = new LinkedHashMap<>();
        if (perms.contains("ORD_ORDER:READ")) {
            c.put("PAYMENT_PENDING", () -> queries.countOrders(new OrderSearch(null, null, "PAYMENT_PENDING", null, null, null, null)));
            c.put("SUPPLY_OVERDUE", () -> mapper.countSupplyOverdue(today));
            c.put("ORDER_SHIPPED", () -> queries.countOrders(new OrderSearch(null, null, "SHIPPED", null, null, null, null)));
        }
        // 반품 도착 대기 : 주문 조회면 전부, 출고 조회만이면 담당 창고에서 나간 상품만 (반품 목록과 같은 범위)
        if (perms.contains("ORD_ORDER:READ")) c.put("RETURN_WAITING", () -> returns.waitingCount(null));
        else if (perms.contains("DLV_SHIPMENT:READ")) {
            List<Long> scopes = authz.warehouseScopes(adminUserId);
            c.put("RETURN_WAITING", () -> returns.waitingCount(scopes.contains(-1L) ? null : scopes));
        }
        // 창고 이동에서 모자라 취소할지 정해야 하는 이동
        if (perms.contains("ORD_ORDER:READ")) c.put("TRANSFER_SHORTAGE", () -> moves.countTransfers(new com.shop.admin.query.AdminStockMoveQueryService.TransferSearch(null, null, null, null, null, null, null, false, false, true), List.of(-1L)));
        if (perms.contains("DLV_SHIPMENT:READ")) {
            List<Long> scopes = authz.warehouseScopes(adminUserId);
            List<Long> ws = scopes.contains(-1L) ? null : scopes;
            for (String st : List.of("READY", "WAITING_STOCK", "WAREHOUSE_WORKING"))
                c.put("SHIPMENT_" + st, () -> shipments(new ShipmentSearch(null, null, st, null, null, null, null, null, null, false, true, false, false, false, false, false, null), ws));
            c.put("SHIPMENT_HOLD", () -> shipments(new ShipmentSearch(null, null, null, null, null, null, null, null, null, true, true, false, false, false, false, false, null), ws));
        }
        if (perms.contains("PAY_PAYMENT:READ")) {
            c.put("REFUND_DUE", () -> mapper.countRefundsDue(today));
            c.put("PAYMENT_EXCEPTION", () -> {
                Map<String, Object> ex = payments.exceptions(false);
                return ((List<?>) ex.get("payments")).size() + ((List<?>) ex.get("cancels")).size();
            });
        }
        if (perms.contains("INV_STOCK:READ")) {
            List<Long> scopes = authz.warehouseScopes(adminUserId);
            c.put("STOCK_EXCEPTION", () -> mapper.countCheckingExceptionsCapped(scopes.contains(-1L) ? null : scopes));
        }
        if (perms.contains("PRD_STYLE:READ")) {
            c.put("STYLE_INSPECTION", () -> styles.count(adminUserId, new StyleAdminService.Search(null, null, null, "REVIEW_REQUESTED", null, null, null)));
            c.put("STYLE_REVISION", () -> styles.count(adminUserId, new StyleAdminService.Search(null, null, null, "MODIFICATION_REQUESTED", null, null, null)));
        }
        if (perms.contains("PRD_PRICE_CHANGE:READ"))
            c.put("PRICE_APPROVAL", () -> prices.count(adminUserId, "ACTIVE", null, true, null, null, null));
        return c;
    }

    private long shipments(ShipmentSearch s, List<Long> scopes) {
        if (scopes != null && scopes.isEmpty()) return 0;
        return queries.countShipments(s, scopes);
    }

    // ---- 운영 도우미의 현황 도구가 읽는 것. 메뉴 권한과 담당 창고는 도구의 관문이 먼저 본다. warehouseIds가 null이면 전체

    public List<Map<String, Object>> orderStatuses(LocalDate from, LocalDate to) {
        return mapper.countOrdersByStatus(from == null ? null : from.atStartOfDay(), to == null ? null : to.plusDays(1).atStartOfDay());
    }

    public List<Map<String, Object>> openShipments(List<Long> warehouseIds) { return mapper.countOpenShipments(LocalDate.now(clock), warehouseIds); }

    public List<Map<String, Object>> stockByWarehouse(String styleNo, List<Long> warehouseIds) { return mapper.sumStockByWarehouse(styleNo, warehouseIds); }

    /** 판매량은 상품 통계 권한이 따로 있어야 보인다. 없으면 null */
    public List<Map<String, Object>> sellingShort(long adminUserId, LocalDate from, LocalDate to, List<Long> warehouseIds, int limit) {
        return authz.permissions(adminUserId).contains("SYS_STAT_PRODUCT:READ") ? mapper.findSellingShort(from, to, warehouseIds, limit) : null;
    }

    public List<Map<String, Object>> openRefunds() { return mapper.countOpenRefunds(LocalDate.now(clock)); }

    public List<Map<String, Object>> inquiryStatuses() { return mapper.countInquiries(LocalDateTime.now(clock)); }

    /** 도구가 "오늘"을 이 서비스와 같은 시계로 */
    public LocalDate today() { return LocalDate.now(clock); }

    /** 날짜별 주문 처리 건수, 오늘까지 days일 (오래된 날짜부터, 건이 없는 날도 0으로) */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> orderFlow(int days) {
        if (days < 1 || days > FLOW_MAX_DAYS) throw new BusinessException(ErrorCode.INVALID_REQUEST, "일수는 1~" + FLOW_MAX_DAYS + "입니다.");
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        LocalDate today = now.toLocalDate(), from = today.minusDays(days - 1L);
        Map<String, Map<String, Object>> byDate = new LinkedHashMap<>();
        for (LocalDate d = from; !d.isAfter(today); d = d.plusDays(1)) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("flowDt", d.toString());
            for (String k : List.of("paidOrderCnt", "shippedCnt", "deliveredItemCnt", "confirmedItemCnt")) r.put(k, 0L);
            byDate.put(d.toString(), r);
        }
        for (Map<String, Object> row : mapper.orderFlow(from.atStartOfDay(), now)) {
            Map<String, Object> r = byDate.get(String.valueOf(row.get("flowDt")));
            if (r == null) continue;
            for (String k : List.of("paidOrderCnt", "shippedCnt", "deliveredItemCnt", "confirmedItemCnt"))
                r.put(k, row.get(k) == null ? 0L : ((Number) row.get(k)).longValue());
        }
        return List.copyOf(byDate.values());
    }

    public record FailedSends(int days, long totalCnt, List<Map<String, Object>> items) {}

    /** 최근 7일 마지막 시도가 실패한 알림  */
    @Transactional(readOnly = true)
    public FailedSends failedSends() {
        LocalDateTime from = LocalDate.now(clock).minusDays(FAILED_DAYS - 1L).atStartOfDay();
        return new FailedSends(FAILED_DAYS, mapper.countFailedSends(from), mapper.recentFailedSends(from, FAILED_LIMIT));
    }
}
