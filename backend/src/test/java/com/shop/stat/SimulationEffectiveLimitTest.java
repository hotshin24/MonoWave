package com.shop.stat;

import com.shop.admin.service.AdminAuthorization;
import com.shop.product.service.DiscountLimitService;
import com.shop.stat.mapper.SimulationMapper;
import com.shop.stat.service.SalesSimulation.Assumption;
import com.shop.stat.service.SimulationService;
import com.shop.stat.service.StatService;
import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class SimulationEffectiveLimitTest {
    @Test
    void displayedLimitAndWarningsFollowTheServersEffectiveLimit() {
        var mapper = mock(SimulationMapper.class);
        var auth = mock(AdminAuthorization.class);
        var limits = mock(DiscountLimitService.class);
        var stats = mock(StatService.class);
        var from = LocalDate.of(2026, 11, 8);
        var to = LocalDate.of(2026, 12, 5);
        Map<String, Object> row = new HashMap<>();
        row.putAll(Map.of("STYLE_ID", 1L, "BRAND_ID", 1L, "DISCOUNT_LIMIT_RT", 70, "LIST_PRICE_AMT", 100_000L, "SALE_PRICE_AMT", 100_000L, "SKU_ID", 1L, "STYLE_COLOR_ID", 1L, "ORDER_QTY", 1L, "ORDER_AMT", 100_000L));
        for (String key : List.of("STYLE_STATUS_CD", "COLOR_STATUS_CD", "SKU_STATUS_CD")) row.put(key, "ON_SALE");
        when(mapper.skus("TEST", from, to)).thenReturn(List.of(row));
        when(auth.permissions(1L)).thenReturn(List.of("PRD_STYLE:READ"));
        when(auth.hasBrand(1L, 1L)).thenReturn(true);
        when(limits.state(1L)).thenReturn(state(70), state(40));
        var service = new SimulationService(stats, mapper, auth, limits, new StatProperties(366, 366, 92, 500), Clock.fixed(Instant.parse("2026-12-12T00:00:00Z"), ZoneId.of("Asia/Seoul")));
        var asks = List.of(new Assumption(50, 0));
        var before = service.product(1L, "TEST", from, to, asks, null);
        var after = service.product(1L, "TEST", from, to, asks, null);
        assertThat(before.actual().discountLimitRt()).isEqualTo(70);
        assertThat(before.scenarios().getFirst().prices()).allMatch(p -> Boolean.FALSE.equals(p.overLimit()));
        assertThat(after.actual().discountLimitRt()).isEqualTo(40);
        assertThat(after.scenarios().getFirst().prices()).allMatch(p -> Boolean.TRUE.equals(p.overLimit()));
        when(auth.permissions(1L)).thenReturn(List.of());
        assertThat(service.product(1L, "TEST", from, to, asks, null).actual().discountLimitRt()).isNull();
        verify(limits, times(2)).state(1L);
    }

    private DiscountLimitService.State state(int effective) {
        return new DiscountLimitService.State(1L, "TEST", 70, LocalDateTime.of(2026, 12, 10, 0, 0), effective == 40, effective, 40, 30, List.of());
    }
}
