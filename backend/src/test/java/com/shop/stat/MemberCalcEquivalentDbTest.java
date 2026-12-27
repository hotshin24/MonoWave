package com.shop.stat;

import com.shop.TestcontainersConfiguration;
import com.shop.stat.mapper.StatMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class MemberCalcEquivalentDbTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired StatMapper mapper;
    @Test @Transactional(isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    void rangeEventsStatusAndGradeJsonMatchOriginalProcedure() {
        var from=LocalDate.of(2026,11,1); var to=LocalDate.of(2026,12,6);
        var until=to.atTime(12,0);
        jdbc.update("CALL SYS_STAT_MEMBER_CALC(?, ?, ?, 0)",from,to,until);
        var before=jdbc.queryForList("SELECT * FROM tmp_stat_member");
        assertThat(normalize(mapper.calcMembers(from,to,until))).isEqualTo(normalize(before));
    }
    private List<Map<String,String>> normalize(List<Map<String,Object>> rows) {
        List<Map<String,String>> out=new ArrayList<>();
        for(var row:rows) {
            Map<String,String> m=new TreeMap<>();
            row.forEach((k,v)->m.put(k,v==null?null:v instanceof Number?new BigDecimal(v.toString()).stripTrailingZeros().toPlainString():k.endsWith("_JSON")?new TreeMap<>(JsonMapper.builder().build().readValue(v.toString(),Map.class)).toString():v.toString()));
            out.add(m);
        }
        out.sort(Comparator.comparing(Object::toString));return out;
    }
}
