package com.shop.admin;

import com.shop.admin.dashboard.*;
import com.shop.admin.home.*;
import com.shop.admin.query.*;
import com.shop.admin.service.*;
import com.shop.claim.service.ReturnListService;
import com.shop.inventory.service.StockExceptionService;
import com.shop.order.service.SupplyDeadlineService;
import com.shop.product.service.*;
import com.shop.stat.service.StatService;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** 완료 실적의 끝은 통계와 같은 [시작, 조회 시각). 미래 예정 조회와 구별한다. DB 없이 실행. */
class DashboardAsOfTest {
    static final LocalDateTime NOW = LocalDateTime.of(2026,12,27,9,43,0);
    static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    static Clock clock(LocalDateTime now) { return Clock.fixed(now.atZone(ZONE).toInstant(), ZONE); }
    final AdminDashboardMapper mapper = mock(AdminDashboardMapper.class);
    final AdminAuthorization auth = mock(AdminAuthorization.class);
    final StatService stats = mock(StatService.class);
    AdminDashboardService service(Clock clock) {
        when(auth.permissions(7)).thenReturn(List.of("ORD_ORDER:READ", "PAY_PAYMENT:READ", "DLV_SHIPMENT:READ",
            "PRD_STYLE:READ", "PRD_PRICE_CHANGE:READ", "INV_STOCK:READ", "MBR_MEMBER:READ", "SYS_NOTIFICATION:READ",
            "SYS_NOTIFICATION_SEND:READ", "SYS_NOTIFICATION_TEMPLATE:READ", "SYS_STAT_SALES:READ",
            "SYS_STAT_PRODUCT:READ", "SYS_STAT_MEMBER:READ"));
        when(auth.warehouseScopes(7)).thenReturn(List.of(-1L));
        return new AdminDashboardService(mapper, auth, mock(AdminQueryService.class, RETURNS_DEEP_STUBS),
            mock(SupplyDeadlineService.class, RETURNS_DEEP_STUBS), mock(StyleAdminService.class, RETURNS_DEEP_STUBS),
            mock(PriceChangeService.class, RETURNS_DEEP_STUBS), stats, mock(StockExceptionService.class),
            mock(AdminStockMoveQueryService.class, RETURNS_DEEP_STUBS), null, null, null, null,
            mock(ReturnListService.class, RETURNS_DEEP_STUBS), clock);
    }
    @Test void futurePaymentCannotAppearInTodayOrMonthSales() {
        // 조회 전에 결제 1건 100원, 뒤에 결제 1건 718000원. mapper의 [from,to) 경계를 흉내 낸다.
        when(mapper.orderSales(any(), any())).thenAnswer(call -> {
            LocalDateTime end=call.getArgument(1);
            long count=NOW.minusNanos(1000).isBefore(end)?1L:0L;
            long future=NOW.plusHours(1).isBefore(end)?1L:0L;
            long boundary=NOW.isBefore(end)?1L:0L;
            return Map.of("paidCnt",count+future+boundary,"paidAmt",100L*count+718000L*future+200L*boundary);
        });
        var result=service(clock(NOW)).dashboard(7,"orders",null);
        Map<?,?> sales=(Map<?,?>)result.sections().get("sales");
        for(String period:List.of("today","month")) {
            Map<?,?> row=(Map<?,?>)sales.get(period);
            assertThat(row.get("paidCnt")).isEqualTo(1L); assertThat(row.get("paidAmt")).isEqualTo(100L);
        }
        verify(mapper).orderSales(NOW.toLocalDate().atStartOfDay(),NOW);
        verify(mapper).orderSales(NOW.toLocalDate().withDayOfMonth(1).atStartOfDay(),NOW);
    }
    @Test void onlyFuture718000PaymentLeavesTodayEmpty() {
        when(mapper.orderSales(any(),any())).thenAnswer(call -> {
            LocalDateTime end=call.getArgument(1);
            boolean paid=NOW.plusHours(1).isBefore(end);
            return Map.of("paidCnt",paid?1L:0L,"paidAmt",paid?718000L:0L);
        });
        Map<?,?> sales=(Map<?,?>)service(clock(NOW)).dashboard(7,"orders",null).sections().get("sales");
        for(String period:List.of("today","month")) {
            Map<?,?> row=(Map<?,?>)sales.get(period);
            assertThat(row.get("paidCnt")).isEqualTo(0L);assertThat(row.get("paidAmt")).isEqualTo(0L);
        }
    }
     
