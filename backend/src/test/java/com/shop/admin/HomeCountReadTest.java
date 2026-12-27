package com.shop.admin;

import com.shop.admin.query.*;
import com.shop.admin.query.AdminQueryService.*;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;

class HomeCountReadTest {
    @Test void countPathsKeepTheFiltersAndDoNotLoadListRows() {
        var mapper=mock(AdminQueryMapper.class);
        var service=new AdminQueryService(mapper,new AdminQueryProperties(92,366,366,92,366,50,500),null,null,Clock.fixed(Instant.parse("2026-12-27T03:00:00Z"),ZoneOffset.UTC),null,null,null,null,null,null,null,null);
        when(mapper.countOrders(any())).thenReturn(1900000L);
        assertThat(service.countOrders(new OrderSearch(null,null,"PAYMENT_PENDING",null,null,null,null))).isEqualTo(1900000L);
        verify(mapper,never()).findOrders(any(),anyInt(),anyInt());
        var f=org.mockito.ArgumentCaptor.forClass(AdminQueryMapper.Filter.class);
        verify(mapper).countOrders(f.capture());
        assertThat(f.getValue().status).isEqualTo("PAYMENT_PENDING");
        assertThat(f.getValue().from).isEqualTo(LocalDateTime.of(2026,9,27,0,0));
        assertThat(f.getValue().to).isEqualTo(LocalDateTime.of(2026,12,28,0,0));
    }
}
