package com.shop.admin;

import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;

/** 같은 집계를 위해 발송 원장을 반복 읽거나 재고 행마다 상품 차원을 잇지 않는다. */
class DashboardReadReuseTest {
    static String sql(String id, Map<String, Object> params) throws Exception {
        var c = new Configuration();
        String resource = "mapper/admin/AdminDashboardMapper.xml";
        try (var in = DashboardReadReuseTest.class.getClassLoader().getResourceAsStream(resource)) {
            new XMLMapperBuilder(in, c, resource, c.getSqlFragments()).parse();
        }
        return c.getMappedStatement("com.shop.admin.dashboard.AdminDashboardMapper." + id)
                .getBoundSql(params).getSql().replaceAll("\\s+", " ");
    }
    @Test void sendSummaryReadsPeriodOnceAndKeepsAllCounters() throws Exception {
        String sql = sql("sendSummary", Map.of("from", LocalDateTime.of(2026,12,14,0,0), "to", LocalDateTime.of(2026,12,27,12,0)));
        assertThat(sql).contains("CREATED_AT >= ?", "CREATED_AT < ?", "waitingCnt", "fallbackCnt", "suppressedCnt",
                "GROUP BY DATE(CREATED_AT), NOTIFICATION_TYPE_CD, NOTIFICATION_CHANNEL_CD");
        assertThat(sql.split("FROM SYS_NOTIFICATION_SEND", -1)).hasSize(2);
        assertThat(sql("templateVersions", Map.of("now", LocalDateTime.of(2026,12,27,12,0))))
                .doesNotContain("SYS_NOTIFICATION_SEND");
    }
    @Test void stockIsGroupedWithinScopeBeforeJoiningProductDimensions() throws Exception {
        for (String by : List.of("CATEGORY", "BRAND")) {
            var p = new HashMap<String,Object>(); p.put("by", by); p.put("warehouseIds", List.of(3L, 8L));
            String sql = sql("stockShare", p);
            assertThat(sql).contains("SUM(AVAILABLE_QTY) AS AVAILABLE_QTY", "GROUP BY SKU_ID", "WAREHOUSE_ID IN", "COUNT(DISTINCT st.SKU_ID)");
            assertThat(sql.indexOf("GROUP BY SKU_ID")).isLessThan(sql.indexOf("JOIN PRD_SKU"));
        }
    }
}
