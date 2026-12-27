package com.shop.common.persistence;

import com.shop.TestcontainersConfiguration;
import com.shop.admin.home.AdminHomeMapper;
import com.shop.admin.home.AdminHomeService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

/** 느린 조회 하나만 끊고 나머지는 읽는다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class ShortReadsDbTest {

    /** 스스로는 끝나지 않는 조회 */
    static final String ENDLESS = "SELECT COUNT(*) FROM SYS_CODE a, SYS_CODE b, SYS_CODE c, SYS_CODE d WHERE a.CODE_ID + b.CODE_ID + c.CODE_ID + d.CODE_ID = 7";

    @Autowired ShortReads reads;
    @Autowired AdminHomeService home;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager tm;
    @MockitoSpyBean AdminHomeMapper mapper;

    private TransactionTemplate outer() {
        TransactionTemplate t = new TransactionTemplate(tm);
        t.setReadOnly(true);
        t.setTimeout(5);   // AI 도구의 조회 제한과 같다
        return t;
    }

    /** 서비스의 @Transactional처럼 안쪽에서 같은 트랜잭션에 끼어 실패한다. 그 표시를 지우지 않으면 바깥 커밋이 실패한다 */
    private Long endlessInside() { return new TransactionTemplate(tm).execute(s -> jdbc.queryForObject(ENDLESS, Long.class)); }

    @Test
    @DisplayName("끊긴 조회는 null이고 다음 조회와 바깥 커밋은 그대로 된다. 끝나면 연결의 제한이 원래대로다")
    void cutsOnlyTheSlowOne() {
        List<Object> got = outer().execute(s -> {
            List<Object> l = reads.within(Duration.ofMillis(300), r -> java.util.Arrays.asList(r.read((Supplier<Long>) this::endlessInside), r.read(() -> jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_USER", Long.class))));
            assertThat(jdbc.queryForObject("SELECT @@SESSION.max_execution_time", Long.class)).isEqualTo(jdbc.queryForObject("SELECT @@GLOBAL.max_execution_time", Long.class));
            return l;
        });
        assertThat(got.get(0)).isNull();
        assertThat((Long) got.get(1)).isPositive();
    }

    @Test
    @DisplayName("느린 것이 아닌 잘못은 그대로 던지고, 그때도 연결의 제한은 원래대로다. 트랜잭션 밖에서는 부를 수 없다")
    void otherErrorsAreNotHidden() {
        outer().execute(s -> {
            assertThatThrownBy(() -> reads.within(Duration.ofSeconds(1), r -> r.read(() -> jdbc.queryForObject("SELECT NO_SUCH_COLUMN FROM SYS_ADMIN_USER", Long.class)))).isInstanceOf(DataAccessException.class);
            assertThat(jdbc.queryForObject("SELECT @@SESSION.max_execution_time", Long.class)).isEqualTo(jdbc.queryForObject("SELECT @@GLOBAL.max_execution_time", Long.class));
            s.setRollbackOnly();
            return null;
        });
        assertThatThrownBy(() -> reads.within(Duration.ofSeconds(1), r -> 1)).isInstanceOf(IllegalTransactionStateException.class);
        // 쓰는 트랜잭션에서는 되돌림 표시를 지우면 안 된다
        assertThatThrownBy(() -> new TransactionTemplate(tm).execute(s -> reads.within(Duration.ofSeconds(1), r -> 1))).isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    @DisplayName("오늘 할 일: 공급 기한 조회가 끝나지 않아도 5초 제한 안에 나머지 칸을 모두 주고, 그 칸만 읽지 못했다고 한다")
    void todoSurvivesOneEndlessCount() {
        var normal = home.todo(1).counts();
        doAnswer(i -> endlessInside()).when(mapper).countSupplyOverdue(any());
        long from = System.nanoTime();
        var part = outer().execute(s -> home.todoWithin(1, List.of("SUPPLY_OVERDUE", "REFUND_DUE"), Duration.ofSeconds(4), Duration.ofMillis(500)));
        assertThat(Duration.ofNanos(System.nanoTime() - from)).isLessThan(Duration.ofSeconds(5));
        assertThat(part.unread()).containsExactly("SUPPLY_OVERDUE");
        normal.remove("SUPPLY_OVERDUE");
        assertThat(part.counts()).isEqualTo(normal);
    }
}
