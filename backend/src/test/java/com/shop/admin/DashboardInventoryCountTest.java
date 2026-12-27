package com.shop.admin;

import com.shop.admin.dashboard.AdminDashboardMapper;
import com.shop.admin.dashboard.AdminDashboardService;
import com.shop.admin.query.AdminStockMoveQueryService;
import com.shop.admin.service.AdminAuthorization;
import com.shop.inventory.service.StockExceptionService;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import java.time.Clock;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** 건수 카드가 500행 목록 상한에 잘리거나 예외 상세·원장을 읽지 않도록 한다. DB 없이 실행. */
class DashboardInventoryCountTest {
    @Test void cardCountsBeyondListLimitWithoutLoadingDetails() {
        for (List<Long> scope : List.of(List.of(-1L), List.of(3L), List.<Long>of())) {
            var mapper = mock(AdminDashboardMapper.class, call ->
                call.getMethod().getName().equals("countCheckingExceptions") ? 1001L : RETURNS_DEFAULTS.answer(call));
            var authz = mock(AdminAuthorization.class);
            when(authz.permissions(7)).thenReturn(List.of("INV_STOCK:READ"));
            when(authz.warehouseScopes(7)).thenReturn(scope);
            var exceptions = mock(StockExceptionService.class);
            var moves = mock(AdminStockMoveQueryService.class, RETURNS_DEEP_STUBS);
            var service = new AdminDashboardService(mapper, authz, null, null, null, null, null,
                exceptions, moves, null, null, null, null, null, Clock.systemUTC());
            Map<?, ?> todo = (Map<?, ?>) service.dashboard(7, "inventory", 7).sections().get("todo");
            assertThat(todo.get("EXCEPTION_CHECKING")).isEqualTo(scope.isEmpty() ? 0L : 1001L);
            verify(exceptions, never()).list(any(), any(), any(), any(), any());
            var counts = mockingDetails(mapper).getInvocations().stream()
                .filter(i -> i.getMethod().getName().equals("countCheckingExceptions")).toList();
            assertThat(counts).hasSize(scope.isEmpty() ? 0 : 1);
            if (!scope.isEmpty()) assertThat(counts.getFirst().getArgument(0, List.class))
                .isEqualTo(scope.contains(-1L) ? null : scope);
        }
    }
    @Test void sqlCountsOnlyCheckingAndPreservesInboundWarehouseFallback() throws Exception {
        var c = new Configuration();
        String resource = "mapper/admin/AdminDashboardMapper.xml";
        try (var in = getClass().getClassLoader().getResourceAsStream(resource)) {
            new XMLMapperBuilder(in, c, resource, c.getSqlFragments()).parse();
        }
        var statement = c.getMappedStatement(AdminDashboardMapper.class.getName()+".countCheckingExceptions");
        for (List<Long> scope : Arrays.<List<Long>>asList(null, List.of(3L, 8L), List.of())) {
            var params = new HashMap<String,Object>(); params.put("warehouseIds", scope);
            String sql = statement.getBoundSql(params).getSql().replaceAll("\\s+", " ");
            assertThat(sql).contains("COUNT(*)", "STOCK_EXCEPTION_STATUS_CD = 'CHECKING'")
                .doesNotContain("LIMIT", "ORDER BY", "INV_STOCK_LEDGER", "INV_RECONCILIATION_RUN");
            if (scope == null) assertThat(sql).doesNotContain("JOIN");
            else if (scope.isEmpty()) assertThat(sql).contains("1 = 0");
            else assertThat(sql).contains("COALESCE(s.WAREHOUSE_ID, ps.WAREHOUSE_ID) IN", "? , ?",
                "p.INBOUND_PLAN_ID = e.INBOUND_PLAN_ID", "ps.STOCK_ID = p.STOCK_ID");
        }
    }
}
