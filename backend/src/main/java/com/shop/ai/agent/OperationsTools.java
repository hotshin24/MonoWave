package com.shop.ai.agent;

import com.shop.admin.home.AdminHomeService;
import com.shop.admin.query.AdminPaymentQueryService;
import com.shop.admin.query.AdminQueryService;
import com.shop.admin.query.AdminStockQueryService;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Param;
import com.shop.ai.tool.AiTool.Rows;
import com.shop.ai.tool.AiTool.Scope;
import com.shop.common.code.CodeCache;
import com.shop.order.service.SupplyDeadlineService;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static com.shop.ai.tool.AiTool.row;

/** 관리자 운영 도우미(#4)의 도구 (구현 명세 3-1). 개인정보 열람 사유가 필요 없는 조회만 있다. 매출은 매출 분석(#10)의 도구를 함께 쓴다 */
public class OperationsTools {

    static final int MAX_ROWS = 20;
    /** 예외 처리함이 종류마다 읽는 최대 건수 */
    private static final int READ_LIMIT = AdminPaymentQueryService.EXCEPTION_LIMIT;

    private final AdminHomeService home;
    private final SupplyDeadlineService supply;
    private final AdminQueryService queries;
    private final AdminPaymentQueryService payments;
    private final AdminStockQueryService stocks;
    private final CodeCache codes;
     
    private final com.shop.ai.tool.PrivateMembers hidden;

    /** 오늘 할 일 칸의 이름. 관리자 홈(frontend/admin/src/lib/home.ts)과 같은 칸이다. 환불은 기한이 지난 것까지 세므로 이름에 적는다 */
    static final Map<String, String> TODO = Map.ofEntries(Map.entry("PAYMENT_PENDING", "결제 대기"), Map.entry("SUPPLY_OVERDUE", "공급 기한 지남"), Map.entry("ORDER_SHIPPED", "배송 중"),
            Map.entry("RETURN_WAITING", "반품 도착 대기"), Map.entry("TRANSFER_SHORTAGE", "부족 도착 확정"), Map.entry("SHIPMENT_READY", "출고 대기"), Map.entry("SHIPMENT_WAITING_STOCK", "재고 입고 대기"),
            Map.entry("SHIPMENT_WAREHOUSE_WORKING", "창고 작업 중"), Map.entry("SHIPMENT_HOLD", "출고 보류"), Map.entry("REFUND_DUE", "환불 기한이 오늘이거나 지남"),
            Map.entry("PAYMENT_EXCEPTION", "결제 예외 미처리"), Map.entry("STOCK_EXCEPTION", "재고 예외 확인 중"), Map.entry("STYLE_INSPECTION", "상품 심사 대기"),
            Map.entry("STYLE_REVISION", "수정 심사 대기"), Map.entry("PRICE_APPROVAL", "가격 결재 대기"));
    public static final Set<String> TODO_CODES = TODO.keySet();

    /** 급한 순서와 까닭. 급한 정도는 회사의 규칙이라 모델이 정하지 않는다. 여기에 없는 새 칸은 맨 뒤다 */
    private record Urgency(String label, List<String> codes) {}
    private static final List<Urgency> URGENCY = List.of(new Urgency("법정 기한이 지남", List.of("SUPPLY_OVERDUE")), new Urgency("기한이 오늘이거나 이미 지남", List.of("REFUND_DUE")), new Urgency("돈이 묶여 있음", List.of("PAYMENT_EXCEPTION")),
            new Urgency("출고가 막혀 있음", List.of("SHIPMENT_HOLD", "SHIPMENT_WAITING_STOCK", "STOCK_EXCEPTION")), new Urgency("심사나 결재를 기다림", List.of("PRICE_APPROVAL", "STYLE_INSPECTION", "STYLE_REVISION")),
            new Urgency("진행 중", List.of("SHIPMENT_READY", "SHIPMENT_WAREHOUSE_WORKING", "RETURN_WAITING", "PAYMENT_PENDING", "ORDER_SHIPPED")));

