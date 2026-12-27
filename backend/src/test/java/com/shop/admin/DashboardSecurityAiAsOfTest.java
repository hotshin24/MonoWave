package com.shop.admin;

import com.shop.admin.dashboard.*;
import com.shop.admin.query.*;
import com.shop.admin.service.AdminAuthorization;
import com.shop.ai.run.*;
import com.shop.common.code.PolicyValues;
import com.shop.common.time.BusinessCalendar;
import com.shop.ops.*;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** 보안은 [시작,조회시각), AI 비용은 현재 틱까지 포함한다. DB·모델 없이. */
class DashboardSecurityAiAsOfTest {
    static final LocalDateTime NOW=LocalDateTime.of(2026,12,27,9,43,0,123456000);
    static final LocalDate DAY=NOW.toLocalDate();
    static final Clock CLOCK=Clock.fixed(NOW.atZone(ZoneId.of("Asia/Seoul")).toInstant(),ZoneId.of("Asia/Seoul"));
    final AdminAuditMapper auditMapper=mock(AdminAuditMapper.class);
    AdminAuditService audit() {
        var policy=mock(AuditPolicy.class);
        when(policy.defaultMonths()).thenReturn(1);when(policy.maxMonths()).thenReturn(3);
        when(policy.targetMaxYears()).thenReturn(3);when(policy.pageDefaultSize()).thenReturn(50);
        when(policy.pageMaxSize()).thenReturn(100);when(policy.summaryListLimit()).thenReturn(100);
        when(policy.loginFailureCnt()).thenReturn(3);when(policy.bulkDownloadCnt()).thenReturn(100);when(policy.reviewCycleMonths()).thenReturn(1);
        when(policy.workStartTime()).thenReturn(LocalTime.of(8,0));when(policy.workEndTime()).thenReturn(LocalTime.of(20,0));
        when(auditMapper.findLastReview(any())).thenReturn(null);
        return new AdminAuditService(auditMapper,policy,null,CLOCK,mock(BusinessCalendar.class));
    }
    @Test void auditReviewAndHistoryExcludeFutureAndKeepPastDayEnd() {
        var service=audit();service.review(DAY,DAY);
        verify(auditMapper).reviewCounts(eq(DAY.atStartOfDay()),eq(NOW),anyInt());
        verify(auditMapper).findPiiAccessForReview(DAY.atStartOfDay(),NOW);
        verify(auditMapper).findLoginEvents(DAY.atStartOfDay(),NOW);
        service.accessLogs(DAY,DAY,null,null,null,null,null,null);
        service.actionLogs(DAY,DAY,null,null,null,null,null,null,null);
        service.dataChanges(DAY,DAY,null,null,null,null,null,null);
        for(var call:mockingDetails(auditMapper).getInvocations()) {
            Object first=call.getArguments().length==0?null:call.getArguments()[0];
            if(first instanceof AdminAuditService.AccessFilter f) assertThat(f.to).isEqualTo(NOW);
            if(first instanceof AdminAuditService.ActionFilter f) assertThat(f.to).isEqualTo(NOW);
            if(first instanceof AdminAuditService.ChangeFilter f) assertThat(f.to).isEqualTo(NOW);
        }
        service.review(DAY.minusDays(1),DAY.minusDays(1));
        verify(auditMapper).reviewCounts(eq(DAY.minusDays(1).atStartOfDay()),eq(DAY.atStartOfDay()),anyInt());
    }
    @Test void securityCardsAndTrendUseResponseTime() {
        var mapper=mock(AdminDashboardMapper.class);var auth=mock(AdminAuthorization.class);
        when(auth.permissions(7)).thenReturn(List.of("SYS_PII_ACCESS_LOG:READ"));
        var service=new AdminDashboardService(mapper,auth,null,null,null,null,null,null,null,audit(),null,
            mock(PurgeReviewService.class,RETURNS_DEEP_STUBS),null,null,CLOCK);
        assertThat(service.dashboard(7,"security",null).baseAt()).isEqualTo(NOW);
        verify(mapper).unmaskCnt(DAY.atStartOfDay(),NOW);
        verify(mapper).securityTrend(eq(DAY.minusDays(13).atStartOfDay()),eq(NOW));
        verify(auditMapper).reviewCounts(eq(DAY.atStartOfDay()),eq(NOW),anyInt());
    }
    AiUsageService usage(AiUsageMapper mapper) {
        var policy=mock(AiMapper.class);when(policy.findPolicyValue(anyString(),anyString())).thenReturn("1");
        when(mapper.countRuns(any(),any())).thenAnswer(c->new HashMap<>(Map.of("runCnt",0L)));
        return new AiUsageService(mapper,policy,mock(AiProperties.class),CLOCK,com.shop.ai.run.AiPracticePeriods.none());
    }
    @Test void usageBudgetsDailyAndRunListClampAtSameNow() {
        var mapper=mock(AiUsageMapper.class);var service=usage(mapper);
        service.usage(DAY.minusDays(6),DAY);service.daily(DAY.minusDays(6),DAY);service.runs(DAY,DAY,null,null,1,50);
        Set<String> queries=new HashSet<>();
        for(var call:mockingDetails(mapper).getInvocations()) {
            if(call.getArguments().length<2 || !(call.getArguments()[0] instanceof LocalDateTime)) continue;
            queries.add(call.getMethod().getName());
            assertThat(call.getArgument(1,LocalDateTime.class)).as(call.getMethod().getName()).isEqualTo(NOW.plusNanos(1000));
        }
        assertThat(queries).contains("sumByBudget","sumReserved","countRuns","sumTokens","sumByModel","sumByAgent",
            "countByAgent","countFailures","countDaily","sumDaily","sumDailyReserved","findRunList","countRunList");
    }
    @Test void dailyKeepsTodayAndEmptyFutureCalendarSlotsButNotFutureRuns() {
        var mapper=mock(AiUsageMapper.class);var service=usage(mapper);
        when(mapper.countDaily(any(),any(),any())).thenAnswer(c->{
            LocalDateTime end=c.getArgument(1);long count=NOW.plusHours(1).isBefore(end)?2L:1L;
            return List.of(new HashMap<>(Map.of("dt",DAY.toString(),"fake",0,"agentCd","SALES_ANALYST","runCnt",count)));
        });
        var result=service.daily(DAY,DAY.plusDays(2));
        List<?> days=(List<?>)result.get("days");assertThat(days).hasSize(3);
        Map<?,?> today=(Map<?,?>)days.getFirst();
        assertThat(((Map<?,?>)today.get("real")).get("runCnt")).isEqualTo(1L);
        assertThat(result.get("readAt")).isEqualTo(NOW);
        assertThat(today.get("counting")).isEqualTo(true);
        assertThat(((Map<?,?>)((Map<?,?>)days.getLast()).get("real")).get("runCnt")).isEqualTo(0L);
    }
    @Test void dailyPastDayStillEndsAtFollowingMidnight() {
        var mapper=mock(AiUsageMapper.class);var service=usage(mapper);
        var result=service.daily(DAY.minusDays(1),DAY.minusDays(1));
        verify(mapper).countDaily(DAY.minusDays(1).atStartOfDay(),DAY.atStartOfDay(),List.of());
        assertThat((List<?>)result.get("days")).hasSize(1);
    }
    @Test void opsSuppliesCutoffToEveryTodayAndEndedQuery() {
        var mapper=mock(OpsMapper.class);var reader=mock(OpsReader.class);
        when(reader.read(anyString(),any(),any())).thenAnswer(c->{
            Supplier<?> query=c.getArgument(2);return new OpsReader.Reading<>(query.get(),NOW,false);
        });
        when(reader.readSnapshot(anyString(),any(),any())).thenAnswer(c->{
            Supplier<?> query=c.getArgument(2);return new OpsReader.Reading<>(query.get(),NOW,false);
        });
        var policy=mock(PolicyValues.class);when(policy.text(any())).thenReturn("1");
        new AiOpsService(mapper,reader,mock(AiEngine.class,RETURNS_DEEP_STUBS),policy,CLOCK,new com.shop.ai.run.AiRefusals(CLOCK),com.shop.ai.run.AiPracticePeriods.none()).now();
        assertThat(mockingDetails(mapper).getInvocations().stream().map(c->c.getMethod().getName()).toList())
            .contains("sumSpent","sumCalls","countRunsByStatus","countNotJoined");
        for(var call:mockingDetails(mapper).getInvocations()) {
            String name=call.getMethod().getName();
            if(name.equals("findActiveRuns")) assertThat(call.getArgument(0,LocalDateTime.class)).isEqualTo(NOW);
            else assertThat(call.getArguments()).as(name).contains(
                Set.of("sumSpent","countRunsByStatus","countNotJoined","sumCalls").contains(name)?NOW.plusNanos(1000):NOW);
        }
    }
    @Test void opsSqlBoundsRunsAndEndedCompletionStrictly() throws Exception {
        var c=new Configuration();String resource="mapper/ops/OpsMapper.xml";
        try(var in=getClass().getClassLoader().getResourceAsStream(resource)) {
            new XMLMapperBuilder(in,c,resource,c.getSqlFragments()).parse();
        }
        for(String name:List.of("findActiveRuns","findEndedRuns","countRunsByStatus","countNotJoined","sumSpent","sumCalls")) {
            String sql=c.getMappedStatement(OpsMapper.class.getName()+"."+name)
                .getBoundSql(Map.of("now",NOW,"until",NOW,"since",DAY.atStartOfDay(),"from",NOW.minusDays(1),"max",20))
                .getSql().replaceAll("\\s+"," ");
            assertThat(sql).as(name).contains("r.ACCEPTED_AT < ?").doesNotContain("r.ACCEPTED_AT <= ?");
            if(name.equals("findEndedRuns")) assertThat(sql).contains("r.ENDED_AT < ?");
            assertThat(c.getMappedStatement(OpsMapper.class.getName()+"."+name).getTimeout()).isEqualTo(2);
        }
    }
}
