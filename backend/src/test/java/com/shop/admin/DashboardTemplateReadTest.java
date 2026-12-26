package com.shop.admin;

import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class DashboardTemplateReadTest {
    static String sql() throws Exception {
        var c = new Configuration();
        String resource = "mapper/admin/AdminDashboardMapper.xml";
        try (var in = DashboardTemplateReadTest.class.getClassLoader().getResourceAsStream(resource)) {
            new XMLMapperBuilder(in, c, resource, c.getSqlFragments()).parse();
        }
        return c.getMappedStatement("com.shop.admin.dashboard.AdminDashboardMapper.templateTypes")
                .getBoundSql(Map.of("now", LocalDateTime.of(2026,12,27,12,0),
                        "from", LocalDateTime.of(2026,12,27,0,0), "to", LocalDateTime.of(2026,12,28,0,0))).getSql();
    }
    @Test
    void countsSendsOnceBeforeJoiningTemplateVersions() throws Exception {
        String sql = sql();
        assertThat(sql).contains("LEFT JOIN", "GROUP BY x.NOTIFICATION_TYPE_CD, x.NOTIFICATION_CHANNEL_CD",
                "COALESCE(s.todaySentCnt, 0)", "COALESCE(s.todayFailedCnt, 0)", "x.CREATED_AT >= ?", "x.CREATED_AT < ?");
        assertThat(sql.split("FROM SYS_NOTIFICATION_SEND", -1)).hasSize(2);
        assertThat(sql).doesNotContain("SELECT COUNT(*)");
    }
}
