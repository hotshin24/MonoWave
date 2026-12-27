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
            var original = jdbc.queryForList(sql.replace("FORCE INDEX (IX_PRD_SKU_SALES_DAILY_STAT_SEASON_SUM)", ""), values);
            assertThat(jdbc.queryForList(sql, values)).containsExactlyInAnyOrderElementsOf(original);
            // 표의 행을 다시 찾아가면 170만 행에서 20초가 넘는다. 색인만 읽는지 본다
            assertThat(jdbc.queryForObject("EXPLAIN FORMAT=TREE " + sql, String.class, values)).containsPattern("Covering index [a-z ]+ on x using IX_PRD_SKU_SALES_DAILY_STAT_SEASON_SUM");   // 자료가 적으면 이 표부터 읽어 lookup 대신 scan일 수 있다
        }
    }
}
