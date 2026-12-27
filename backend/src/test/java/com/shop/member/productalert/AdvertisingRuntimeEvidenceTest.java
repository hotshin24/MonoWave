package com.shop.member.productalert;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AdvertisingRuntimeEvidenceTest {
     
    @Test void onlyTheContainerAddressAndDatabaseAreExtracted() {
        assertThat(AdvertisingRuntimeEvidence.target("jdbc:mysql://127.0.0.1:49199/shop?characterEncoding=UTF-8&connectionTimeZone=Asia/Seoul"))
                .isEqualTo(new AdvertisingRuntimeEvidence.Target("127.0.0.1", 49199, "shop"));
        assertThat(AdvertisingRuntimeEvidence.target("jdbc:mysql://127.0.0.1:49199/shop?useSSL=false&allowPublicKeyRetrieval=true").database()).isEqualTo("shop");
        for (String url : new String[]{"jdbc:mysql://user:placeholder@127.0.0.1:49199/shop", "jdbc:mysql://127.0.0.1:49199/shop?socketFactory=other",
                "jdbc:mysql://127.0.0.1:49199/shop?password=placeholder", "jdbc:mysql://127.0.0.1:49199/shop#other", "not-a-jdbc-url"})
            assertThatThrownBy(() -> AdvertisingRuntimeEvidence.target(url)).isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("JDBC 대상 형식 불일치; URL·인증정보 비기록");
        assertThat(AdvertisingRuntimeEvidence.target("jdbc:mysql://127.0.0.1:49199/shop_full").database()).isNotEqualTo("shop");
    }

     
    @Test void realVendorSettingNamesAreRejectedWithoutValues() {
        for (String name : new String[]{"SHOP_NOTIFICATION_API_KEY", "spring.mail.host", "SMTP_PASSWORD", "SMS_ENDPOINT",
                "SENDGRID_API_KEY", "TWILIO_AUTH_TOKEN", "AWS_ACCESS_KEY_ID", "AWS_WEB_IDENTITY_TOKEN_FILE", "GOOGLE_APPLICATION_CREDENTIALS"})
            assertThat(AdvertisingRuntimeEvidence.realVendorSetting(name)).as(name).isTrue();
        for (String name : new String[]{"GITHUB_RUN_ID", "SHOP_NOTIFICATION_VENDOR_CLIENT", "SHOP_NOTIFICATION_EMAIL_VENDOR_CD", "shop.notification.page-size"})
            assertThat(AdvertisingRuntimeEvidence.realVendorSetting(name)).as(name).isFalse();
    }

     
    @Test void theTableRecordsSuccessAndFailureAndFailureThrows() {
        var bytes = new ByteArrayOutputStream();
        try (var captured = new PrintStream(bytes, true, StandardCharsets.UTF_8)) {
            AdvertisingRuntimeEvidence.require(captured, "synthetic", "업체호출0", true, "actual=0");
            assertThatThrownBy(() -> AdvertisingRuntimeEvidence.require(captured, "synthetic", "업체호출0", false, "actual=1"))
                    .isInstanceOf(AssertionError.class);
        }
        assertThat(bytes.toString(StandardCharsets.UTF_8).lines().toList()).containsExactly(
                "C34-064\tsynthetic\t업체호출0\t성공\tactual=0", "C34-064\tsynthetic\t업체호출0\t실패\tactual=1");
    }
}
