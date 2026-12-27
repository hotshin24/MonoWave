package com.shop.closing;

import com.shop.settlement.InventoryClosingStatus;
import org.springframework.stereotype.Component;

import java.time.YearMonth;
import java.util.Set;

/**
 * 정산이 달을 마감하기 전에 묻는 같은 달의 재고 월 마감 (정산). 마감과 결산 확정만 끝난 것이다.
 * 마감 수정으로 다시 연 달은 원장이 더 들어올 수 있어 끝난 것으로 보지 않는다. 달의 행이 없으면 아직 마감하지 않은 것이다.
 */
@Component
class ClosedInventoryMonths implements InventoryClosingStatus {

    private static final Set<String> CLOSED = Set.of("CLOSED", "FINALIZED");

    private final ClosingMapper mapper;

    ClosedInventoryMonths(ClosingMapper mapper) { this.mapper = mapper; }

    @Override
    public boolean closed(YearMonth month) {
        String status = mapper.findStatus(ClosingLedgerGuard.YM.format(month));
        return status != null && CLOSED.contains(status);
    }
}
