package com.shop.payment.pg;

import com.shop.payment.domain.PaymentView;
import com.shop.payment.mapper.PaymentMapper;
import org.junit.jupiter.api.Test;
import java.time.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class FakePgMethodTest {
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-27T00:00:00Z"), ZoneOffset.UTC);
    @Test void easyPayUsesStartedProviderAndKeepsItsInquiryResult() {
        var mapper = mock(PaymentMapper.class);
        var view = new PaymentView(); view.paymentMethodCd="EASY_PAY"; view.easyPayProviderCd="NAVER_PAY";
        when(mapper.findView("PAY-1")).thenReturn(view);
        var client = new FakePgClient(clock, mapper);
        var answer = client.confirm("TOSS_PAYMENTS", "fake-1", "PAY-1", 1000);
        assertThat(answer.method()).isEqualTo("간편결제");
        assertThat(answer.easyPay().provider()).isEqualTo("네이버페이");
        assertThat(answer.easyPay().amount()+answer.card().amount()).isEqualTo(1000);
        assertThat(client.inquire("TOSS_PAYMENTS", "fake-1", "PAY-1")).isEqualTo(answer);
        client.prepare("prepared", r -> FakePgClient.cardApproval(r, OffsetDateTime.now(clock)));
        assertThat(client.confirm("TOSS_PAYMENTS", "prepared", "PAY-1", 1000).easyPay()).isNull();
    }
    @Test void standaloneCardDefaultIsPreserved() {
        assertThat(new FakePgClient(clock).confirm("TOSS_PAYMENTS", "card", "PAY-2", 1000).method()).isEqualTo("카드");
    }
}
