package com.shop.ai.agent;

import com.shop.batch.SumChecks;
import com.shop.ai.answer.AiScreen;
import com.shop.delivery.service.DeliveryDailyCheckService;
import com.shop.inventory.service.InventoryReconService;
import com.shop.member.service.MemberWithdrawalBatchService;
import com.shop.order.service.OrderDailyCheckService;
import com.shop.payment.service.PaymentDailyCheckService;
import com.shop.product.service.ProductDisplayBatchService;
import com.shop.system.service.CodeDailyCheckService;
import com.shop.system.service.SystemDailyCheckService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class AiCatalogTest {

    @Test
    void voiceUnitsKeepOriginalKoreanLabels() {
        var all = new AiCatalog(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null).definitions("FAKE");
        assertThat(all.get("VOICE_SHOPPING").units()).isEqualTo(all.get("PRODUCT_FINDER").units()).containsValue("원").containsValue("개");
    }

    @Test
    @DisplayName("규칙 설명표: 코드의 매일 검증 규칙이 하나도 빠짐없이 있고, 없어진 규칙이 남아 있지 않으며, 화면 코드가 맞다")
    void ruleGuide() {
        Map<String, BatchTools.Guide> guides = AiCatalog.guides();
        Set<String> rules = new HashSet<>(Set.of("INTERNAL_RECONCILIATION_COMMITMENT", "INTERNAL_RECONCILIATION_INBOUND_PLAN", "INTERNAL_RECONCILIATION_TRANSFER", "INTERNAL_RECONCILIATION_FREEBIE", "FIELD_DISCOVERY", "OVERDUE_INBOUND_PLAN"));
        Stream.of(OrderDailyCheckService.RULES, OrderDailyCheckService.COMPUTED_RULES, PaymentDailyCheckService.RULES, DeliveryDailyCheckService.ALL_RULES, InventoryReconService.RULES, MemberWithdrawalBatchService.CHECK_RULES,
                ProductDisplayBatchService.RULES, CodeDailyCheckService.RULES, SystemDailyCheckService.RULES).forEach(rules::addAll);
        Stream.of(SumChecks.INVENTORY, SumChecks.PAYMENT, SumChecks.ORDER).flatMap(List::stream).map(SumChecks.Rule::code).forEach(rules::add);
        assertThat(guides.keySet()).containsExactlyInAnyOrderElementsOf(rules);
        List<String> screens = Arrays.stream(AiScreen.values()).map(Enum::name).toList();
        assertThat(guides.values()).allSatisfy(g -> {
            assertThat(g.meaning()).isNotBlank();
            assertThat(g.todo()).isNotBlank();
            if (g.screen() != null) assertThat(screens).contains(g.screen());
        });
    }

    @Test
    @DisplayName("도우미마다 늘 나가는 글(지시문, 도구의 정의, 답의 모양)에 비용의 문이 전화번호로 읽는 수가 없다. 하나라도 있으면 그 도우미의 질문은 모두 막힌다")
    void nothingLooksLikeAPhone() {
        assertThat(com.shop.ai.run.GateRule.in(Map.of("maximum", 100_000_000))).as("이 시험이 그 결함을 잡는다").hasSize(1);
        Map<String, AiDefinition> all = new AiCatalog(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null).definitions("FAKE");
        Stream.concat(all.values().stream(), Stream.of(SecurityAgentTest.on().get(AiCatalog.SECURITY))).forEach(d -> {
            assertThat(com.shop.ai.run.GateRule.in(Map.of("system", d.instruction(), "output", d.resultSchema() == null ? Map.of() : d.resultSchema()))).as(d.code()).isEmpty();
            d.tools().forEach(t -> assertThat(com.shop.ai.run.GateRule.in(Map.of("description", t.description(), "properties", t.schema()))).as(d.code() + " " + t.name()).isEmpty());
        });
    }

    @Test
    @DisplayName("한 건의 토큰 상한은 DB의 제약(V374: 입력 120,000, 답 40,000) 안이다. 넘으면 설정 버전을 저장하지 못해 그 도우미가 켜지지 않는다")
    void capsFitTheTable() {
        AiCatalog catalog = new AiCatalog(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
        assertThat(Stream.concat(catalog.definitions("FAKE").values().stream(), Stream.of(catalog.virtualCustomer("FAKE"), SecurityAgentTest.on().get(AiCatalog.SECURITY))).toList()).allSatisfy(d -> {
            assertThat(d.caps().inputTokens()).as(d.code() + " 입력").isBetween(1L, 120_000L);
            assertThat(d.caps().outputTokens()).as(d.code() + " 답").isBetween(1L, 40_000L);
        });
    }

    @Test
    @DisplayName("등록 목록: 모든 도구에 이름이 있고, 상품 등록 도우미는 수정 권한으로만 시작하며, 고객 도우미에는 관리자 메뉴를 쓰는 도구가 없다")
    void definitions() {
        Map<String, AiDefinition> all = new AiCatalog(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null).definitions("FAKE");
        assertThat(all.values()).allSatisfy(d -> {
            assertThat(AiCatalog.TOOL_NAMES.keySet()).containsAll(d.tools().stream().map(t -> t.name()).toList());
            if (d.forAdmin()) assertThat(d.startPermissions()).isNotEmpty();
            else {
                assertThat(d.tools()).allSatisfy(t -> assertThat(t.menu()).isNull());
                assertThat(d.caps().outputTokens()).as("끊긴 호출의 몫이 묶여도 한 번 더 부를 답 몫 ").isEqualTo(2L * d.caps().requestOutputTokens());
            }
        });
        List<AiDefinition> withSecurity = Stream.concat(all.values().stream(), Stream.of(SecurityAgentTest.on().get(AiCatalog.SECURITY))).toList();   // 보안 분석은 스위치를 켜야 등록된다
        com.shop.ai.tool.AiSeen.OWN.forEach((tool, menus) -> assertThat(withSecurity.stream().flatMap(d -> d.tools().stream()).filter(x -> x.name().equals(tool)).findFirst().orElseThrow().ownMenus()).as("볼 수 있는 것만 주는 도구의 메뉴: " + tool).isEqualTo(menus));
        assertThat(all.get("PRODUCT_FINDER").caps().fullCost()).as("한 건 상한 ").isEqualByComparingTo("0.022400");
        assertThat(all.get("SIZE_HELPER").caps().fullCost()).isEqualByComparingTo("0.022400");
        assertThat(all.values()).allSatisfy(d -> assertThat(d.timing().maxRetries()).isEqualTo(1));
        // 어느 도우미에도 치수처럼 소수를 받는 도구가 없다 (치수-한계 B)
        assertThat(all.values()).allSatisfy(d -> assertThat(d.tools()).allSatisfy(t -> {
            assertThat(t.name()).isNotEqualTo("closest_size");
            assertThat(t.params()).noneMatch(x -> x.type() == com.shop.ai.tool.AiTool.Type.DECIMAL);
        }));
        assertThat(all.values().stream().filter(AiDefinition::noFreeText)).extracting(AiDefinition::code).containsExactly("SIZE_HELPER");
        assertThat(all.get("SIZE_HELPER").topics()).containsOnlyKeys("FIT", "FABRIC", "HOW_TO_MEASURE", "MODEL").allSatisfy((k, v) -> assertThat(v).doesNotContainPattern("(?i)\\b(?:my|me|i|your?)\\b"));
        assertThat(all.get("PRODUCT_DRAFT").startPermissions()).containsExactly("PRD_STYLE:WRITE");
        assertThat(all.get("OPERATIONS_ASSISTANT").tools()).extracting(t -> t.name()).contains("sales_stat").hasSize(13);
        assertThat(AiCatalog.step("product_info", false) + AiCatalog.step("?", false)).doesNotContainPattern("[가-힣]");
    }
}
