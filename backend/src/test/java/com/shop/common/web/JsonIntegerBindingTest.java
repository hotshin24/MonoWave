package com.shop.common.web;

import com.shop.order.service.OrderCreateService.QuoteRequest;
import jakarta.validation.Valid;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 실제 YAML과 Boot JSON 설정을 사용한다. 서블릿 요청은 메모리에서 처리하며 DB·네트워크를 사용하지 않는다. */
class JsonIntegerBindingTest {
    record Integers(int qty, Long id, Integer revision, List<Integer> quantities, Map<String, Long> totals) {}
    record Decimals(BigDecimal amount, BigDecimal x, Double y, Float ratio) {}
    @RestController
    static class Api {
        final AtomicInteger handled = new AtomicInteger();
        @PostMapping("/json-policy/order") int quote(@Valid @RequestBody QuoteRequest body) {
            handled.incrementAndGet(); return body.items().getFirst().qty();
        }
        @PostMapping("/json-policy/integers") Integers integers(@RequestBody Integers body) {
            handled.incrementAndGet(); return body;
        }
        @PostMapping("/json-policy/decimals") Decimals decimals(@RequestBody Decimals body) {
            handled.incrementAndGet(); return body;
        }
    }
    private JsonMapper mapper;
    private MockMvc mvc;
    private Api api;
    @BeforeEach void configureFromApplicationYaml() {
        new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class))
                .withInitializer(context -> {
                    try {
                        for (var source : new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml")))
                            context.getEnvironment().getPropertySources().addLast(source);
                    } catch (java.io.IOException e) { throw new UncheckedIOException(e); }
                }).run(context -> {
                    assertThat(context).hasNotFailed();
                    mapper = context.getBean(JsonMapper.class);
                    api = new Api();
                    mvc = MockMvcBuilders.standaloneSetup(api).setMessageConverters(new JacksonJsonHttpMessageConverter(mapper))
                            .setControllerAdvice(new GlobalExceptionHandler()).build();
                });
    }
    @Test void bootMapperUsesStrictIntegerPolicy() {
        assertThat(mapper.isEnabled(DeserializationFeature.ACCEPT_FLOAT_AS_INT)).isFalse();
    }
    @Test void orderQuantityMustHaveIntegerJsonType() throws Exception {
        for (String quantity : List.of("1.5", "1.0", "1e0", "0", "-1", "100")) {
            mvc.perform(post("/json-policy/order").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"orderEntryPath\":\"CART\",\"items\":[{\"skuId\":1,\"qty\":" + quantity + "}]}"))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        assertThat(api.handled.get()).isZero();
    }
    @Test void integerPolicyIncludesIdentifiersWrappersAndContainers() throws Exception {
        for (String body : List.of(
                "{\"qty\":1,\"id\":7.5,\"revision\":2,\"quantities\":[1,2],\"totals\":{\"a\":3}}",
                "{\"qty\":1,\"id\":7,\"revision\":2.0,\"quantities\":[1,2],\"totals\":{\"a\":3}}",
                "{\"qty\":1,\"id\":7,\"revision\":2,\"quantities\":[1,2.5],\"totals\":{\"a\":3}}",
                "{\"qty\":1,\"id\":7,\"revision\":2,\"quantities\":[1,2],\"totals\":{\"a\":3.5}}"))
            mvc.perform(post("/json-policy/integers").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        assertThat(api.handled.get()).isZero();
    }
    @Test void ordinaryIntegerRequestsRemainValid() throws Exception {
        mvc.perform(post("/json-policy/order").contentType(MediaType.APPLICATION_JSON)
                .content("{\"orderEntryPath\":\"CART\",\"items\":[{\"skuId\":1,\"qty\":1}]}"))
                .andExpect(status().isOk()).andExpect(content().string("1"));
        mvc.perform(post("/json-policy/integers").contentType(MediaType.APPLICATION_JSON)
                .content("{\"qty\":1,\"id\":7,\"revision\":2,\"quantities\":[1,2],\"totals\":{\"a\":3}}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.quantities[1]").value(2));
    }
    @Test void decimalPropertiesKeepPrecisionAndFloatingTypes() throws Exception {
        mvc.perform(post("/json-policy/decimals").contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":1234.56,\"x\":12.25,\"y\":37.5,\"ratio\":0.25}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.amount").value(1234.56)).andExpect(jsonPath("$.x").value(12.25))
                .andExpect(jsonPath("$.y").value(37.5)).andExpect(jsonPath("$.ratio").value(0.25));
        var tag = mapper.readValue("{\"styleId\":1,\"x\":12.25,\"y\":37.5}", com.shop.display.service.ContentService.ProductInput.class);
        assertThat(tag.x()).isEqualByComparingTo("12.25"); assertThat(tag.y()).isEqualByComparingTo("37.5");
        var rate = mapper.readValue("{\"exchangeRateVal\":1399.125,\"reason\":\"test\"}", com.shop.admin.api.AdminImportController.CorrectRate.class);
        assertThat(rate.exchangeRateVal()).isEqualByComparingTo("1399.125");
    }
}
