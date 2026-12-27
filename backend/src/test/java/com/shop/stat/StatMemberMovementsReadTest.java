package com.shop.stat;

import com.shop.stat.mapper.StatMapper;
import com.shop.stat.service.StatService;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** 저장 경계와 채널을 지키면서 전체 회원 스냅샷을 읽지 않는지 확인한다. */
class StatMemberMovementsReadTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 27);
    private static final Clock CLOCK = Clock.fixed(TODAY.atTime(12, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC);

    @Test void storedYesterdayAndLiveTodayKeepCountsAndChannel() { check(true); }
    @Test void unfinishedYesterdayIsRecalculatedWithToday() { check(false); }

    private void check(boolean aggregated) {
        var mapper = mock(StatMapper.class);
        var service = new StatService(mapper, new StatProperties(366, 366, 92, 500), null, null, null, CLOCK);
        var from = TODAY.minusDays(1);
        var live = aggregated ? TODAY : from;
        var storedTo = live.minusDays(1);
        when(mapper.aggregated(StatService.JOB_STAT, from)).thenReturn(aggregated);
        when(mapper.findMemberMovements(from, storedTo)).thenReturn(aggregated ? List.of(row(from, "PC", 7, 2)) : List.of());
        var liveRows = new ArrayList<Map<String, Object>>();
        if (!aggregated) liveRows.add(row(from, "PC", 7, 2));
        liveRows.add(row(TODAY, "PC", 0, 0));
        liveRows.add(row(TODAY, "APP", 99, 33));
        when(mapper.calcMemberMovements(live, TODAY, LocalDateTime.now(CLOCK))).thenReturn(liveRows);
        var result = service.memberMovements(from, TODAY, "PC");
        assertThat(result).containsExactly(
                Map.of("statDt", from, "joinChannelCd", "PC", "joinCnt", 7L, "withdrawalConfirmedCnt", 2L, "live", !aggregated),
                Map.of("statDt", TODAY, "joinChannelCd", "PC", "joinCnt", 0L, "withdrawalConfirmedCnt", 0L, "live", true));
        verify(mapper).aggregated(StatService.JOB_STAT, from);
        verify(mapper).findMemberMovements(from, storedTo);
        verify(mapper).calcMemberMovements(live, TODAY, LocalDateTime.now(CLOCK));
        verifyNoMoreInteractions(mapper);
    }

    private static Map<String, Object> row(LocalDate d, String channel, long joins, long withdrawn) {
        return Map.of("STAT_DT", d, "JOIN_CHANNEL_CD", channel, "JOIN_CNT", joins, "WITHDRAWAL_CONFIRMED_CNT", withdrawn);
    }
}
