package com.shop.ai.agent;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** 보안 신호마다의 이름, 단위, 가능한 원인, 확인할 일, 처리할 화면 (resources/ai/security_rules.tsv). AI의 답과 보안 대시보드가 같은 글을 쓴다 */
public final class SecurityRules {

    /**
     * @param name SecuritySignals의 이름과 같다 (SecurityReportsTest가 맞댄다)
     * @param cause 가능한 원인. 기준이 없어 건수만 있는 신호는 null: 원인을 말할 만한 일인지 정하지 않았다
     * @param unknown 이 자료로 확인하지 못한 것
     * @param action 사람이 확인할 일. 서버와 AI가 하는 일이 아니다
     * @param menu 화면의 메뉴. 이 메뉴를 볼 수 있을 때만 path를 준다
     */
    public record Rule(String name, String unit, String cause, String unknown, String action, String screen, String path, String menu) {}

    private static final Map<String, Rule> RULES = load();

    private SecurityRules() {}

    /** 모르는 신호면 null */
    public static Rule of(String code) { return RULES.get(code); }

    static Map<String, Rule> all() { return RULES; }

    private static Map<String, Rule> load() {
        try (InputStream in = SecurityRules.class.getResourceAsStream("/ai/security_rules.tsv")) {
            Map<String, Rule> m = new LinkedHashMap<>();
            for (String l : new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().filter(x -> !x.isBlank()).toList()) {
                String[] c = l.split("\t", -1);
                if (c.length != 9) throw new IllegalStateException("security_rules.tsv 칸 수가 다름: " + c[0]);
                if (m.put(c[0], new Rule(c[1], c[2], text(c[3]), text(c[4]), text(c[5]), c[6], c[7], c[8])) != null) throw new IllegalStateException("security_rules.tsv 코드가 겹침: " + c[0]);
            }
            return java.util.Collections.unmodifiableMap(m);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String text(String s) { return s.equals("-") ? null : s; }
}