    /** 도구의 시간 제한(5초)의 반. 남은 반은 마지막으로 시작한 칸이 쓴다: 조회가 둘인 칸(결제 예외)도 1초씩이면 4.5초 안이다 */
    static final java.time.Duration TODO_BUDGET = java.time.Duration.ofMillis(2500), TODO_EACH = java.time.Duration.ofSeconds(1);

    /** 0건은 뒤로 보내고 순번을 비운다 */
    static List<Map<String, Object>> urgent(Map<String, Long> counts) {
        List<String> order = new ArrayList<>(URGENCY.stream().flatMap(u -> u.codes().stream()).toList());
        counts.keySet().stream().filter(k -> !order.contains(k)).forEach(order::add);
        List<String> shown = order.stream().filter(counts::containsKey).sorted(java.util.Comparator.comparing(k -> counts.get(k) == 0)).toList();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (String k : shown) rows.add(row("order", counts.get(k) == 0 ? null : rows.size() + 1, "code", TODO.getOrDefault(k, k), "count", counts.get(k),
                "urgency", URGENCY.stream().filter(u -> u.codes().contains(k)).map(Urgency::label).findFirst().orElse(null)));
        return rows;
    }

    private static final Map<String, String> TIMING = Map.of("OVERDUE", "기한 지남", "DUE_TODAY", "오늘까지", "UPCOMING", "다음 영업일까지");

    public OperationsTools(AdminHomeService home, SupplyDeadlineService supply, AdminQueryService queries, AdminPaymentQueryService payments, AdminStockQueryService stocks, CodeCache codes) {
        this(home, supply, queries, payments, stocks, codes, com.shop.ai.tool.PrivateMembers.none());
    }

    public OperationsTools(AdminHomeService home, SupplyDeadlineService supply, AdminQueryService queries, AdminPaymentQueryService payments, AdminStockQueryService stocks, CodeCache codes, com.shop.ai.tool.PrivateMembers hidden) {
        this.hidden = hidden;
        this.home = home;
        this.supply = supply;
        this.queries = queries;
        this.payments = payments;
        this.stocks = stocks;
        this.codes = codes;
    }

    static Param limit() { return Param.number("limit", "줄 수", false, 1, MAX_ROWS); }

    public List<AiTool> all() {
        return List.of(todo(), supplyDeadlines(), stalls(), holds(), paymentExceptions(), stockSearch(),
                orderStatus(), openShipments(), warehouseStock(), sellingShort(), openRefunds(), inquiryStatus());
    }

    private AiTool todo() {
        // 칸마다의 권한과 담당 범위는 서비스가 관리자 ID로 직접 본다
        return new AiTool("today_todo", "오늘 할 일의 칸별 건수. 급한 순서(order)와 까닭(urgency)은 서버가 정했다. 권한이 있는 칸만 나온다", List.of(), null, Scope.NONE, true, Set.of("order", "code", "count", "urgency", "unread"), 50, c -> {
            AdminHomeService.TodoPart t = home.todoWithin(((AiSubject.Admin) c.subject()).adminUserId(), URGENCY.stream().flatMap(u -> u.codes().stream()).toList(), TODO_BUDGET, TODO_EACH);
            List<Map<String, Object>> rows = urgent(t.counts());
            if (t.unread().isEmpty()) return Rows.of(rows);
            if (rows.isEmpty()) throw new IllegalStateException("할 일을 하나도 읽지 못함");
            return new Rows(rows, rows.size(), row("unread", t.unread().stream().map(k -> TODO.getOrDefault(k, k)).collect(Collectors.joining(", "))),
                    row("note", "unread의 칸은 시간이 모자라 읽지 못했다. 0건이라는 뜻이 아니다. 급한 칸부터 읽었다. 읽지 못한 칸의 이름을 답에 적는다."));
        }).withOwnMenus(Set.of("ORD_ORDER", "DLV_SHIPMENT", "PAY_PAYMENT", "INV_STOCK", "PRD_STYLE", "PRD_PRICE_CHANGE"));   // AdminHomeService.todo가 보는 메뉴
    }

