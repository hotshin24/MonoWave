package com.shop.stat;

import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

class SeasonStoredIndexTest {
    @Test
    void storedSeasonUsesStyleDateIndexAndKeepsReturnCoverage() throws Exception {
        var c = new Configuration();
        String resource = "mapper/stat/SeasonStatMapper.xml";
        try (var in = getClass().getClassLoader().getResourceAsStream(resource)) {
            new XMLMapperBuilder(in, c, resource, c.getSqlFragments()).parse();
        }
        var args = new HashMap<String, Object>();
        args.put("seasonIds", List.of(1L, 4L));
        args.put("storedTo", LocalDate.of(2026, 12, 26));
        for (boolean returns : new boolean[]{false, true}) {
            args.put("returnsSince", returns ? LocalDate.of(2026, 12, 1).atStartOfDay() : null);
            String sql = c.getMappedStatement("com.shop.stat.mapper.SeasonStatMapper.sumStored").getBoundSql(args).getSql();
            assertThat(sql).contains("FORCE INDEX (IX_PRD_SKU_SALES_DAILY_STAT_STYLE_ID_SALES_DT)",
                    "x.STYLE_ID = st.STYLE_ID", "x.SALES_DT <= ?", "SUM(x.RETURNED_AMT)", "GROUP BY st.SEASON_ID");
            assertThat(sql).contains(returns ? "x.AGGREGATED_AT < ?" : "MAX(x.SALES_DT)");
        }
    }
}
