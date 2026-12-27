package com.shop.batch;

import com.shop.batch.BatchRunner.BatchContext;
import com.shop.batch.BatchRunner.Outcome;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import java.util.*;
import java.util.function.Function;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DailyCheckObservationTest {
    @Test void observationsKeepTheirCountAndSamplesWithoutViolationAlerts() {
        var ctx = mock(BatchContext.class);
        var alerts = mock(BatchAlerts.class);
        List<Map<String,Object>> notes = new ArrayList<>();
        doAnswer(call -> { notes.add(call.getArgument(1)); return null; }).when(ctx).note(eq("checks"), any());
        doAnswer(call -> {
            List<String> rules = call.getArgument(0);
            Function<String, Outcome> work = call.getArgument(2);
            for (String rule : rules) work.apply(rule);
            return null;
        }).when(ctx).each(anyList(), any(), any());
        var checks = new DailyChecks(mock(BatchMapper.class), alerts, mock(PlatformTransactionManager.class), null);
        assertThat(checks.run(ctx,"DLV_DAILY_CHECK","배송 매일 검증",List.of("PICKUP_TIME_UNKNOWN"),r -> 11L,
                (r,n) -> List.of("DLV_PICKUP_WAYBILL:1"),null,List.of(),Set.of("PICKUP_TIME_UNKNOWN"))).isZero();
        assertThat(notes.getFirst()).containsEntry("violations",0L).containsEntry("observations",11L)
                .containsEntry("status",DailyChecks.PASSED).containsEntry("rows",List.of("DLV_PICKUP_WAYBILL:1"));
        verify(ctx, never()).count("rules_violated");
        verifyNoInteractions(alerts);
    }
}
