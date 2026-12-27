package com.shop.inventory;

import com.shop.TestcontainersConfiguration;
import com.shop.inventory.mapper.StockMoveAdminMapper.ConversionFilter;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 원장이 많을 때 느리던 기초 재고 목록과 세트 처리 목록. 자료가 적은 시험 DB라 시간은 재지 않고, 값이 같은지와 읽는 길만 본다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class LedgerReasonIndexDbTest {
    static final String INDEX = "IX_INV_STOCK_LEDGER_REASON_CREATED_AT", HINT = "IGNORE INDEX FOR ORDER BY (PRIMARY)";

    @Autowired JdbcTemplate jdbc;
    @Autowired SqlSessionFactory sessions;

    @Test
    @Transactional(readOnly = true)
    @DisplayName("사유 색인을 써도 기초 재고와 세트 처리의 목록과 건수는 색인이 없을 때와 같고, 원장을 처음부터 끝까지 읽지 않는다")
    void sameRowsThroughReasonIndex() {
        Map<String, Object> opening = new HashMap<>();
        opening.put("warehouseIds", null);
        opening.put("keyword", null);
        opening.put("from", LocalDate.of(2020, 1, 1));
        opening.put("to", LocalDate.of(2030, 1, 1));
        opening.put("offset", 0);
        opening.put("size", 50);
        check("com.shop.inventory.mapper.StockSetupMapper.findOpenings", opening, true);
        check("com.shop.inventory.mapper.StockSetupMapper.countOpenings", opening, true);
        ConversionFilter f = new ConversionFilter();
        f.from = LocalDate.of(2020, 1, 1);
        f.to = LocalDate.of(2030, 1, 1);
        f.reasons = List.of("SET_BREAKDOWN_OUT", "SET_ASSEMBLY_IN");
        Map<String, Object> conversion = new HashMap<>(Map.of("f", f, "offset", 0, "size", 50));
        check("com.shop.inventory.mapper.StockMoveAdminMapper.findConversions", conversion, false);
        check("com.shop.inventory.mapper.StockMoveAdminMapper.countConversions", conversion, false);
    }

    private void check(String id, Map<String, Object> args, boolean rows) {
        var bound = sessions.getConfiguration().getMappedStatement(id).getBoundSql(args);
        var meta = sessions.getConfiguration().newMetaObject(args);
        Object[] values = bound.getParameterMappings().stream().map(p -> bound.hasAdditionalParameter(p.getProperty())
                ? bound.getAdditionalParameter(p.getProperty()) : meta.getValue(p.getProperty())).toArray();
        String sql = bound.getSql();
        assertThat(sql).containsOnlyOnce(HINT);
        var before = jdbc.queryForList(sql.replace(HINT, "IGNORE INDEX (" + INDEX + ")"), values);
        if (rows) assertThat(before).as("견줄 자료가 있어야 한다: " + id).isNotEmpty();
        assertThat(jdbc.queryForList(sql, values)).as(id).isEqualTo(before);
        String forced = sql.replace(HINT, "FORCE INDEX (" + INDEX + ")");
        assertThat(jdbc.queryForList(forced, values)).as(id).isEqualTo(before);
        assertThat(jdbc.queryForObject("EXPLAIN FORMAT=TREE " + forced, String.class, values)).as(id).contains("on l using " + INDEX);
        assertThat(jdbc.queryForObject("EXPLAIN FORMAT=TREE " + sql, String.class, values)).as(id).doesNotContain("Index scan on l using PRIMARY");
    }
}
