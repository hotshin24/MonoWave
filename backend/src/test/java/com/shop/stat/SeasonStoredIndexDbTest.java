package com.shop.stat;

import com.shop.TestcontainersConfiguration;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.util.HashMap;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class SeasonStoredIndexDbTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired SqlSessionFactory sessions;

    @Test
    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    void forcedAndOriginalPlansReturnIdenticalSeasonAmountsAndDates() {
        var ids = jdbc.queryForList("SELECT SEASON_ID FROM PRD_SEASON ORDER BY SEASON_ID", Long.class);
        assertThat(ids).isNotEmpty();
        var args = new HashMap<String, Object>();
        args.put("seasonIds", ids);
        args.put("storedTo", LocalDate.of(2026, 12, 26));
        for (boolean returns : new boolean[]{false, true}) {
            args.put("returnsSince", returns ? LocalDate.of(2026,12,1).atStartOfDay() : null);
            var bound = sessions.getConfiguration().getMappedStatement("com.shop.stat.mapper.SeasonStatMapper.sumStored").getBoundSql(args);
            Object[] values = bound.getParameterMappings().stream().map(p -> bound.hasAdditionalParameter(p.getProperty())
                    ? bound.getAdditionalParameter(p.getProperty()) : args.get(p.getProperty())).toArray();
            String sql = bound.getSql();
            var original = jdbc.queryForList(sql.replace("FORCE INDEX (IX_PRD_SKU_SALES_DAILY_STAT_STYLE_ID_SALES_DT)", ""), values);
            assertThat(jdbc.queryForList(sql, values)).containsExactlyInAnyOrderElementsOf(original);
        }
    }
}
