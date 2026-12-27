package com.shop.ai.run;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** DATETIME(6): 현재 시각은 비용에 포함, 선택한 과거일의 다음0시는 제외한다. DB·모델 없이. */
class AiUsageBoundaryTest {
    record Cost(LocalDateTime accepted, String actual, String estimated, String reserved) {}
    static BigDecimal sum(List<Cost> rows, LocalDateTime from, LocalDateTime until, int column) {
        return rows.stream().filter(r->!r.accepted().isBefore(from) && r.accepted().isBefore(until))
            .map(r->new BigDecimal(column==0?r.actual():column==1?r.estimated():r.reserved()))
            .reduce(BigDecimal.ZERO,BigDecimal::add);
    }
    AiUsageService service(LocalDateTime now,List<Cost> rows) {
        var mapper=mock(AiUsageMapper.class);var policies=mock(AiMapper.class);
        when(policies.findPolicyValue(anyString(),anyString())).thenReturn("100");
        when(mapper.countRuns(any(),any())).thenAnswer(c->new HashMap<>(Map.of("runCnt",0L)));
        when(mapper.sumByBudget(any(),any())).thenAnswer(c->List.of(Map.of("code","ADMIN",
            "actualUsd",sum(rows,c.getArgument(0),c.getArgument(1),0),
            "estimatedUsd",sum(rows,c.getArgument(0),c.getArgument(1),1))));
        when(mapper.sumReserved(any(),any())).thenAnswer(c->List.of(Map.of("code","ADMIN",
            "reservedUsd",sum(rows,c.getArgument(0),c.getArgument(1),2))));
        var zone=ZoneId.of("Asia/Seoul");
        return new AiUsageService(mapper,policies,mock(AiProperties.class),Clock.fixed(now.atZone(zone).toInstant(),zone),AiPracticePeriods.none());
    }
    @Test void sameTickCostAndReservationCannotDisappearButNextTickIsExcluded() {
        var now=LocalDateTime.of(2026,12,6,12,0,0,123456000);
        var service=service(now,List.of(new Cost(now.minusNanos(1000),"0.001","0","0"),
            new Cost(now,"0.002","0.003","0.007063"),new Cost(now.plusNanos(1000),"1","1","1")));
        Map<String,Object> result=service.usage(null,null);
        List<?> budgets=(List<?>)result.get("budgets");
        for(String code:List.of("TOTAL","ADMIN")) {
            Map<?,?> budget=(Map<?,?>)budgets.stream().filter(b->code.equals(((Map<?,?>)b).get("code"))).findFirst().orElseThrow();
            BigDecimal cost=((BigDecimal)budget.get("actualUsd")).add((BigDecimal)budget.get("estimatedUsd")).add((BigDecimal)budget.get("reservedUsd"));
            assertThat(cost).isEqualByComparingTo("0.013063");
            assertThat((BigDecimal)budget.get("remainingUsd")).isEqualByComparingTo(new BigDecimal("100").subtract(cost));
        }
        assertThat((BigDecimal)((Map<?,?>)result.get("cost")).get("estimatedUsd")).isEqualByComparingTo("0.003");
        assertThat((BigDecimal)((Map<?,?>)result.get("cost")).get("reservedUsd")).isEqualByComparingTo("0.007063");
    }
    @Test void historicalDayKeepsItsExclusiveNextMidnight() {
        var day=LocalDate.of(2026,12,5);var end=day.plusDays(1).atStartOfDay();
        var service=service(end.plusHours(12),List.of(new Cost(end.minusNanos(1000),"0.01","0","0"),new Cost(end,"0.02","0","0")));
        Map<?,?> cost=(Map<?,?>)service.usage(day,day).get("cost");
        assertThat((BigDecimal)cost.get("actualUsd")).isEqualByComparingTo("0.01");
    }
    @Test void midnightAndLastMicrosecondNeverLeakIntoAnotherDay() {
        for(LocalDateTime now:List.of(LocalDateTime.of(2026,12,6,0,0),LocalDateTime.of(2026,12,6,23,59,59,999999000))) {
            var service=service(now,List.of(new Cost(now,"0.01","0","0"),new Cost(now.plusNanos(1000),"1","0","0")));
            assertThat((BigDecimal)((Map<?,?>)service.usage(now.toLocalDate(),now.toLocalDate()).get("cost")).get("actualUsd"))
                .as(now.toString()).isEqualByComparingTo("0.01");
        }
    }
    @Test void costBreakdownRequiresOneRepeatableReadSnapshot() throws Exception {
        var tx=AiUsageService.class.getMethod("usage",LocalDate.class,LocalDate.class)
            .getAnnotation(org.springframework.transaction.annotation.Transactional.class);
        assertThat(tx.readOnly()).isTrue();
        assertThat(tx.isolation()).isEqualTo(org.springframework.transaction.annotation.Isolation.REPEATABLE_READ);
    }
    @Test void opsCostSnapshotDoesNotChangeOtherMonitorTransactions() throws Exception {
        var manager=mock(org.springframework.transaction.PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenReturn(new org.springframework.transaction.support.SimpleTransactionStatus());
        var reader=new com.shop.ops.OpsReader(manager,Clock.systemUTC());
        reader.read("ordinary",Duration.ZERO,()->"normal");
        com.shop.ops.OpsReader.class.getMethod("readSnapshot",String.class,Duration.class,java.util.function.Supplier.class)
            .invoke(reader,"cost",Duration.ZERO,(java.util.function.Supplier<String>)()->"cost");
        var args=org.mockito.ArgumentCaptor.forClass(org.springframework.transaction.TransactionDefinition.class);
        verify(manager,times(2)).getTransaction(args.capture());
        assertThat(args.getAllValues().get(0).getIsolationLevel()).isEqualTo(org.springframework.transaction.TransactionDefinition.ISOLATION_DEFAULT);
        assertThat(args.getAllValues().get(1).getIsolationLevel()).isEqualTo(org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ);
        assertThat(args.getAllValues().get(1).isReadOnly()).isTrue();
        assertThat(args.getAllValues().get(1).getTimeout()).isEqualTo(3);
    }

}
