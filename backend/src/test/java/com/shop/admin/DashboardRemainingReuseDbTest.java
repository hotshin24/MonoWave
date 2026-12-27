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
/** 같은 CTE 자료에 수정 전 SQL과 수정 후 SQL을 적용한다. 원장 쓰기는 없다. */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class DashboardRemainingReuseDbTest {
    @Autowired JdbcTemplate jdbc;
    private static final String BEFORE = """
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "https://mybatis.org/dtd/mybatis-3-mapper.dtd">
<mapper namespace="before100"><sql id="notTest">
        NOT EXISTS (SELECT 1 FROM ORD_MEMBER_ORDER_DETAIL t WHERE t.ORDER_ID = o.ORDER_ID AND t.ORDER_TEST_ACCOUNT_YN = 'Y')
    </sql>

    

    
    
    <select id="manualGrades" resultType="java.util.LinkedHashMap">
        SELECT g.GRADE_CD AS gradeCd, COUNT(*) AS cnt
          FROM MBR_MEMBER m JOIN MBR_GRADE g ON g.GRADE_ID = m.GRADE_ID
         WHERE m.MANUAL_GRADE_YN = 'Y' AND m.TEST_ACCOUNT_YN = 'N'
           AND m.MEMBER_STATUS_CD IN ('ACTIVE', 'DORMANT', 'WITHDRAWAL_PENDING', 'SUSPENDED')
         GROUP BY g.GRADE_CD
    </select>

    
    <select id="memberCounts" resultType="java.util.LinkedHashMap">
        SELECT
          (SELECT COUNT(*) FROM MBR_MEMBER_DETAIL d JOIN MBR_MEMBER m ON m.MEMBER_ID = d.MEMBER_ID
            WHERE d.LAST_LOGIN_AT &gt;= #{from} AND d.LAST_LOGIN_AT &lt; #{to} AND m.TEST_ACCOUNT_YN = 'N') AS loginCnt,
          (SELECT COUNT(*) FROM MBR_MEMBER WHERE MEMBER_STATUS_CD = 'WITHDRAWAL_PENDING' AND TEST_ACCOUNT_YN = 'N') AS withdrawalPendingCnt,
          (SELECT COUNT(*) FROM MBR_MEMBER WHERE MEMBER_STATUS_CD = 'DORMANT' AND TEST_ACCOUNT_YN = 'N') AS dormantCnt,
          (SELECT COUNT(*) FROM MBR_MEMBER
            WHERE MEMBER_STATUS_CD IN ('ACTIVE', 'DORMANT', 'WITHDRAWAL_PENDING', 'SUSPENDED') AND TEST_ACCOUNT_YN = 'N') AS totalCnt
    </select>

    <select id="cancelReturnSkus" resultType="java.util.LinkedHashMap">
        SELECT x.STYLE_ID AS styleId, st.STYLE_NM AS styleNm, sc.COLOR_DISPLAY_NM AS colorNm, sk.SIZE_CD AS sizeNm,
               SUM(x.ORDER_QTY) AS orderQty, SUM(x.CANCELED_QTY) + SUM(x.RETURNED_QTY) AS cancelReturnQty,
               ROUND((SUM(x.CANCELED_QTY) + SUM(x.RETURNED_QTY)) * 100.0 / NULLIF(SUM(x.ORDER_QTY), 0), 1) AS cancelReturnRt
          FROM PRD_SKU_SALES_DAILY_STAT x
          JOIN PRD_SKU sk ON sk.SKU_ID = x.SKU_ID
          JOIN PRD_STYLE_COLOR sc ON sc.STYLE_COLOR_ID = x.STYLE_COLOR_ID
          JOIN PRD_STYLE st ON st.STYLE_ID = x.STYLE_ID
         WHERE x.SALES_DT BETWEEN #{fromDt} AND #{toDt}
         GROUP BY x.SKU_ID, x.STYLE_ID, st.STYLE_NM, sc.COLOR_DISPLAY_NM, sk.SIZE_CD
        HAVING cancelReturnQty &gt; 0 <if test="byRate">AND SUM(x.ORDER_QTY) &gt;= #{minQty}</if>
         ORDER BY <choose><when test="byRate">cancelReturnRt DESC, cancelReturnQty DESC</when><otherwise>cancelReturnQty DESC, cancelReturnRt DESC</otherwise></choose>
         LIMIT 5
    </select>

    

    
    <select id="funnel" resultType="java.util.LinkedHashMap">
        SELECT COUNT(*) AS orderCreatedCnt, SUM(o.PAYMENT_COMPLETED_AT IS NOT NULL AND o.PAYMENT_COMPLETED_AT &lt; #{to}) AS paidCnt
          FROM ORD_ORDER o
         WHERE o.ORDERED_AT &gt;= #{from} AND o.ORDERED_AT &lt; #{to} AND <include refid="notTest" />
    </select>

    <select id="payMinutes" resultType="long">
        SELECT TIMESTAMPDIFF(SECOND, o.ORDERED_AT, o.PAYMENT_COMPLETED_AT)
          FROM ORD_ORDER o
         WHERE o.ORDERED_AT &gt;= #{from} AND o.ORDERED_AT &lt; #{to} AND o.PAYMENT_COMPLETED_AT IS NOT NULL
           AND o.PAYMENT_COMPLETED_AT &lt; #{to}
         ORDER BY 1
    </select>

    
    </mapper>
        """;
    private String before(String id, Map<String,Object> p) {
        var c=new Configuration();
        new XMLMapperBuilder(new ByteArrayInputStream(BEFORE.getBytes(StandardCharsets.UTF_8)),c,"before100.xml",c.getSqlFragments()).parse();
        return c.getMappedStatement("before100."+id).getBoundSql(p).getSql();
    }
    private static final LocalDateTime FROM=LocalDateTime.of(2026,12,27,0,0), TO=FROM.plusHours(14);
    private static final Map<String,Object> PERIOD=Map.of("from",FROM,"to",TO);
    private static long n(Map<String,Object> r,String k){return r.get(k)==null?0:((Number)r.get(k)).longValue();}
    @Test void memberPopulationAndLoginMatchOldStatusAndGradeTotals() throws Exception {
        String fixture="""
            WITH MBR_MEMBER AS (
              SELECT 1 MEMBER_ID,1 GRADE_ID,'ACTIVE' MEMBER_STATUS_CD,'N' TEST_ACCOUNT_YN,'Y' MANUAL_GRADE_YN
              UNION ALL SELECT 2,2,'DORMANT','N','N'
              UNION ALL SELECT 3,1,'WITHDRAWAL_PENDING','N','Y'
              UNION ALL SELECT 4,NULL,'SUSPENDED','N','Y'
              UNION ALL SELECT 5,1,'WITHDRAWN','N','Y'
              UNION ALL SELECT 6,1,'ACTIVE','Y','Y'
            ), MBR_GRADE AS (SELECT 1 GRADE_ID,'G' GRADE_CD UNION ALL SELECT 2,'G'),
            MBR_MEMBER_DETAIL AS (SELECT 1 MEMBER_ID,CAST('2026-12-27 00:00:00' AS DATETIME) LAST_LOGIN_AT
              UNION ALL SELECT 5,'2026-12-27 13:59:59' UNION ALL SELECT 6,'2026-12-27 13:00:00'
              UNION ALL SELECT 2,'2026-12-27 14:00:00')
            """;
        var original=jdbc.queryForMap(fixture+before("memberCounts",PERIOD),FROM,TO);
        var population=jdbc.queryForList(fixture+DashboardReadReuseTest.sql("memberPopulation",Map.of()));
        for(String k:List.of("totalCnt","withdrawalPendingCnt","dormantCnt"))
            assertThat(population.stream().mapToLong(r->n(r,k)).sum()).isEqualTo(n(original,k));
        assertThat(jdbc.queryForObject(fixture+DashboardReadReuseTest.sql("memberLoginCount",PERIOD),Long.class,FROM,TO)).isEqualTo(n(original,"loginCnt"));
        var manual=jdbc.queryForList(fixture+before("manualGrades",Map.of()));
        assertThat(population.stream().filter(r->r.get("gradeCd")!=null).mapToLong(r->n(r,"manualCnt")).sum())
                .isEqualTo(manual.stream().mapToLong(r->n(r,"cnt")).sum());
    }
    @Test void medianUsesUpperMiddleAndPreservesDifferentTestOrderPopulation() throws Exception {
        for(int count:List.of(0,1,2,3,4)) {
            StringBuilder orders=new StringBuilder("WITH ORD_ORDER AS (SELECT 0 ORDER_ID,CAST('2026-12-26 23:59:59' AS DATETIME) ORDERED_AT,CAST(NULL AS DATETIME) PAYMENT_COMPLETED_AT");
            for(int i=1;i<=count;i++) orders.append(" UNION ALL SELECT ").append(i).append(",'2026-12-27 00:00:00','2026-12-27 00:00:").append(String.format("%02d",i*10)).append("'");
            orders.append(" UNION ALL SELECT 99,'2026-12-27 14:00:00','2026-12-27 14:00:00' UNION ALL SELECT 98,'2026-12-27 13:00:00','2026-12-27 14:00:00'), ORD_MEMBER_ORDER_DETAIL AS (SELECT 1 ORDER_ID,'Y' ORDER_TEST_ACCOUNT_YN) ");
            String fixture=orders.toString();
            var counts=jdbc.queryForMap(fixture+before("funnel",PERIOD),TO,FROM,TO);
            var seconds=jdbc.queryForList(fixture+before("payMinutes",PERIOD),Long.class,FROM,TO,TO);
            String merged=DashboardReadReuseTest.sql("funnelWithMedian",PERIOD);
            var actual=jdbc.queryForMap(fixture.stripTrailing()+", "+merged.replaceFirst("WITH ",""),FROM,TO,TO,TO);
            assertThat(n(actual,"orderCreatedCnt")).isEqualTo(n(counts,"orderCreatedCnt"));
            assertThat(n(actual,"paidCnt")).isEqualTo(n(counts,"paidCnt"));
            assertThat(actual.get("medianPaySeconds")).isEqualTo(seconds.isEmpty()?null:seconds.get(seconds.size()/2));
        }
    }
    @Test void bothSkuRankingsMatchOldQueriesIncludingNullRate() throws Exception {
        String fixture="""
            WITH PRD_SKU_SALES_DAILY_STAT AS (
              SELECT 1 SKU_ID,1 STYLE_ID,1 STYLE_COLOR_ID,CAST('2026-12-26' AS DATE) SALES_DT,1 ORDER_QTY,1 CANCELED_QTY,0 RETURNED_QTY
              UNION ALL SELECT 2,2,2,'2026-12-26',100,9,0 UNION ALL SELECT 3,3,3,'2026-12-26',6,5,0
              UNION ALL SELECT 4,4,4,'2026-12-26',0,10,0 UNION ALL SELECT 5,5,5,'2026-12-26',10,3,0
              UNION ALL SELECT 6,6,6,'2026-12-26',5,4,0 UNION ALL SELECT 7,7,7,'2026-12-26',4,2,0
            ), PRD_SKU AS (SELECT 1 SKU_ID,'S' SIZE_CD UNION ALL SELECT 2,'S' UNION ALL SELECT 3,'S' UNION ALL SELECT 4,'S' UNION ALL SELECT 5,'S' UNION ALL SELECT 6,'S' UNION ALL SELECT 7,'S'),
            PRD_STYLE_COLOR AS (SELECT 1 STYLE_COLOR_ID,'C' COLOR_DISPLAY_NM UNION ALL SELECT 2,'C' UNION ALL SELECT 3,'C' UNION ALL SELECT 4,'C' UNION ALL SELECT 5,'C' UNION ALL SELECT 6,'C' UNION ALL SELECT 7,'C'),
            PRD_STYLE AS (SELECT 1 STYLE_ID,'A' STYLE_NM UNION ALL SELECT 2,'B' UNION ALL SELECT 3,'C' UNION ALL SELECT 4,'D' UNION ALL SELECT 5,'E' UNION ALL SELECT 6,'F' UNION ALL SELECT 7,'G'),
            """;
        var p=new HashMap<String,Object>();p.put("fromDt",FROM.toLocalDate().minusDays(7));p.put("toDt",FROM.toLocalDate().minusDays(1));p.put("minQty",5);
        String merged=DashboardReadReuseTest.sql("cancelReturnRanks",p);
        var all=jdbc.queryForList(fixture+merged.replaceFirst("WITH ",""),p.get("fromDt"),p.get("toDt"),5);
        for(boolean rate:List.of(false,true)) {
            p.put("byRate",rate);
            var original=jdbc.queryForList(fixture.substring(0,fixture.lastIndexOf(','))+" "+before("cancelReturnSkus",p),
                    rate?new Object[]{p.get("fromDt"),p.get("toDt"),5}:new Object[]{p.get("fromDt"),p.get("toDt")});
            var actual=all.stream().filter(r->(rate?"RATE":"QTY").equals(r.get("rankKind"))).map(r->{Map<String,Object> copy=new LinkedHashMap<>(r);copy.remove("rankKind");return copy;}).toList();
            assertThat(actual).containsExactlyInAnyOrderElementsOf(original);
        }
    }
}
