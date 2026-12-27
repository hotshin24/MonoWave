package com.shop.ai.run;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.FileSystemResource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 배포되는 설정 파일을 그대로 읽는다: 환경 변수를 하나도 주지 않으면 실제 모델도, 고객에게 여는 것도, 사진을 밖으로 보내는 것도 닫혀 있다 */
class AiClosedByDefaultTest {

    @Test
    @DisplayName("환경 변수가 없으면 모두 닫혀 있고, 켜는 값은 저마다 따로다")
    void closed() throws Exception {
        AiProperties p = read(Map.of());
        assertThat(p.openToCustomers()).isFalse();
        assertThat(p.photoExternalEnabled()).isFalse();
        assertThat(p.model().open()).as("모델 없음").isNull();
        assertThat(p.finderServerText()).as("").isTrue();
        assertThat(p.hiddenChats()).as("").containsExactlyElementsOf(AiProperties.HIDDEN).containsAll(AiProperties.NOT_READY);
        assertThat(read(Map.of("SHOP_AI_FINDER_SERVER_TEXT", "false")).finderServerText()).isFalse();
        assertThat(p.photoOpen()).as("사진 검색은 열려 있다").isTrue();
        assertThat(read(Map.of("SHOP_AI_PHOTO_OPEN", "false")).photoOpen()).isFalse();
        AiProperties photo = read(Map.of("SHOP_AI_PHOTO_EXTERNAL_ENABLED", "true"));
        assertThat(photo.photoExternalEnabled()).isTrue();
        assertThat(photo.openToCustomers()).isFalse();
        AiProperties open = read(Map.of("SHOP_AI_CUSTOMER_OPEN", "true"));
        assertThat(open.openToCustomers()).isTrue();
        assertThat(open.photoExternalEnabled()).isFalse();
        assertThat(open.model().open()).isNull();
    }

    @Test
    @DisplayName("보안 분석의 1:1은 글자 그대로 true일 때만 열린다. 숨김 목록에 예전 이름만 적혀 있거나 NONE이어도 닫혀 있고, 등록되지 않은 서버의 숨김은 지금과 같다")
    void securityClosed() throws Exception {
        java.util.Set<String> on = new java.util.HashSet<>(AiProperties.HIDDEN), off = java.util.Set.copyOf(on);
        on.add("SECURITY_ANALYST");
        String old = String.join(",", AiProperties.HIDDEN);
        for (String open : new String[]{"", "false", "TRUE", "yes", "1"})
            for (Map<String, Object> hide : java.util.List.<Map<String, Object>>of(Map.of(), Map.of("SHOP_AI_HIDDEN_CHATS", old), Map.of("SHOP_AI_HIDDEN_CHATS", "NONE", "SHOP_AI_MODEL_MODE", "FAKE"))) {
                Map<String, Object> given = new java.util.HashMap<>(hide);
                given.put("SHOP_AI_SECURITY_OPEN", open);
                assertThat(read(given).closed(on).hiddenChats()).as(given.toString()).contains("SECURITY_ANALYST");
            }
        assertThat(read(Map.of()).closed(on).hiddenChats()).contains("SECURITY_ANALYST");
        assertThat(read(Map.of("SHOP_AI_SECURITY_OPEN", "true")).closed(on).hiddenChats()).containsExactlyElementsOf(AiProperties.HIDDEN);
        assertThat(read(Map.of()).closed(off).hiddenChats()).containsExactlyElementsOf(AiProperties.HIDDEN);
    }

    static AiProperties read(Map<String, Object> given) throws Exception {
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);   // 시험하는 컴퓨터의 값에 기대지 않는다
        env.getPropertySources().addFirst(new org.springframework.core.env.MapPropertySource("given", given));
        new YamlPropertySourceLoader().load("app", new FileSystemResource("src/main/resources/application.yml")).forEach(env.getPropertySources()::addLast);
        return Binder.get(env).bind("shop.ai", AiProperties.class).get();
    }
}