    private AiTool supplyDeadlines() {
        return new AiTool("supply_deadlines", "공급 기한이 지났거나 다가온 주문 상품을 기한이 이른 순으로. timing은 기한 상태, overdueDays는 기한에서 오늘까지 지난 날수(지나지 않았으면 비어 있음), reason은 출고가 막힌 까닭",
                List.of(Param.code("reason", "막힌 까닭: " + SupplyDeadlineService.REASONS.entrySet().stream().map(e -> e.getKey() + " " + e.getValue()).collect(Collectors.joining(", ")), false, SupplyDeadlineService.REASONS.keySet()), limit()),
                "ORD_ORDER", Scope.NONE, true, Set.of("orderNo", "styleNm", "colorNm", "sizeNm", "dueDt", "timing", "overdueDays", "remainingQty", "reason", "overdueCnt", "dueTodayCnt"), MAX_ROWS, c -> {
            SupplyDeadlineService.Screened got = supply.listExcept(c.code("reason"), 1, c.number("limit", MAX_ROWS), hidden::has);
            SupplyDeadlineService.Result r = got.result();
            return new Rows(r.items().stream().map(i -> row("orderNo", i.orderNo(), "styleNm", i.styleNm(), "colorNm", i.colorNm(), "sizeNm", i.sizeNm(),
                    "dueDt", i.supplyActionDueDt(), "timing", TIMING.getOrDefault(i.timing(), i.timing()), "overdueDays", overdue(i.supplyActionDueDt(), r.baseDt()), "remainingQty", i.remainingQty(), "reason", reason(i.blockReasonCd()))).toList(),
                    r.totalCnt(), row("overdueCnt", r.overdueCnt(), "dueTodayCnt", r.dueTodayCnt()),
                    withheld(got.withheldOrderCnt(), "reason", c.code("reason") == null ? "전체" : reason(c.code("reason")), "note", "overdueCnt와 dueTodayCnt는 까닭과 상관없이 전체 건수다. overdueDays는 쉬는 날까지 센 달력 날수다. 영업일 수가 아니다."));
        });
    }

    private AiTool stalls() {
        return new AiTool("shipment_stalls", "출고가 멈춘 건수. stalledCnt가 전체이고 겹친 것은 한 번만 센다. 나머지는 종류별: 취소 확인 지연, 출발 대기 정체, 당일 출고 마감을 넘긴 미지시. 앞의 둘은 같은 출고일 수 있어 더하지 않는다", List.of(),
                "DLV_SHIPMENT", Scope.WAREHOUSE, true, Set.of("stalledCnt", "cancelStalled", "dispatchStalled", "cutoffMissed", "cutoffTime", "cutoffPassed"), 1, c -> {
            AdminQueryService.StallCounts s = queries.shipmentStallCounts(c.warehouses().forService());
            // 작업 지시를 하지 않은 요청에는 출고가 없어 마감을 넘긴 것은 앞의 둘과 겹치지 않는다
            return Rows.of(List.of(row("stalledCnt", queries.stalledShipmentCount(c.warehouses().forService()) + s.cutoffMissedCnt(), "cancelStalled", s.cancelStalledCnt(), "dispatchStalled", s.dispatchStalledCnt(), "cutoffMissed", s.cutoffMissedCnt(),
                    "cutoffTime", s.cutoff().time().toString(), "cutoffPassed", s.cutoff().passed())));
        });
    }

    private AiTool holds() {
        return new AiTool("hold_reasons", "지금 보류 중인 주문을 보류 사유로 묶은 건수", List.of(), "ORD_ORDER", Scope.NONE, true, Set.of("reason", "count", "total"), 10, c -> {
            List<Map<String, Object>> rows = queries.holdReasonCounts().stream().map(m -> row("reason", ToolKit.name(codes, "ORDER_HOLD_REASON", m.get("HOLD_REASON_CD")), "count", m.get("HOLD_CNT"))).toList();
            return new Rows(rows, rows.size(), row("total", rows.stream().mapToLong(m -> ((Number) m.get("count")).longValue()).sum()), row("note", "지금 보류 중인 주문만 셌다." + zeros(rows, "reason", "ORDER_HOLD_REASON", codes.values("ORDER_HOLD_REASON").keySet())));
        });
    }

