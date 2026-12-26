package com.shop.inventory;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.inventory.domain.StockExceptionView;
import com.shop.inventory.mapper.ReconMapper;
import com.shop.inventory.mapper.StocktakeMapper;
import com.shop.inventory.service.StockExceptionService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.quality.Strictness;
import org.mockito.junit.jupiter.MockitoSettings;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.locks.ReentrantLock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** DB 교착 자체가 아니라, 새 결품이 현재고를 잡은 순간 닫기가 요청하는 첫 잠금을 고정한다. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class StockExceptionLockOrderTest {
    @Mock ReconMapper recon;
    @Mock StocktakeMapper locks;
    @Mock Clock clock;
    @InjectMocks StockExceptionService service;

    @Test
    void closeWaitsForStockBeforeTouchingException() throws Exception {
        StockExceptionView row = new StockExceptionView();
        row.stockExceptionId = 84L;
        row.stockId = 1L;
        row.stockExceptionTypeCd = "FIELD_DISCOVERY";
        row.stockExceptionStatusCd = "CHECKING";
        when(recon.findException(84L)).thenReturn(row);
        when(locks.lockException(84L)).thenReturn(row);
        when(recon.sumPickShortage(84L)).thenReturn(-1);
        when(clock.instant()).thenReturn(Instant.EPOCH);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        BlockingQueue<String> hook = new LinkedBlockingQueue<>();
        ReentrantLock stock = new ReentrantLock();
        when(locks.lockStock(1L)).thenAnswer(call -> {
            hook.add("STOCK");
            stock.lockInterruptibly();
            return null;
        });
        when(recon.closeException(any())).thenAnswer(call -> {
            hook.add("EXCEPTION_UPDATE");
            assertThat(stock.isHeldByCurrentThread()).isTrue();
            verify(locks).lockException(84L);
            return 1;
        });
        ExecutorService executor = Executors.newSingleThreadExecutor();
        // 새 결품이 현재고를 잡고 예외를 찾기 직전인 순간을 훅으로 고정한다.
        stock.lock();
        Future<?> close = executor.submit(() -> {
            try {
                ActorContext.callAs(Actor.admin(21), () -> service.closePickShortage(84L, List.of("A-01"), "없음", 0));
            } finally {
                if (stock.isHeldByCurrentThread()) stock.unlock();
            }
        });
        try {
            // 수정 전은 현재고를 건너뛰고 EXCEPTION_UPDATE에 도달하므로 반드시 실패한다.
            assertThat(hook.poll(5, TimeUnit.SECONDS)).isEqualTo("STOCK");
            assertThat(close.isDone()).isFalse();
            verify(recon, never()).closeException(any());
        } finally {
            stock.unlock();
            try {
                close.get(5, TimeUnit.SECONDS);
            } finally {
                executor.shutdownNow();
            }
        }
        assertThat(hook.poll()).isEqualTo("EXCEPTION_UPDATE");
    }
}
