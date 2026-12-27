package com.shop.admin;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;
class DashboardRemainingReuseTest {
    @Test void memberAndManualGradePopulationShareOneScan() throws Exception {
        String q=DashboardReadReuseTest.sql("memberPopulation",Map.of());
        assertThat(q.split("FROM MBR_MEMBER",-1)).hasSize(2);
        assertThat(q).contains("manualCnt","withdrawalPendingCnt","dormantCnt","totalCnt","LEFT JOIN MBR_GRADE");
    }
    @Test void funnelIncludesTestOrdersOnlyForMedianAndKeepsEndExclusive() throws Exception {
        String q=DashboardReadReuseTest.sql("funnelWithMedian",Map.of("from",LocalDateTime.of(2026,12,14,0,0),"to",LocalDateTime.of(2026,12,27,14,0)));
        assertThat(q).contains("ROW_NUMBER() OVER","FLOOR(n / 2) + 1","ORDERED_AT >= ?","ORDERED_AT < ?","production","NO_MERGE");
        assertThat(q.split("FROM ORD_ORDER o",-1)).hasSize(2);
    }
    @Test void cancelReturnGroupingIsSharedByBothRanks() throws Exception {
        String q=DashboardReadReuseTest.sql("cancelReturnRanks",Map.of("fromDt",java.time.LocalDate.of(2026,12,20),"toDt",java.time.LocalDate.of(2026,12,26),"minQty",5));
        assertThat(q.split("FROM PRD_SKU_SALES_DAILY_STAT",-1)).hasSize(2);
        assertThat(q).contains("'QTY' AS rankKind","'RATE' AS rankKind","orderQty >= ?");
    }
}
