package com.shop.ai.agent;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NoteServicesTest {

    @Test
    @DisplayName("비면 모두 끄고, 적은 서비스만 켠다. true와 모르는 이름은 거절한다")
    void list() {
        for (String off : new String[]{null, "", " ", "false"}) assertThat(NoteServices.of(off)).isEmpty();
        assertThat(NoteServices.of("PRICE_REVIEW, AD_LABEL_REVIEW")).containsExactlyInAnyOrder("PRICE_REVIEW", "AD_LABEL_REVIEW");
        for (String no : new String[]{"true", "ALL", "PRICE_REVIEW,모두", "AD_LABEL_ASK"}) assertThatThrownBy(() -> NoteServices.of(no)).isInstanceOf(IllegalStateException.class).hasMessageContaining("shop.ai.model-note");
    }

    @Test
    @DisplayName("가격 심사만 켜면 모델에 의견 칸을 달라고 하는 것도 가격 심사뿐이다. 다른 도우미의 지시문과 답의 모양은 그대로다")
    void onlyTheNamed() {
        AiCatalog c = new AiCatalog(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
        Map<String, AiDefinition> off = c.definitions("FAKE"), on = c.definitions("FAKE", NoteServices.of("PRICE_REVIEW"));
        assertThat(on.keySet()).isEqualTo(off.keySet());
        on.forEach((code, d) -> {
            if (code.equals("PRICE_REVIEW")) assertThat(d.resultSchema().toString()).isNotEqualTo(off.get(code).resultSchema().toString());
            else assertThat(d.contentHash()).as(code).isEqualTo(off.get(code).contentHash());
        });
    }
}
