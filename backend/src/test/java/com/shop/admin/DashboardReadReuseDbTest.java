package com.shop.admin;

import com.shop.TestcontainersConfiguration;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;

/** 고치기 전 SQL과 새 SQL을 같은 CTE 자료로 비교한다. 원장 쓰기 없음. */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class DashboardReadReuseDbTest {
    @Autowired JdbcTemplate jdbc;
    private static final String BEFORE = """
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "https://mybatis.org/dtd/mybatis-3-mapper.dtd">
<mapper namespace="before"><select id="sendByChannel" resultType="java.util.LinkedHashMap">
        SELECT NOTIFICATION_CHANNEL_CD AS channelCd,
               SUM(NOTIFICATION_SEND_STATUS_CD IN ('ACCEPTED', 'DELIVERED')) AS sentCnt,
               SUM(NOTIFICATION_SEND_STATUS_CD = 'FAILED') AS failedCnt,
               SUM(NOTIFICATION_SEND_STATUS_CD IN ('PENDING', 'SENDING')) AS waitingCnt,
               SUM(NOTIFICATION_SEND_STATUS_CD = 'SUPPRESSED') AS suppressedCnt,
               SUM(FALLBACK_OF_NOTIFICATION_SEND_ID IS NOT NULL) AS fallbackCnt
          FROM SYS_NOTIFICATION_SEND
         WHERE CREATED_AT &gt;= #{from} AND CREATED_AT &lt; #{to}
         GROUP BY NOTIFICATION_CHANNEL_CD
    </select>

    <select id="sendTrend" resultType="java.util.LinkedHashMap">
        SELECT DATE(CREATED_AT) AS dt, NOTIFICATION_CHANNEL_CD AS channelCd,
               SUM(NOTIFICATION_SEND_STATUS_CD IN ('ACCEPTED', 'DELIVERED')) AS sentCnt, SUM(NOTIFICATION_SEND_STATUS_CD = 'FAILED') AS failedCnt
          FROM SYS_NOTIFICATION_SEND
         WHERE CREATED_AT &gt;= #{from} AND CREATED_AT &lt; #{to}
         GROUP BY DATE(CREATED_AT), NOTIFICATION_CHANNEL_CD
    </select>

    
    <select id="templateTypes" resultType="java.util.LinkedHashMap">
        
        SELECT t.typeCd, t.channelCd, t.currentVersionNo, t.inReviewCnt,
               COALESCE(s.todaySentCnt, 0) AS todaySentCnt, COALESCE(s.todayFailedCnt, 0) AS todayFailedCnt
          FROM (
            SELECT t.NOTIFICATION_TYPE_CD AS typeCd, t.NOTIFICATION_CHANNEL_CD AS channelCd,
                   MAX(CASE WHEN t.USE_START_AT &lt;= #{now} AND (t.USE_END_AT IS NULL OR t.USE_END_AT &gt; #{now}) THEN t.TEMPLATE_VER END) AS currentVersionNo,
                   SUM(t.TEMPLATE_APPROVAL_STATUS_CD = 'IN_REVIEW') AS inReviewCnt
              FROM SYS_NOTIFICATION_TEMPLATE t
             GROUP BY t.NOTIFICATION_TYPE_CD, t.NOTIFICATION_CHANNEL_CD
          ) t
          LEFT JOIN (
            SELECT x.NOTIFICATION_TYPE_CD, x.NOTIFICATION_CHANNEL_CD,
                   SUM(x.NOTIFICATION_SEND_STATUS_CD IN ('ACCEPTED', 'DELIVERED')) AS todaySentCnt,
                   SUM(x.NOTIFICATION_SEND_STATUS_CD = 'FAILED') AS todayFailedCnt
              FROM SYS_NOTIFICATION_SEND x
             WHERE x.CREATED_AT &gt;= #{from} AND x.CREATED_AT &lt; #{to}
             GROUP BY x.NOTIFICATION_TYPE_CD, x.NOTIFICATION_CHANNEL_CD
          ) s ON s.NOTIFICATION_TYPE_CD = t.typeCd AND s.NOTIFICATION_CHANNEL_CD = t.channelCd
         ORDER BY t.typeCd, t.channelCd
    </select>

    <select id="stockShare" resultType="java.util.LinkedHashMap">
        SELECT <choose><when test="by == 'CATEGORY'">c.CATEGORY_PATH_KEY_VAL AS `key`, c.CATEGORY_NM AS name</when><otherwise>b.BRAND_ID AS `key`, b.BRAND_NM AS name</otherwise></choose>,
               SUM(st.AVAILABLE_QTY) AS available, COUNT(DISTINCT st.SKU_ID) AS skuCnt
          FROM INV_STOCK st JOIN PRD_SKU k ON k.SKU_ID = st.SKU_ID JOIN PRD_STYLE_COLOR sc ON sc.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN PRD_STYLE s ON s.STYLE_ID = sc.STYLE_ID
        <choose>
            <when test="by == 'CATEGORY'">JOIN PRD_CATEGORY g ON g.CATEGORY_ID = s.CATEGORY_ID JOIN PRD_CATEGORY c ON c.CATEGORY_PATH_KEY_VAL = SUBSTRING_INDEX(g.CATEGORY_PATH_KEY_VAL, '/', 1)</when>
            <otherwise>JOIN PRD_BRAND b ON b.BRAND_ID = s.BRAND_ID</otherwise>
        </choose>
        <where><if test="warehouseIds != null"> AND st.WAREHOUSE_ID IN <foreach collection="warehouseIds" item="id" open="(" separator="," close=")">#{id}</foreach></if></where>
         GROUP BY `key`, name ORDER BY available DESC, `key`
    </select>

    
    </mapper>
        """;
    private String before(String id, Map<String,Object> p) {
        var c = new Configuration();
        new XMLMapperBuilder(new ByteArrayInputStream(BEFORE.getBytes(StandardCharsets.UTF_8)), c, "before.xml", c.getSqlFragments()).parse();
        return c.getMappedStatement("before."+id).getBoundSql(p).getSql();
    }
    private static final LocalDateTime FROM = LocalDateTime.of(2026,12,14,0,0), TODAY = LocalDateTime.of(2026,12,27,0,0), TO = TODAY.plusHours(12);
    private static final Map<String,Object> PERIOD = Map.of("from", FROM, "to", TO, "now", TO);
    private static final String SENDS = """
        WITH SYS_NOTIFICATION_SEND AS (
          SELECT 1 NOTIFICATION_SEND_ID, 'A' NOTIFICATION_TYPE_CD, 'SMS' NOTIFICATION_CHANNEL_CD, CAST('2026-12-27 00:00:00' AS DATETIME) CREATED_AT, 'ACCEPTED' NOTIFICATION_SEND_STATUS_CD, NULL FALLBACK_OF_NOTIFICATION_SEND_ID
          UNION ALL SELECT 2,'A','SMS','2026-12-27 11:00:00','FAILED',1
          UNION ALL SELECT 3,'B','SMS','2026-12-27 11:01:00','PENDING',NULL
          UNION ALL SELECT 4,'A','EMAIL','2026-12-27 11:02:00','SUPPRESSED',NULL
          UNION ALL SELECT 5,'A','SMS','2026-12-26 23:59:59','DELIVERED',NULL
          UNION ALL SELECT 6,'A','SMS','2026-12-14 00:00:00','FAILED',NULL
          UNION ALL SELECT 7,'A','SMS','2026-12-13 23:59:59','FAILED',NULL
          UNION ALL SELECT 8,'A','SMS','2026-12-27 12:00:00','FAILED',NULL
          UNION ALL SELECT 9,'B','LMS','2026-12-27 11:03:00','SENDING',NULL
        ), SYS_NOTIFICATION_TEMPLATE AS (
          SELECT 'A' NOTIFICATION_TYPE_CD, 'SMS' NOTIFICATION_CHANNEL_CD, 1 TEMPLATE_VER, CAST('2026-12-01' AS DATETIME) USE_START_AT, CAST('2026-12-27 12:00:00' AS DATETIME) USE_END_AT, 'APPROVED' TEMPLATE_APPROVAL_STATUS_CD
          UNION ALL SELECT 'A','SMS',2,'2026-12-27 12:00:00',NULL,'IN_REVIEW'
          UNION ALL SELECT 'C','EMAIL',1,NULL,NULL,'IN_REVIEW'
        )
        """;
    @Test void notificationRollupsMatchOriginalSql() throws Exception {
        String summary = DashboardReadReuseTest.sql("sendSummary", PERIOD);
        String rolled = "SELECT channelCd, SUM(sentCnt) sentCnt, SUM(failedCnt) failedCnt, SUM(waitingCnt) waitingCnt, SUM(suppressedCnt) suppressedCnt, SUM(fallbackCnt) fallbackCnt FROM ("+summary+") q WHERE dt = '2026-12-27' GROUP BY channelCd";
        var p = new HashMap<>(PERIOD); p.put("from", TODAY);
        assertThat(jdbc.queryForList(SENDS+rolled, FROM,TO)).containsExactlyInAnyOrderElementsOf(jdbc.queryForList(SENDS+before("sendByChannel",p), TODAY,TO));
        String trend = "SELECT dt,channelCd,SUM(sentCnt) sentCnt,SUM(failedCnt) failedCnt FROM ("+summary+") q GROUP BY dt,channelCd";
        assertThat(jdbc.queryForList(SENDS+trend, FROM,TO)).containsExactlyInAnyOrderElementsOf(jdbc.queryForList(SENDS+before("sendTrend",PERIOD),FROM,TO));
        String types = "SELECT v.*,COALESCE(s.todaySentCnt,0) todaySentCnt,COALESCE(s.todayFailedCnt,0) todayFailedCnt FROM ("+DashboardReadReuseTest.sql("templateVersions",PERIOD)+") v LEFT JOIN (SELECT typeCd,channelCd,SUM(sentCnt) todaySentCnt,SUM(failedCnt) todayFailedCnt FROM ("+summary+") q WHERE dt='2026-12-27' GROUP BY typeCd,channelCd) s ON s.typeCd=v.typeCd AND s.channelCd=v.channelCd ORDER BY v.typeCd,v.channelCd";
        assertThat(jdbc.queryForList(SENDS+types,TO,TO,FROM,TO)).containsExactlyElementsOf(jdbc.queryForList(SENDS+before("templateTypes",p),TO,TO,TODAY,TO));
    }
    private static final String STOCKS = """
        WITH INV_STOCK AS (SELECT 1 SKU_ID, 3 WAREHOUSE_ID, 4 AVAILABLE_QTY UNION ALL SELECT 1,8,6 UNION ALL SELECT 2,3,0 UNION ALL SELECT 3,8,2),
        PRD_SKU AS (SELECT 1 SKU_ID, 1 STYLE_COLOR_ID UNION ALL SELECT 2,1 UNION ALL SELECT 3,2),
        PRD_STYLE_COLOR AS (SELECT 1 STYLE_COLOR_ID,1 STYLE_ID UNION ALL SELECT 2,2),
        PRD_STYLE AS (SELECT 1 STYLE_ID,2 CATEGORY_ID,1 BRAND_ID UNION ALL SELECT 2,3,2),
        PRD_CATEGORY AS (SELECT 1 CATEGORY_ID,'10' CATEGORY_PATH_KEY_VAL,'의류' CATEGORY_NM UNION ALL SELECT 2,'10/11','상의' UNION ALL SELECT 3,'10/12','하의'),
        PRD_BRAND AS (SELECT 1 BRAND_ID,'가' BRAND_NM UNION ALL SELECT 2,'나')
        """;
    @Test void skuGroupingPreservesTotalsDistinctSkuAndWarehouseScope() throws Exception {
        for (String by : List.of("CATEGORY","BRAND")) for (List<Long> scope : Arrays.<List<Long>>asList(null,List.of(3L),List.of(3L,8L))) {
            var p = new HashMap<String,Object>();p.put("by",by);p.put("warehouseIds",scope);
            Object[] args = scope == null ? new Object[0] : scope.toArray();
            assertThat(jdbc.queryForList(STOCKS+DashboardReadReuseTest.sql("stockShare",p),args))
                    .containsExactlyElementsOf(jdbc.queryForList(STOCKS+before("stockShare",p),args));
        }
    }
}
