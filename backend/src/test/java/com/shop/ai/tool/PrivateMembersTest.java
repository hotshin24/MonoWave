package com.shop.ai.tool;

import com.shop.ai.answer.AiAnswer;
import com.shop.ai.answer.Withheld;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

 
@ExtendWith(OutputCaptureExtension.class)
class PrivateMembersTest {

    @Test
    @DisplayName("범위, 하나, 비회원을 가른다. 비면 아무도 빼지 않는다")
    void spans() {
        PrivateMembers m = new PrivateMembers("500014-, 123,200-210,GUEST");
        for (long in : new long[]{500014, 900000, 123, 200, 210}) assertThat(m.has(in)).as("" + in).isTrue();
        for (long out : new long[]{500013, 122, 124, 199, 211}) assertThat(m.has(out)).as("" + out).isFalse();
        assertThat(m.has(null)).isTrue();
        assertThat(new PrivateMembers("500014-").has(null)).as("GUEST를 적지 않으면 비회원은 그대로").isFalse();
        for (String none : new String[]{null, "", "  "}) assertThat(new PrivateMembers(none).has(500014L)).isFalse();
    }

    @Test
    @DisplayName("틀린 설정은 넘기지 않는다: 뺀 줄 알고 보내게 된다")
    void wrong() {
        for (String bad : List.of("500014~", "-500014", "abc", "500014,", "guest", "210-200", "0", "5 00", "1-2-3")) assertThatThrownBy(() -> new PrivateMembers(bad)).as(bad).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("실제 모델이 켜졌는데 비어 있으면 기록에 크게 남긴다. 가짜나 꺼짐이면 남기지 않는다")
    void loud(CapturedOutput out) {
        for (String quiet : List.of("OFF", "FAKE", "fake")) new PrivateMembers("", quiet);
        new PrivateMembers("500014-,GUEST", "ANTHROPIC");
        assertThat(out.getAll()).doesNotContain("개인정보 주의");
        new PrivateMembers("", "ANTHROPIC");
        assertThat(out.getAll()).contains("개인정보 주의", "SHOP_AI_PRIVATE_MEMBERS");
    }

    private static Outcome read(Map<String, Object> cond) { return new Outcome("supply_deadlines", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 9, 0), List.of(), Map.of(), cond, 0, false); }

    @Test
    @DisplayName("뺀 것이 있을 때만 서버가 답 끝에 적는다. 두 조회의 수는 겹칠 수 있어 더하지 않는다")
    void told() {
        AiAnswer a = new AiAnswer("네.", List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
        assertThat(Withheld.tell(a, List.of(read(Map.of())))).isSameAs(a);
        assertThat(Withheld.tell(null, List.of(read(Map.of(Withheld.KEY, 3))))).isNull();
        assertThat(Withheld.tell(a, List.of(read(Map.of(Withheld.KEY, 3)))).text()).startsWith("네.\n").contains("주문 3건은 AI 분석에서 뺐습니다");
        assertThat(Withheld.line(List.of(read(Map.of(Withheld.KEY, 3)), read(Map.of(Withheld.KEY, 2))))).contains("많게는 3건").doesNotContain("5건");
    }
}
