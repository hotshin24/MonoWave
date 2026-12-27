package com.shop.ai.search;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
class BagPickKoreanTest {
    @Test void asksInKoreanAndKeepsPendingValues() {
        for (var entry : java.util.Map.of("QTY", "몇 개 담을까요?", "SIZE", "사이즈는 무엇으로 할까요? M 중에 골라 주세요.", "COLOR", "색은 무엇으로 할까요? Black 중에 골라 주세요.").entrySet()) {
            var pick = new BagPick("ABCD1234", "Coat", "BK", "Black", "M", 1L, 1, List.of(entry.getKey()), null, true, List.of("Black"), List.of("M"));
            assertThat(pick.question()).isEqualTo(entry.getValue()); assertThat(pick.ready()).isFalse();
            assertThat(pick.pending()).isNotNull(); assertThat(pick.pending().styleNo()).isEqualTo("ABCD1234");
        }
    }
}
