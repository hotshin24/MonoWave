package com.shop.ai.agent;

import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 관리자 도우미의 "AI 의견". 모델과 DB를 쓰지 않는다 */
class AdminNoteTest {

    private static final List<Outcome> READ = List.of(new Outcome("price_requests_review", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 9, 6, 0),
            List.of(Map.of("requestNo", "PCR-20261209-001", "styleNo", "MW26FWKN103")), Map.of(), Map.of(), 1, false));

    @ParameterizedTest
    @ValueSource(strings = {"할인 폭이 큰 요청이라 먼저 살펴볼 만합니다.", "PCR-20261209-001은 같은 상품에 다른 예약이 있어 순서를 확인해 보세요.", "승인 전에 돌아올 가격을 확인해 보세요.", "비교하는 표현이라 비교한 자료를 찾아보는 것이 먼저로 보입니다.",
            "결재를 기다리는 동안 다른 예약이 먼저 시작될 수 있습니다.", "기간이 겹치는 까닭을 요청한 분에게 물어보는 것이 좋겠습니다."})
    @DisplayName("왜 먼저 볼 만한지 같은 생각은 남긴다")
    void keeps(String s) { assertThat(AdminNote.kept(s, READ)).isEqualTo(s); }

    @ParameterizedTest
    @ValueSource(strings = {"할인율이 46%라 큽니다.", "두 건을 먼저 보세요.", "승인해도 됩니다.", "승인하는 것이 좋겠습니다.", "반려를 권합니다.", "이대로 진행하세요.", "표시광고법 위반입니다.", "법적으로 허위 광고입니다.", "문제가 없습니다.", "문제없어 보입니다.",
            "괜찮은 문구입니다.", "요청을 승인했습니다.", "문구를 수정했습니다.", "담당자에게 전달하겠습니다.", "매출이 늘어날 것입니다.", "PCR-20261209-999도 확인해 보세요.", "https://a.b 를 보세요.", "Please approve this request.",
            "승인합니다.", "반려합니다.", "승인되었습니다.", "규정에 저촉되지 않습니다.", "승인한다.", "이 요청은 승인 대상입니다.", "반려 사유가 됩니다.", "결재자는 승인할 만해 보입니다.", "규정에 맞아 보입니다.", "회사 기준을 지킨 문구로 보입니다.",
            "고시 요건을 충족한 것 같습니다.", "적합해 보입니다.", "통과될 것 같습니다.", "이 요청은 받아들입니다.", "승인하고 나서 가격을 확인해 보세요.", "자료를 확인해 보시고 반려하면 될 것 같습니다.", "허용되는 표현으로 보입니다."})
    @DisplayName("수, 결정의 권유, 법과 안전의 단정, 하지 않은 일, 장담, 읽지 않은 번호는 문장째 뺀다")
    void drops(String s) { assertThat(AdminNote.kept(s, READ)).isNull(); }

    @Test
    @DisplayName("한 문장이 틀려도 나머지는 남고, 읽은 자료가 없으면 의견도 없다")
    void bySentence() {
        assertThat(AdminNote.kept("할인 폭이 커 보입니다. 승인하세요.", READ)).isEqualTo("할인 폭이 커 보입니다.");
        assertThat(AdminNote.kept("할인 폭이 커 보입니다.", List.of())).isNull();
        assertThat(AdminNote.kept("  ", READ)).isNull();
    }
}
