package com.shop.admin;

import com.shop.admin.dashboard.*;
import com.shop.admin.query.*;
import com.shop.admin.service.AdminAuthorization;
import com.shop.inventory.mapper.StockMoveAdminMapper;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DashboardReadReuseServiceTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-27T03:00:00Z"), ZoneId.of("Asia/Seoul"));
    @Test void notificationResponseKeepsTodayTrendTypesAndEmptyChannels() {
        var mapper=mock(AdminDashboardMapper.class); var auth=mock(AdminAuthorization.class);
        when(auth.permissions(7)).thenReturn(List.of("SYS_NOTIFICATION:READ"));
        when(mapper.sendSummary(any(),any())).thenReturn(List.of(
            row("2026-12-27","A",2,1,3,1,1), row("2026-12-27","B",4,2,0,0,0),row("2026-12-26","A",5,1,0,0,0)));
        when(mapper.templateVersions(any())).thenReturn(List.of(Map.of("typeCd","A","channelCd","SMS","currentVersionNo",2L,"inReviewCnt",1L),
                Map.of("typeCd","C","channelCd","EMAIL","inReviewCnt",1L)));
        var service=new AdminDashboardService(mapper,auth,null,null,null,null,null,null,null,null,null,null,null,null,CLOCK);
        var sections=service.dashboard(7,"notifications",null).sections();
        Map<?,?> today=(Map<?,?>)sections.get("today"), channels=(Map<?,?>)today.get("channels");
        assertThat(channels.get("SMS")).isEqualTo(Map.of("sent",6L,"failed",3L,"waiting",3L));
        assertThat(channels.get("EMAIL")).isEqualTo(Map.of("sent",0L,"failed",0L,"waiting",0L));
        assertThat(today.get("fallback")).isEqualTo(1L); assertThat(today.get("suppressed")).isEqualTo(1L);
        List<?> types=(List<?>)sections.get("types");
        assertThat(((Map<?,?>)types.get(0)).get("todaySentCnt")).isEqualTo(2L);
        assertThat(((Map<?,?>)types.get(1)).get("todaySentCnt")).isEqualTo(0L);
        List<?> trend=(List<?>)sections.get("trend");
        assertThat(((Map<?,?>)trend.getLast()).get("SMS")).isEqualTo(6L);
        assertThat(((Map<?,?>)trend.getLast()).get("failed")).isEqualTo(3L);
        verify(mapper).sendSummary(LocalDateTime.of(2026,12,14,0,0), LocalDateTime.of(2026,12,27,12,0));
        verify(mapper).templateVersions(LocalDateTime.of(2026,12,27,12,0));
        verify(mapper,never()).sendByChannel(any(),any()); verify(mapper,never()).sendTrend(any(),any());
        verify(mapper,never()).templateTypes(any(),any(),any());
    }
    private static Map<String,Object> row(String date,String type,long sent,long failed,long waiting,long fallback,long suppressed) {
        return Map.of("dt",date,"typeCd",type,"channelCd","SMS","sentCnt",sent,"failedCnt",failed,"waitingCnt",waiting,"fallbackCnt",fallback,"suppressedCnt",suppressed);
    }
    @Test void shipmentCardsUseSameCountsWithoutReadingRecipients() {
        var mapper=mock(AdminDashboardMapper.class); var auth=mock(AdminAuthorization.class);
        var queries=mock(AdminQueryService.class);
        when(auth.permissions(7)).thenReturn(List.of("DLV_SHIPMENT:READ"));
        when(auth.warehouseScopes(7)).thenReturn(List.of(3L));
        when(queries.countShipments(any(),eq(List.of(3L)))).thenReturn(42L);
        when(queries.shipmentStallCounts(List.of(3L))).thenReturn(new AdminQueryService.StallCounts(0,0,24,24,0,
                new AdminQueryService.ShipCutoff(LocalTime.of(14,0),true,false),24,0));
        var service=new AdminDashboardService(mapper,auth,queries,null,null,null,null,null,null,null,null,null,null,null,CLOCK);
        var sections=service.dashboard(7,"inventory",7).sections();
        Map<?,?> todo=(Map<?,?>)sections.get("todo");
        assertThat(todo.get("SHIPMENT_READY")).isEqualTo(42L);
        assertThat(todo.get("OVERDUE")).isEqualTo(42L);
        verify(queries,never()).shipments(any(),any(),any());
        verify(queries,times(4)).countShipments(any(),eq(List.of(3L)));
    }
    @Test void transferCountKeepsListFilterAndSkipsFirstRow() {
        var mapper=mock(StockMoveAdminMapper.class);
        when(mapper.countTransfers(any())).thenReturn(42L);
        var service=new AdminStockMoveQueryService(mapper,CLOCK);
        for (List<Long> scope : List.of(List.of(-1L),List.of(3L),List.<Long>of())) {
            var search=new AdminStockMoveQueryService.TransferSearch("PLANNED",null,null,null,null,null,null,false,false);
            assertThat(service.countTransfers(search,scope)).isEqualTo(service.transfers(search,1,1,scope).totalCnt());
        }
        clearInvocations(mapper);
        service.countTransfers(new AdminStockMoveQueryService.TransferSearch(null,null,null,null,null,null,null,true,false),List.of(3L));
        verify(mapper,never()).findTransfers(any(),anyInt(),anyInt());
        verify(mapper,times(1)).countTransfers(argThat(f -> f.overdue && f.scopeIds.equals(List.of(3L))));
    }
}
