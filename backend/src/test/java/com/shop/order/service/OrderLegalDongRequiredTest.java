package com.shop.order.service;

import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class OrderLegalDongRequiredTest {
    @Test void missingOrBlankLegalDongIsRejectedByTheExistingAddressContract() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            for (String code : new String[]{null, "", " ", "1168010100"}) {
                var address = new OrderCreateRequest.Address("수령인", "01012345678", "06236", "서울특별시 강남구 테헤란로 1", null, "101호", "DOOR", null, null, null, code);
                assertThat(validator.validate(address).stream().anyMatch(v -> v.getPropertyPath().toString().equals("legalDongCd")))
                        .isEqualTo(code == null || code.isBlank());
            }
        }
    }
}