    private AiTool paymentExceptions() {
        return new AiTool("payment_exceptions", "사람이 확인해야 하는 결제와 환불. summary는 조건에 맞는 전체의 건수와 금액 합계",
                List.of(Param.code("kind", "PAYMENT는 결제, REFUND는 환불. 없으면 둘 다", false, Set.of("PAYMENT", "REFUND")), limit()),
                "PAY_PAYMENT", Scope.NONE, true, Set.of("kind", "paymentNo", "orderNo", "reason", "status", "amount", "raisedAt", "paymentCnt", "refundCnt", "paymentAmt", "refundAmt"), MAX_ROWS, c -> {
            AdminPaymentQueryService.Screened e = payments.openExceptionsExcept(hidden::has);
            boolean pay = !"REFUND".equals(c.code("kind")), refund = !"PAYMENT".equals(c.code("kind"));
            Set<String> out = new java.util.HashSet<>();
            if (pay) out.addAll(e.withheldPaymentOrders());
            if (refund) out.addAll(e.withheldCancelOrders());
            List<Map<String, Object>> rows = new ArrayList<>(), paid = pay ? e.payments() : List.of(), refunds = refund ? e.cancels() : List.of();
            for (Map<String, Object> p : paid)
                rows.add(row("kind", "결제", "paymentNo", p.get("PAYMENT_NO"), "orderNo", p.get("ORDER_NO"), "reason", ToolKit.name(codes, "PAYMENT_MANUAL_CHECK_REASON", p.get("MANUAL_CHECK_REASON_CD")),
                        "status", ToolKit.name(codes, "PAYMENT_STATUS", p.get("PAYMENT_STATUS_CD")), "amount", p.get("REQUEST_AMT"), "raisedAt", ToolKit.at(p.get("UPDATED_AT"))));
            for (Map<String, Object> p : refunds)
                rows.add(row("kind", "환불", "paymentNo", p.get("PAYMENT_NO"), "orderNo", p.get("ORDER_NO"), "reason", ToolKit.name(codes, "REFUND_MANUAL_CHECK_REASON", p.get("REFUND_MANUAL_CHECK_REASON_CD")),
                        "status", ToolKit.name(codes, "PAYMENT_REFUND_PROCESS_STATUS", p.get("PAYMENT_REFUND_PROCESS_STATUS_CD")), "amount", p.get("REFUND_AMT"), "raisedAt", ToolKit.at(p.get("UPDATED_AT"))));
            Map<String, Object> cond = withheld(out.size(), "kind", c.code("kind") == null ? "전체" : "PAYMENT".equals(c.code("kind")) ? "결제" : "환불");
            if (pay && e.paymentsFull() || refund && e.cancelsFull()) cond.put("note", "종류마다 " + READ_LIMIT + "건까지만 읽었다. 더 있을 수 있다.");
            Map<String, Object> sum = new LinkedHashMap<>();
            if (pay) sum.putAll(row("paymentCnt", paid.size(), "paymentAmt", sum(paid, "REQUEST_AMT")));
            if (refund) sum.putAll(row("refundCnt", refunds.size(), "refundAmt", sum(refunds, "REFUND_AMT")));
            return new Rows(rows.subList(0, Math.min(rows.size(), c.number("limit", MAX_ROWS))), rows.size(), sum, cond);
        });
    }

