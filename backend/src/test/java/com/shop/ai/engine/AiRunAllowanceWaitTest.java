package com.shop.ai.engine;

import com.shop.ai.engine.AiRunAllowance.Caps;
import com.shop.ai.engine.AiRunAllowance.ExhaustedException;
import com.shop.ai.engine.AiRunAllowance.Hold;
import com.shop.ai.engine.AiRunAllowance.Keep;
import com.shop.ai.model.AiModelClient.Usage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 함께 묻는 갈래가 서로의 최대치 때문에 떨어지지 않고 기다린다. 상한은 넘지 않는다  */
@Timeout(30)
class AiRunAllowanceWaitTest {

    private static final AiRunAllowance.Prices PRICES = new AiRunAllowance.Prices(new BigDecimal("0.10"), new BigDecimal("0.50"), new BigDecimal("0.01"), new BigDecimal("0.125"));
    private final ExecutorService pool = Executors.newCachedThreadPool();

    @AfterEach void stop() { pool.shutdownNow(); }

    private static AiRunAllowance allowance() {
        Caps full = new Caps(12, 12, 100_000, 8_000, 60_000, 1_200, BigDecimal.ZERO, PRICES);
        AiRunAllowance a = new AiRunAllowance(new Caps(12, 12, 100_000, 8_000, 60_000, 1_200, full.fullCost(), PRICES));
        a.deadline(Duration.ofSeconds(20));
        return a;
    }

    private static void stillWaiting(Future<?> f) { assertThatThrownBy(() -> f.get(400, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class); }

    @Test
    @DisplayName("떠 있는 호출의 최대치 때문에만 모자라면 정산될 때까지 기다렸다가 부른다")
    void waitsForSettlement() throws Exception {
        AiRunAllowance a = allowance();
        Hold first = a.reserveModel(60_000);
        Future<Hold> second = pool.submit(() -> a.reserveModel(50_000));
        stillWaiting(second);
        first.settle(new Usage(20_000, 300, 0, 0));
        assertThat(second.get(5, TimeUnit.SECONDS).maxOutputTokens()).isEqualTo(1_200);
        assertThat(a.inputTokens()).isEqualTo(70_000);
        assertThat(a.modelCalls()).isEqualTo(2);
    }

    @Test
    @DisplayName("정산해도 모자라거나 끊겨서 최대치가 남으면 지금처럼 떨어진다. 떠 있는 것을 빼도 안 되면 기다리지 않는다")
    void failsWhenItCannotFit() throws Exception {
        AiRunAllowance a = allowance();
        Hold first = a.reserveModel(60_000);
        Future<Hold> second = pool.submit(() -> a.reserveModel(50_000));
        stillWaiting(second);
        first.settle(new Usage(59_000, 300, 0, 0));
        assertThatThrownBy(() -> second.get(5, TimeUnit.SECONDS)).hasCauseInstanceOf(ExhaustedException.class).hasMessageContaining("TOKEN_LIMIT");

        AiRunAllowance b = allowance();
        b.reserveModel(50_000).settle(new Usage(50_000, 300, 0, 0));
        Hold flying = b.reserveModel(10_000);
        long t = System.nanoTime();
        assertThatThrownBy(() -> b.reserveModel(55_000)).isInstanceOf(ExhaustedException.class).hasMessage("TOKEN_LIMIT");
        assertThat(Duration.ofNanos(System.nanoTime() - t)).isLessThan(Duration.ofMillis(150));
        flying.settle(new Usage(1, 1, 0, 0));
    }

    @Test
    @DisplayName("기다리는 동안 취소하거나, 실행이 끝나거나, 답을 더 기다리지 않게 되면 바로 그만둔다")
    void stopsWaiting() throws Exception {
        AiRunAllowance a = allowance();
        a.reserveModel(60_000);
        AtomicBoolean canceled = new AtomicBoolean();
        Future<Hold> one = pool.submit(() -> a.reserveModel(50_000, canceled::get));
        stillWaiting(one);
        canceled.set(true);
        assertThatThrownBy(() -> one.get(2, TimeUnit.SECONDS)).hasCauseInstanceOf(AiRunLoop.StoppedException.class);
        Future<Hold> two = pool.submit(() -> a.reserveModel(50_000));
        stillWaiting(two);
        a.close();
        assertThatThrownBy(() -> two.get(2, TimeUnit.SECONDS)).hasCauseInstanceOf(AiRunLoop.StoppedException.class);

        AiRunAllowance b = allowance();
        Hold lost = b.reserveModel(60_000);
        Future<Hold> three = pool.submit(() -> b.reserveModel(50_000));
        stillWaiting(three);
        BigDecimal before = b.spent();
        lost.land();
        assertThatThrownBy(() -> three.get(2, TimeUnit.SECONDS)).hasCauseInstanceOf(ExhaustedException.class);
        assertThat(b.spent()).as("사용량을 모르는 호출의 최대 비용은 그대로 남는다").isEqualByComparingTo(before);
    }

    @Test
    @DisplayName("마감까지 답이 오지 않으면 시간 초과로 끝난다")
    void deadline() {
        AiRunAllowance a = new AiRunAllowance(new Caps(12, 12, 100_000, 8_000, 60_000, 1_200, new BigDecimal("0.0165"), PRICES));
        a.deadline(Duration.ofMillis(700));
        a.reserveModel(60_000);
        assertThatThrownBy(() -> a.reserveModel(50_000)).isInstanceOf(ExhaustedException.class).hasMessage("TIMEOUT");
    }

    @Test
    @DisplayName("갈래 넷이 함께 두 번씩 물어도 모두 부르고, 어느 순간에도 남겨 둔 몫과 비용 상한을 넘지 않는다")
    void fourAtOnce() throws Exception {
        for (int round = 0; round < 20; round++) {
            AiRunAllowance a = allowance();
            Keep keep = new Keep(2, 20_000, 2_400);   // 갈래의 몫은 8만. 셋이 정산된 뒤 마지막 하나: 4 × 4,333 + 3 × 10,000 + 30,000 = 77,332
            List<Future<Integer>> all = new ArrayList<>();
            for (int k = 0; k < 4; k++) {
                AiRunAllowance mine = a.share(2, keep);
                all.add(pool.submit(() -> {
                    int calls = 0;
                    for (int upper : new int[]{13_000, 30_000}) {
                        Hold h = mine.reserveModel(upper);
                        assertThat(a.inputTokens()).isLessThanOrEqualTo(80_000);
                        assertThat(a.spent()).isLessThanOrEqualTo(new BigDecimal("0.0165"));
                        Thread.sleep(5);
                        h.settle(new Usage(upper / 3, 200, 0, 0));
                        calls++;
                    }
                    return calls;
                }));
            }
            for (Future<Integer> f : all) assertThat(f.get(10, TimeUnit.SECONDS)).isEqualTo(2);
            assertThat(a.modelCalls()).isEqualTo(8);
            assertThat(a.inputTokens()).isEqualTo(4 * (13_000 / 3) + 4 * 10_000);
        }
    }
}
