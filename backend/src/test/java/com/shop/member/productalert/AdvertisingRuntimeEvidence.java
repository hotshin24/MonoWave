package com.shop.member.productalert;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

/** : 값 전체·인증정보를 출력하지 않는 실행 중 증거 표. */
final class AdvertisingRuntimeEvidence {
    private AdvertisingRuntimeEvidence() {}

    record Target(String host, int port, String database) {}

    static Target target(String jdbcUrl) {
        try {
            if (jdbcUrl == null || !jdbcUrl.startsWith("jdbc:mysql://")) throw new IllegalArgumentException();
            URI uri = URI.create(jdbcUrl.substring("jdbc:".length()));
            if (uri.getRawUserInfo() != null || uri.getFragment() != null || uri.getHost() == null
                    || !uri.getHost().matches("[A-Za-z0-9.:-]{1,200}") || uri.getPort() < 1 || uri.getPort() > 65535
                    || !uri.getPath().matches("/[A-Za-z0-9_]+")) throw new IllegalArgumentException();
            // 쿼리는 출력하지 않는다. 주소를 바꾸는 드라이버 옵션도 받지 않는다.
            String query = uri.getRawQuery();
            if (query != null && !query.matches("(?:characterEncoding=UTF-8|connectionTimeZone=Asia/Seoul|useSSL=false|allowPublicKeyRetrieval=true)(?:&(?:characterEncoding=UTF-8|connectionTimeZone=Asia/Seoul|useSSL=false|allowPublicKeyRetrieval=true))*"))
                throw new IllegalArgumentException();
            return new Target(uri.getHost(), uri.getPort(), uri.getPath().substring(1));
        } catch (RuntimeException error) {
            throw new IllegalArgumentException("JDBC 대상 형식 불일치; URL·인증정보 비기록");
        }
    }

    static boolean realVendorSetting(String name) {
        String n = name.replaceAll("[^A-Za-z0-9]", "_").toUpperCase(Locale.ROOT);
        if (Set.of("AWS_ACCESS_KEY_ID", "AWS_SECRET_ACCESS_KEY", "AWS_SESSION_TOKEN", "AWS_PROFILE",
                "AWS_SHARED_CREDENTIALS_FILE", "AWS_DEFAULT_PROFILE", "AWS_CONFIG_FILE", "AWS_WEB_IDENTITY_TOKEN_FILE",
                "GOOGLE_APPLICATION_CREDENTIALS", "AZURE_CLIENT_SECRET",
                "AZURE_CLIENT_CERTIFICATE_PATH").contains(n)) return true;
        boolean vendor = n.matches(".*(?:NOTIFICATION|NOTIFY|SMTP|MAIL|SMS|LMS|ALIMTALK|KAKAO|SENDGRID|TWILIO|SOLAPI|SES|FIREBASE|NCP|NHN).*");
        return vendor && n.matches(".*(?:URL|URI|ENDPOINT|HOST|KEY|SECRET|TOKEN|PASS|USER|CREDENTIAL|AUTH|ACCESS|CERT).*");
    }

    static void row(String test, String item, boolean passed, String safeDetail) {
        System.out.printf("C34-064\t%s\t%s\t%s\t%s%n", test, item, passed ? "성공" : "실패", safeDetail);
    }

    static void require(String test, String item, boolean passed, String safeDetail) {
        require(System.out, test, item, passed, safeDetail);
    }

    static void require(java.io.PrintStream output, String test, String item, boolean passed, String safeDetail) {
        output.printf("C34-064\t%s\t%s\t%s\t%s%n", test, item, passed ? "성공" : "실패", safeDetail);
        if (!passed) throw new AssertionError("C34-064 " + item + " 실패 (민감값 비기록)");
    }
}