    private AiTool stockSearch() {
        return new AiTool("stock_search", "담당 창고의 재고. 일반 주문 가능 수량이 적은 순. summary는 조건에 맞는 전체의 합계. styleNm에 든 컬러는 대표 컬러다. 그 줄의 실제 컬러는 color이므로, 문장과 표에 상품을 적을 때 color를 함께 적는다.",
                List.of(ToolKit.styleNo(false), Param.code("soldOut", "팔다가 그 창고에서 재고가 떨어진 것만 보려면 Y", false, Set.of("Y")), limit()),
                "INV_STOCK", Scope.WAREHOUSE, true, Set.of("warehouse", "styleNo", "skuNo", "styleNm", "color", "size", "orderableQty", "reservedQty", "allocatedQty"), MAX_ROWS, c -> stock(c, c.number("limit", MAX_ROWS)));
    }

    private Rows stock(AiTool.Call c, int limit) {
            AdminStockQueryService.Page p = stocks.list(new AdminStockQueryService.Search(null, null, null, null, c.code("styleNo"), null, null, null, null, null,
                    "Y".equals(c.code("soldOut")), false, false, false, false, false, false, null), 1, limit, c.warehouses().withAllMark());
            return new Rows(p.items().stream().map(m -> row("warehouse", m.get("WAREHOUSE_NM"), "styleNo", m.get("STYLE_NO"), "skuNo", m.get("SKU_NO"), "styleNm", m.get("STYLE_NM"),
                    "color", m.get("COLOR_DISPLAY_NM"), "size", m.get("SIZE_CD"), "orderableQty", m.get("GENERAL_ORDERABLE_QTY"), "reservedQty", m.get("RESERVED_QTY"),
                    "allocatedQty", m.get("ALLOCATED_QTY"))).toList(), p.totalCnt(),
                    row("orderableQty", p.totals().get("GENERAL_ORDERABLE_QTY"), "reservedQty", p.totals().get("RESERVED_QTY"), "allocatedQty", p.totals().get("ALLOCATED_QTY")),
                    row("styleNo", c.code("styleNo") == null ? "전체" : c.code("styleNo"), "soldOut", "Y".equals(c.code("soldOut")) ? "팔다가 그 창고에서 재고가 떨어진 것만. 한 번도 팔 수 없던 옵션은 세지 않음" : "전체"));
    }

    /** 회의실의 규칙이 상품 하나의 재고를 모두 읽을 때 (HX-17). 모델에는 주지 않는다. 이름과 권한과 담당 창고는 위의 도구와 같고 줄 수의 한도만 다르다 */
    AiTool wholeStock() {
        AiTool t = stockSearch();
        return new AiTool(t.name(), t.description(), List.of(ToolKit.styleNo(true)), t.menu(), t.scope(), t.readOnly(), t.fields(), WHOLE, c -> stock(c, WHOLE));
    }

    private static final int WHOLE = 500;

    // ---- 현황 도구: "지금 몇 건인가"에 답하는 건수와 합계. 합계(summary)는 줄을 더한 값이라 모델이 더하지 않는다

    private AiTool orderStatus() {
        return new AiTool("order_status", "주문을 지금 상태로 나눈 건수. 기간을 주지 않으면 지금까지의 모든 주문, 주면 그 기간에 들어온 주문", List.of(StatTools.period().getFirst(), Param.date("from", "주문일 시작", false), Param.date("to", "주문일 끝", false)),
                "ORD_ORDER", Scope.NONE, true, Set.of("status", "count", "total"), MAX_ROWS, c -> {
            boolean all = c.code("period") == null && c.date("from") == null && c.date("to") == null;
            ToolKit.Period p = all ? null : c.code("period") != null ? StatTools.asked(c, home.today(), 366) : ToolKit.period(c, home.today(), 366);
            List<Map<String, Object>> rows = new java.util.ArrayList<>(home.orderStatuses(all ? null : p.from(), all ? null : p.to()).stream()
                    .map(m -> row("status", ToolKit.name(codes, "ORDER_STATUS", m.get("ORDER_STATUS_CD")), "count", ToolKit.num(m.get("CNT")))).toList());
            // 한 건도 없는 상태를 빼면 "그런 상태가 없다"로 읽는다. 0건도 센 결과라 줄로 준다 (시험대 운영-3)
            missing(rows, "status", "ORDER_STATUS", codes.values("ORDER_STATUS").keySet()).forEach(n -> rows.add(row("status", n, "count", 0L)));
            Map<String, Object> cond = all ? row("period", "전체") : row("from", p.from(), "to", p.to());
            cond.put("note", "상태는 지금 상태다. 들어온 날의 상태가 아니다.");
            return new Rows(rows, rows.size(), row("total", total(rows, "count")), cond);
        });
    }

