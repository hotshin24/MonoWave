package com.shop.notification.vendor;

import com.shop.notification.vendor.NotificationVendorClient.Request;
import com.shop.notification.vendor.NotificationVendorClient.Result;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FakeNotificationVendorClientTest {

    private static Request request(String key) { return new Request(5, key, "ALIMTALK", "01000000001", "T", "제목", "글", Map.of()); }

    @Test
    @DisplayName("서버를 다시 켠 뒤에도 앞서 접수한 번호의 결과를 도달로 답한다")
    void answersForEarlierRun() throws InterruptedException {
        String no = new FakeNotificationVendorClient(Clock.systemUTC()).send(request("1")).vendorRequestNo();
        Thread.sleep(5);   // 실행 구분은 켠 때의 밀리초
        Result r = new FakeNotificationVendorClient(Clock.systemUTC()).inquire(5, no);
        assertThat(r).isNotNull();
        assertThat(r.delivered()).isTrue();
    }

    @Test
    @DisplayName("이 업체가 만들지 않은 번호와, 지금 실행이 접수하지 않은 번호는 모른다고 답한다")
    void unknownNumbersStayUnknown() {
        FakeNotificationVendorClient v = new FakeNotificationVendorClient(Clock.systemUTC());
        String mine = v.send(request("1")).vendorRequestNo();
        assertThat(v.inquire(5, mine.substring(0, mine.length() - 10) + "9999999999")).isNull();
        assertThat(v.inquire(5, "KKO-20261201-0001")).isNull();
        assertThat(v.inquire(5, "FAKE1")).isNull();
    }

    @Test
    @DisplayName("미리 정한 결과(실패, 아직 없음)는 그대로 지켜진다")
    void preparedResultsWin() {
        FakeNotificationVendorClient v = new FakeNotificationVendorClient(Clock.systemUTC());
        String no = v.send(request("1")).vendorRequestNo();
        v.prepareResultPending("01000000001", "ALIMTALK");
        v.prepareResultFailure("01000000001", "ALIMTALK", "CHANNEL_UNAVAILABLE");
        assertThat(v.inquire(5, no)).isNull();
        assertThat(v.inquire(5, no).delivered()).isFalse();
        assertThat(v.inquire(5, no).delivered()).isTrue();
    }
}
