package com.shop.warehouse.service;

import com.shop.sourcing.service.SourcingCheckRules;
import com.shop.warehouse.mapper.ShelfMapper;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 선반 창고 매일 검증 규칙. 발주·입고 매일 검증이 함께 돌린다. 고치지 않고 알리기만 한다.
 * SHELF_STOCK_SUM 선반 합계 = 창고 현재고(켠 창고) / SHELF_MOVEMENT_SUM 이동 기록의 들어옴 − 나감 = 선반 수량 /
 * SHELF_COUNTING_OVERDUE 하루를 넘긴 세는 중 표시, SHELF_COUNTING_CLOSED 끝난 실사의 표시가 남음 / SHELF_BOOK_MISSING 전환이 아닌데 장부 수량이 없음
 */
@Component
public class ShelfCheckRules implements SourcingCheckRules {

    private final ShelfMapper mapper;
    private final Clock clock;

    public ShelfCheckRules(ShelfMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    @Override
    public List<String> rules() { return List.of("SHELF_STOCK_SUM", "SHELF_MOVEMENT_SUM", "SHELF_COUNTING_OVERDUE", "SHELF_COUNTING_CLOSED", "SHELF_BOOK_MISSING"); }

    @Override
    public long count(String rule) { return mapper.countCheck(rule, before()); }

    @Override
    public List<String> sample(String rule, int limit) { return mapper.check(rule, limit, before()); }

    private LocalDateTime before() { return LocalDateTime.now(clock).minusDays(1); }
}