    private AiTool openShipments() {
        return new AiTool("open_shipments", "아직 끝나지 않은 출고를 상태로 나눈 건수와, 그 가운데 도착 예정일이 지난 건수(lateCnt)", List.of(), "DLV_SHIPMENT", Scope.WAREHOUSE, true, Set.of("status", "count", "lateCnt", "total"), MAX_ROWS, c -> {
            List<Map<String, Object>> rows = home.openShipments(c.warehouses().forService()).stream()
                    .map(m -> row("status", ToolKit.name(codes, "SHIPMENT_STATUS", m.get("SHIPMENT_STATUS_CD")), "count", ToolKit.num(m.get("CNT")), "lateCnt", ToolKit.num(m.get("LATE_CNT")))).toList();
            return new Rows(rows, rows.size(), row("total", total(rows, "count"), "lateCnt", total(rows, "lateCnt")), row("note", "배송 완료, 취소, 분실로 끝난 출고는 세지 않았다. 도착 예정일이 지났다는 것만 알 수 있고 늦은 원인은 이 자료에 없다." + zeros(rows, "status", "SHIPMENT_STATUS", OPEN_SHIPMENT)));
        });
    }

    private AiTool warehouseStock() {
        return new AiTool("warehouse_stock", "창고별 재고 합계: SKU 수, 주문 가능 수량이 0인 SKU 수(soldOutCnt), 정상, 예약, 할당, 일반 주문 가능. 품번을 주면 그 상품만. 어느 창고에 남았는지 볼 때 쓴다", List.of(ToolKit.styleNo(false)),
                "INV_STOCK", Scope.WAREHOUSE, true, Set.of("warehouse", "skuCnt", "soldOutCnt", "normalQty", "reservedQty", "allocatedQty", "orderableQty"), MAX_ROWS, c -> {
            List<Map<String, Object>> rows = home.stockByWarehouse(c.code("styleNo"), c.warehouses().forService()).stream()
                    .map(m -> row("warehouse", m.get("WAREHOUSE_NM"), "skuCnt", ToolKit.num(m.get("SKU_CNT")), "soldOutCnt", ToolKit.num(m.get("SOLD_OUT_CNT")), "normalQty", ToolKit.num(m.get("NORMAL_QTY")),
                            "reservedQty", ToolKit.num(m.get("RESERVED_QTY")), "allocatedQty", ToolKit.num(m.get("ALLOCATED_QTY")), "orderableQty", ToolKit.num(m.get("ORDERABLE_QTY")))).toList();
            Map<String, Object> sum = new LinkedHashMap<>();
            for (String k : List.of("normalQty", "reservedQty", "allocatedQty", "orderableQty")) sum.put(k, total(rows, k));
            return new Rows(rows, rows.size(), sum, row("styleNo", c.code("styleNo") == null ? "전체" : c.code("styleNo"),
                    "note", "SKU 수는 창고마다 센 것이라 더하지 않는다. 한 창고에서 0이어도 다른 창고에 남아 있으면 품절이 아니다."));
        });
    }

