package com.shop.admin.home;

import com.shop.admin.query.AdminPaymentQueryService;
import com.shop.admin.query.AdminQueryService;
import com.shop.admin.query.AdminStockMoveQueryService;
import com.shop.admin.service.AdminAuthorization;
import com.shop.ai.agent.OperationsTools;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiTool;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 할 일을 급한 칸부터 읽고, 시간이 모자라면 읽은 것만 주고 읽지 못한 칸의 이름을 말한다 */
class HomeTodoWithinTest {

    private final AtomicLong now = new AtomicLong();
    private final AdminHomeMapper mapper = mock(AdminHomeMapper.class);
    private final AdminQueryService queries = mock(AdminQueryService.class);
    private final AdminPaymentQueryService payments = mock(AdminPaymentQueryService.class);
    private final AdminHomeService home;

    HomeTodoWithinTest() {
        AdminAuthorization auth = mock(AdminAuthorization.class);
        when(auth.permissions(7)).thenReturn(List.of("ORD_ORDER:READ", "PAY_PAYMENT:READ"));
        home = new AdminHomeService(mapper, auth, queries, payments, null, null, null, null, mock(com.shop.claim.service.ReturnListService.class), mock(AdminStockMoveQueryService.class), Clock.systemDefaultZone());
        home.nanos = now::get;
    }

    /** 칸 하나를 읽을 때마다 1초가 흐른다 */
    @BeforeEach
    void slow() {
        when(mapper.countSupplyOverdue(any())).thenAnswer(i -> second(3L));
        when(mapper.countRefundsDue(any())).thenAnswer(i -> second(0L));
        when(payments.exceptions(anyBoolean())).thenAnswer(i -> second(Map.of("payments", List.of(1, 2), "cancels", List.of(3))));
    }

    private <T> T second(T v) {
        now.addAndGet(Duration.ofSeconds(1).toNanos());
        return v;
    }

    private AiTool.Rows ask() {
        AiTool tool = new OperationsTools(home, null, null, null, null, null).all().getFirst();
        assertThat(tool.name()).isEqualTo("today_todo");
        AiTool.Rows r = tool.query().run(new AiTool.Call(new AiSubject.Admin(7, 1), Map.of(), null, null));
        assertThat(tool.fields()).containsAll(r.summary().keySet());
        return r;
    }

    @Test
    @DisplayName("2.5초가 지나면 급한 세 칸만 읽고, 나머지는 세지 않고 이름으로 말한다")
    void readsUrgentFirstAndNamesTheRest() {
        AiTool.Rows r = ask();
        assertThat(r.rows()).extracting(x -> x.get("code")).containsExactly("공급 기한 지남", "결제 예외 미처리", "환불 기한이 오늘이거나 지남");
        assertThat(r.rows()).extracting(x -> x.get("count")).containsExactly(3L, 3L, 0L);
        assertThat(r.summary().get("unread")).isEqualTo("반품 도착 대기, 결제 대기, 배송 중, 부족 도착 확정");
        assertThat(r.conditions().get("note").toString()).contains("0건이라는 뜻이 아니다");
        verifyNoInteractions(queries);
    }

    @Test
    @DisplayName("시간이 넉넉하면 화면의 할 일과 같은 칸을 모두 읽고 읽지 못한 것이 없다")
    void readsAll() {
        AdminHomeService.TodoPart part = home.todoWithin(7, List.of("REFUND_DUE", "없는 칸"), Duration.ofMinutes(1), Duration.ofSeconds(1));
        assertThat(part.unread()).isEmpty();
        assertThat(part.counts()).isEqualTo(home.todo(7).counts());
        assertThat(part.counts().keySet()).first().isEqualTo("REFUND_DUE");
        assertThat(home.todo(7).counts().keySet()).containsExactly("PAYMENT_PENDING", "SUPPLY_OVERDUE", "ORDER_SHIPPED", "RETURN_WAITING", "TRANSFER_SHORTAGE", "REFUND_DUE", "PAYMENT_EXCEPTION");
    }

    @Test
    @DisplayName("한 칸도 읽지 못했으면 할 일이 없다고 하지 않고 실패다")
    void nothingRead() {
        home.nanos = () -> now.getAndAdd(Duration.ofSeconds(9).toNanos());
        assertThatThrownBy(this::ask).isInstanceOf(IllegalStateException.class);
        verify(mapper, org.mockito.Mockito.never()).countSupplyOverdue(any());
    }
}
