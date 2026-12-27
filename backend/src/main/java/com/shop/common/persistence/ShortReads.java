package com.shop.common.persistence;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.ConnectionHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.SQLException;
import java.time.Duration;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 트랜잭션 하나에서 조회를 여럿 할 때, 느린 조회 하나만 끊고 나머지는 이어 읽는다.
 * 끊는 일은 MySQL이 한다(max_execution_time). 드라이버의 제한 시간은 끊을 때 연결을 하나 더 열어야 해서, 연결이 다 찼으면 끊지 못한다.
 * 끊긴 조회가 서비스의 @Transactional을 지나며 남긴 되돌림 표시는 지운다: 읽기만 한 트랜잭션이라 되돌릴 것이 없다. 그래서 읽기에만 쓴다.
 * 저장점은 쓸 수 없다. 읽기 전용 연결에서는 드라이버가 저장점을 거절한다
 */
@Component
public class ShortReads {

    /** ER_QUERY_TIMEOUT: max_execution_time을 넘김 */
    private static final int TOO_SLOW = 3024;

    private final JdbcTemplate jdbc;

    public ShortReads(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    /** 조회 하나를 읽는다. 제한을 넘기면 null */
    public interface Reader { <T> T read(Supplier<T> query); }

    /**
     * body 안의 SELECT는 저마다 limit까지만 돈다. 끝나면 연결의 제한을 원래대로 돌린다. 트랜잭션 안에서 부른다
     */
    @org.springframework.transaction.annotation.Transactional(readOnly = true, propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public <R> R within(Duration limit, Function<Reader, R> body) {
        if (!TransactionSynchronizationManager.isCurrentTransactionReadOnly()) throw new IllegalTransactionStateException("읽기 전용 트랜잭션에서만 쓴다");
        jdbc.execute("SET SESSION max_execution_time = " + Math.max(1, limit.toMillis()));
        try {
            return body.apply(new Reader() {
                @Override
                public <T> T read(Supplier<T> query) { return one(query); }
            });
        } finally {
            jdbc.execute("SET SESSION max_execution_time = DEFAULT");
        }
    }

    private <T> T one(Supplier<T> query) {
        ConnectionHolder tx = (ConnectionHolder) TransactionSynchronizationManager.getResource(jdbc.getDataSource());
        boolean before = tx.isRollbackOnly();
        try {
            return query.get();
        } catch (DataAccessException e) {
            if (!(e.getMostSpecificCause() instanceof SQLException sql) || sql.getErrorCode() != TOO_SLOW) throw e;   // 느린 것이 아닌 잘못은 숨기지 않는다
            if (!before) tx.resetRollbackOnly();
            return null;
        }
    }
}