    private AiTool sellingShort() {
        return new AiTool("selling_short", "잘 팔리는데 재고가 모자란 상품: 기간에 팔린 수량(soldQty)보다 지금 주문 가능 수량(orderableQty, 볼 수 있는 창고의 합)이 적은 사이즈를 많이 팔린 순으로. styleNm에 든 컬러는 대표 컬러다. 그 줄의 실제 컬러는 color이므로, 문장과 표에 상품을 적을 때 color를 함께 적는다.",
                StatTools.period(limit()), "INV_STOCK", Scope.WAREHOUSE, true,
                Set.of("styleNo", "styleNm", "color", "size", "soldQty", "soldPeriod", "orderableQty"), MAX_ROWS, c -> {
            java.time.LocalDate today = home.today();
            ToolKit.Period p = StatTools.asked(c, today, 92);
            java.time.LocalDate from = p.from(), to = p.to().equals(today) ? today.minusDays(1) : p.to();   // 판매 수량은 하루가 끝난 뒤에 집계한다
            if (from.isAfter(to)) throw new ToolKit.BadArgument("오늘 판매 수량은 아직 집계 전");
            List<Map<String, Object>> found = home.sellingShort(((AiSubject.Admin) c.subject()).adminUserId(), from, to, c.warehouses().forService(), c.number("limit", MAX_ROWS));
            if (found == null) throw new AiTool.NotPermitted();
            return new Rows(found.stream().map(m -> row("styleNo", m.get("STYLE_NO"), "styleNm", m.get("STYLE_NM"), "color", m.get("COLOR_DISPLAY_NM"), "size", m.get("SIZE_CD"),
                    "soldQty", ToolKit.num(m.get("SOLD_QTY")), "soldPeriod", from.equals(to) ? from.toString() : from + " ~ " + to, "orderableQty", ToolKit.num(m.get("ORDERABLE_QTY")))).toList(), found.isEmpty() ? 0 : ToolKit.num(found.getFirst().get("TOTAL_CNT")), Map.of(),
                    row("from", from, "to", to, "note", "soldQty는 from부터 to까지의 판매다. 물은 기간과 다르면 다시 조회하고, 답에 이 기간을 적는다. 판매 수량은 결제된 수량이고 취소와 반품을 빼지 않았다. 앞으로 팔릴 수량이나 입고 예정은 이 자료에 없다."));
        }).withOwnMenus(Set.of("SYS_STAT_PRODUCT"));
    }

    private AiTool openRefunds() {
        return new AiTool("open_refunds", "아직 끝나지 않은 환불 요청을 상태로 나눈 건수, 아직 돌려주지 않은 금액(leftAmt), 환불 기한이 지난 건수(lateCnt), 가장 이른 환불 기한(oldestDueDt)과 그 기한에서 오늘까지 지난 날수(overdueDays, 지나지 않았으면 비어 있음)", List.of(), "PAY_PAYMENT", Scope.NONE, true, Set.of("status", "count", "leftAmt", "lateCnt", "oldestDueDt", "overdueDays", "total"), MAX_ROWS, c -> {
            List<Map<String, Object>> rows = home.openRefunds().stream().map(m -> row("status", ToolKit.name(codes, "REFUND_REQUEST_STATUS", m.get("REFUND_REQUEST_STATUS_CD")), "count", ToolKit.num(m.get("CNT")),
                    "leftAmt", ToolKit.won(m.get("LEFT_AMT")), "lateCnt", ToolKit.num(m.get("LATE_CNT")), "oldestDueDt", day(m.get("OLDEST_DUE_DT")), "overdueDays", overdue(day(m.get("OLDEST_DUE_DT")), home.today()))).toList();
            java.time.LocalDate oldest = rows.stream().map(m -> (java.time.LocalDate) m.get("oldestDueDt")).filter(Objects::nonNull).min(java.util.Comparator.naturalOrder()).orElse(null);
            return new Rows(rows, rows.size(), row("total", total(rows, "count"), "leftAmt", total(rows, "leftAmt"), "lateCnt", total(rows, "lateCnt"), "oldestDueDt", oldest, "overdueDays", overdue(oldest, home.today())),
                    row("note", "overdueDays는 가장 이른 기한 하나의 날수이고 쉬는 날까지 센 달력 날수다. 다른 환불은 이보다 덜 지났을 수 있다." + zeros(rows, "status", "REFUND_REQUEST_STATUS", codes.values("REFUND_REQUEST_STATUS").keySet().stream().filter(x -> !x.equals("COMPLETED")).toList())));
        });
    }

