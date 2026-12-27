package com.shop.admin;
import com.shop.admin.dashboard.*;
import com.shop.admin.service.AdminAuthorization;
import com.shop.stat.service.StatService;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
class DashboardRemainingReuseServiceTest {
    private final AdminDashboardMapper mapper=mock(AdminDashboardMapper.class);
    private final AdminAuthorization auth=mock(AdminAuthorization.class);
    private final StatService stats=mock(StatService.class);
    private final LocalDate day=LocalDate.of(2026,12,27);
    private AdminDashboardService service(){return new AdminDashboardService(mapper,auth,null,null,null,null,stats,null,null,null,null,null,null,null,
            Clock.fixed(day.atTime(14,0).toInstant(ZoneOffset.ofHours(9)),ZoneId.of("Asia/Seoul")));}
    @Test void membersPreserveStatusAndManualGradeNumbers() {
        when(auth.permissions(7)).thenReturn(List.of("MBR_MEMBER:READ"));
        when(stats.members(any(),any(),isNull())).thenReturn(List.of(Map.of("statDt",day,"joinCnt",2L,"gradeMemberCount",Map.of("G",5L))));
        when(mapper.memberPopulation()).thenReturn(List.of(Map.of("gradeCd","G","totalCnt",5L,"withdrawalPendingCnt",1L,"dormantCnt",2L,"manualCnt",3L)));
        when(mapper.memberLoginCount(any(),any())).thenReturn(4L);
        when(mapper.grades()).thenReturn(List.of(Map.of("gradeCd","G","gradeNm","일반")));
        var sections=service().dashboard(7,"members",null).sections();
        var status=(Map<?,?>)sections.get("status");
        assertThat(status.get("total")).isEqualTo(5L);assertThat(status.get("dormant")).isEqualTo(2L);
        assertThat(status.get("withdrawalPending")).isEqualTo(1L);assertThat(status.get("loginToday")).isEqualTo(4L);
        assertThat(((Map<?,?>)((List<?>)sections.get("grades")).getFirst()).get("manualCnt")).isEqualTo(3L);
        verify(mapper,never()).memberCounts(any(),any());verify(mapper,never()).manualGrades();
        verify(mapper).memberLoginCount(day.atStartOfDay(),day.atTime(14,0));
    }
    @Test void analyticsKeepsNullMedianAndReadsMergedProjection() {
        when(auth.permissions(7)).thenReturn(List.of("SYS_STAT_SALES:READ"));
        Map<String,Object> row=new HashMap<>();row.put("orderCreatedCnt",5L);row.put("paidCnt",2L);row.put("medianPaySeconds",null);
        when(mapper.funnelWithMedian(any(),any())).thenReturn(row);
        var funnel=(Map<?,?>)service().dashboard(7,"analytics",7).sections().get("funnel");
        assertThat(funnel.get("orderCreatedCnt")).isEqualTo(5L);assertThat(funnel.get("paidRt")).isEqualTo(40.0);
        assertThat(funnel.get("medianPaySeconds")).isNull();
        verify(mapper).funnelWithMedian(day.minusDays(6).atStartOfDay(),day.atTime(14,0));
        verify(mapper,never()).payMinutes(any(),any());verify(mapper,never()).funnel(any(),any());
    }
    @Test void rankProjectionRemovesInternalTagAndPreservesNullRateOrdering() {
        when(auth.permissions(7)).thenReturn(List.of("SYS_STAT_SALES:READ","SYS_STAT_PRODUCT:READ"));
        Map<String,Object> nil=new HashMap<>(Map.of("rankKind","QTY","styleId",1L,"cancelReturnQty",10L));nil.put("cancelReturnRt",null);
        when(mapper.cancelReturnRanks(any(),any(),anyInt())).thenReturn(List.of(nil,Map.of("rankKind","QTY","styleId",2L,"cancelReturnQty",10L,"cancelReturnRt",50.0)));
        var ranks=(Map<?,?>)service().dashboard(7,"stats",null).sections().get("ranks");
        List<?> qty=(List<?>)ranks.get("weekCancelQty");
        assertThat(((Map<?,?>)qty.getFirst()).get("styleId")).isEqualTo(2L);
        assertThat(((Map<?,?>)qty.getLast()).containsKey("rankKind")).isFalse();
        verify(mapper,times(1)).cancelReturnRanks(day.minusDays(7),day.minusDays(1),5);
        verify(mapper,never()).cancelReturnSkus(any(),any(),anyBoolean(),anyInt());
    }
}