    @Test void future36000RefundExplains946000Versus910000WithoutChangingRefundAmounts() {
        record Refund(LocalDateTime completedAt, long amount) {}
        // 910000원은 저장된 통계의 정상 기준 합계에 맞춘 합성 두 행이다.
        // 36000원/14:05는 full_review.sql의 REFUND_REQUEST_ID 9180000005와 같다.
        var refunds = List.of(new Refund(NOW.minusHours(1), 900_000L),
                new Refund(NOW.minusMinutes(1), 10_000L),
                new Refund(NOW.toLocalDate().atTime(14, 5), 36_000L));
        java.util.function.BiFunction<LocalDateTime, LocalDateTime, Map<String, Object>> sum = (from, to) -> {
            var included = refunds.stream().filter(r -> !r.completedAt().isBefore(from) && r.completedAt().isBefore(to)).toList();
            return Map.of("refundAmt", included.stream().mapToLong(Refund::amount).sum(),
                    "refundRequestCompletedCnt", (long) included.size());
        };
        when(mapper.orderSales(any(), any())).thenAnswer(call -> sum.apply(call.getArgument(0), call.getArgument(1)));
        when(mapper.orderTrend(any(), any())).thenAnswer(call -> {
            var row = new HashMap<>(sum.apply(call.getArgument(0), call.getArgument(1)));
            row.put("dt", NOW.toLocalDate());
            return List.of(row);
        });
        var morning = service(clock(NOW)).dashboard(7, "orders", null).sections();
        Map<?, ?> sales = (Map<?, ?>) morning.get("sales");
        for (String period : List.of("today", "month")) {
            Map<?, ?> row = (Map<?, ?>) sales.get(period);
            assertThat(row.get("refundAmt")).isEqualTo(910_000L);
            assertThat(row.get("refundRequestCompletedCnt")).isEqualTo(2L);
        }
        Map<?, ?> todayTrend = ((List<?>) morning.get("trend")).stream().map(row -> (Map<?, ?>) row)
                .filter(row -> NOW.toLocalDate().toString().equals(row.get("dt"))).findFirst().orElseThrow();
        assertThat(todayTrend.get("refundAmt")).isEqualTo(910_000L);
        verify(mapper).orderSales(NOW.toLocalDate().atStartOfDay(), NOW);
        verify(mapper).orderTrend(NOW.toLocalDate().minusDays(13).atStartOfDay(), NOW);
        // 시계만 진행해 재조회한다. 금액·완료 상태를 제품에 맞춰 바꾸지 않는다.
        var later = service(clock(NOW.toLocalDate().atTime(14, 6))).dashboard(7, "orders", null).sections();
        Map<?, ?> after = (Map<?, ?>) ((Map<?, ?>) later.get("sales")).get("today");
        assertThat(after.get("refundAmt")).isEqualTo(946_000L);
        assertThat(after.get("refundRequestCompletedCnt")).isEqualTo(3L);
    }

     
    @Test void refundQueriesExcludeCompletionExactlyAtTheCutoff() throws Exception {
        var config = new Configuration();
        String resource = "mapper/admin/AdminDashboardMapper.xml";
        try (var in = getClass().getClassLoader().getResourceAsStream(resource)) {
            new XMLMapperBuilder(in, config, resource, config.getSqlFragments()).parse();
        }
        for (String name : List.of("orderSales", "orderTrend")) {
            var bound = config.getMappedStatement(AdminDashboardMapper.class.getName() + "." + name)
                    .getBoundSql(Map.of("from", NOW.toLocalDate().atStartOfDay(), "to", NOW));
            String sql = bound.getSql().replaceAll("\\s+", " ");
            assertThat(sql).as(name).contains("r.COMPLETED_AT >= ?", "r.COMPLETED_AT < ?")
                    .doesNotContain("r.COMPLETED_AT <= ?");
            assertThat(bound.getParameterMappings()).anyMatch(p -> p.getProperty().equals("to"));
        }
    }
    @Test void scheduledPriceStillLooksSevenDaysAhead() {
        service(clock(NOW)).dashboard(7,"products",null);
        verify(mapper).scheduledPrices(7,NOW,NOW.plusDays(7));
    }
    @Test void completedActivityAcrossDashboardsSharesResponseCutoff() {
        var service=service(clock(NOW));
        for(String name:List.of("orders","members","notifications","stats","analytics","inventory"))
            assertThat(service.dashboard(7,name,null).baseAt()).isEqualTo(NOW);
        Map<String,Integer> ends=Map.ofEntries(
            Map.entry("orderSales",1),Map.entry("orderDone",1),Map.entry("histToday",1),Map.entry("orderTrend",1),
            Map.entry("memberCounts",1),Map.entry("sendByChannel",1),Map.entry("consents",1),Map.entry("sendTrend",1),
            Map.entry("templateTypes",2),Map.entry("paidHourly",1),Map.entry("todayItemCounts",1),
            Map.entry("paidByMethod",1),Map.entry("todayTopSkus",1),Map.entry("sourceBuyers",1),
            Map.entry("funnel",1),Map.entry("payMinutes",1),Map.entry("buyers",2),Map.entry("logisticsTrend",1));
        for(var end:ends.entrySet()) {
            var calls=mockingDetails(mapper).getInvocations().stream()
                .filter(i->i.getMethod().getName().equals(end.getKey())).toList();
            assertThat(calls).as(end.getKey()).isNotEmpty();
            for(var call:calls) assertThat(call.getArgument(end.getValue(),LocalDateTime.class))
                .as(end.getKey()).isEqualTo(NOW);
        }
    }
    @Test void homeFlowEndsAtNowIncludingMidnightAndYearBoundary() {
        for(LocalDateTime now:List.of(NOW,LocalDateTime.of(2027,1,1,0,0),NOW.withNano(123456000))) {
            var home=mock(AdminHomeMapper.class);
            var service=new AdminHomeService(home,null,null,null,null,null,null,null,null,null,clock(now));
            assertThat(service.orderFlow(30)).hasSize(30);
            verify(home).orderFlow(now.toLocalDate().minusDays(29).atStartOfDay(),now);
        }
    }
    @Test void fractionalQueryTimeIsNotRoundedDownToASecond() {
        var now=NOW.withNano(123456000);
        var service=service(clock(now));
        assertThat(service.dashboard(7,"orders",null).baseAt()).isEqualTo(now);
        verify(mapper).orderSales(now.toLocalDate().atStartOfDay(),now);
    }
    @Test void paymentCohortsAlsoBoundCompletionTimeAndSqlIsHalfOpen() throws Exception {
        var c=new Configuration();String resource="mapper/admin/AdminDashboardMapper.xml";
        try(var in=getClass().getClassLoader().getResourceAsStream(resource)) {
            new XMLMapperBuilder(in,c,resource,c.getSqlFragments()).parse();
        }
        var args=Map.of("from",NOW.toLocalDate().atStartOfDay(),"to",NOW);
        for(String name:List.of("funnel","payMinutes","orderSales","paidHourly","paidByMethod","todayTopSkus")) {
            var sql=c.getMappedStatement(AdminDashboardMapper.class.getName()+"."+name)
                .getBoundSql(new HashMap<>(args)).getSql().replaceAll("\\s+"," ");
            String timestamp=name.equals("paidByMethod") ? "p.APPROVED_AT" : "o.PAYMENT_COMPLETED_AT";
            assertThat(sql).as(name).contains(timestamp+" < ?")
                .doesNotContain(timestamp+" <= ?");
        }
    }
}