    private AiTool inquiryStatus() {
        return new AiTool("inquiry_status", "고객 문의를 상태로 나눈 건수와 답변 기한이 지난 건수(lateCnt). 문의 내용은 주지 않는다", List.of(), "CLM_INQUIRY", Scope.NONE, true, Set.of("status", "count", "lateCnt", "total"), MAX_ROWS, c -> {
            List<Map<String, Object>> rows = home.inquiryStatuses().stream().map(m -> row("status", ToolKit.name(codes, "INQUIRY_STATUS", m.get("INQUIRY_STATUS_CD")), "count", ToolKit.num(m.get("CNT")), "lateCnt", ToolKit.num(m.get("LATE_CNT")))).toList();
            return new Rows(rows, rows.size(), row("total", total(rows, "count"), "lateCnt", total(rows, "lateCnt")), row("note", "기한이 지난 건수는 아직 답하지 않은 문의만 센다." + zeros(rows, "status", "INQUIRY_STATUS", codes.values("INQUIRY_STATUS").keySet())));
        });
    }

    /** 끝나지 않은 출고의 상태. 조회(countOpenShipments)의 조건과 같다. 끝난 상태를 0건이라고 하지 않으려고 따로 둔다 */
    static final List<String> OPEN_SHIPMENT = List.of("AWAITING_DISPATCH", "SHIPPED", "IN_TRANSIT", "PARTIALLY_DELIVERED", "COURIER_RETURNING");

    /** 세었는데 한 건도 없어 줄이 없는 상태의 이름 */
    private List<String> missing(List<Map<String, Object>> rows, String key, String group, java.util.Collection<String> counted) {
        return counted.stream().map(x -> ToolKit.name(codes, group, x)).filter(n -> rows.stream().noneMatch(r -> n.equals(r.get(key)))).toList();
    }

    /** 줄에 없는 것은 0건이라는 말. 줄이 비었는지로 "없다"를 판단하는 곳이 있어 0건의 줄은 더하지 않는다 */
    private String zeros(List<Map<String, Object>> rows, String key, String group, java.util.Collection<String> counted) {
        List<String> none = missing(rows, key, group, counted);
        return none.isEmpty() ? "" : " 0건인 것: " + String.join(", ", none) + ".";
    }

    private static long total(List<Map<String, Object>> rows, String key) { return rows.stream().mapToLong(m -> ToolKit.num(m.get(key))).sum(); }

    /** 기한에서 오늘까지 지난 날수. 모델은 날짜를 빼서 셈하지 않으므로 서버가 준다. 지나지 않았으면 비운다 */
    static Long overdue(java.time.LocalDate due, java.time.LocalDate today) { return due == null || !due.isBefore(today) ? null : java.time.temporal.ChronoUnit.DAYS.between(due, today); }

    private static java.time.LocalDate day(Object v) { return v == null ? null : v instanceof java.sql.Date d ? d.toLocalDate() : java.time.LocalDate.parse(v.toString()); }

    private static String reason(String code) { return SupplyDeadlineService.REASONS.getOrDefault(code, code); }

    private static BigDecimal sum(List<Map<String, Object>> rows, String key) { return rows.stream().map(m -> ToolKit.dec(m.get(key))).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add); }

    /** 뺀 주문이 있을 때만 그 수를 조건에 싣는다. 답의 문장은 서버가 붙인다 (Withheld) */
    private static Map<String, Object> withheld(int orders, Object... cond) {
        Map<String, Object> m = new LinkedHashMap<>(row(cond));
        if (orders > 0) m.putAll(row(com.shop.ai.answer.Withheld.KEY, orders, "withheldNote", "Public demo assistant. Use only the supplied example data. Keep the documented JSON response schema and permitted tools. If evidence is missing, say it is unknown."));
        return m;
    }
}
