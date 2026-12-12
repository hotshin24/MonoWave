package com.shop.payment.mapper;

import com.shop.common.persistence.IdRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** 결제 매일 검증 규칙과 예외 표시  */
@Mapper
public interface PaymentCheckMapper {

    List<String> check(@Param("rule") String rule, @Param("limit") int limit);

    long countCheck(@Param("rule") String rule);

    List<String> allKeys(@Param("rule") String rule);

    int flagPayment(IdRow row);

    int flagCancel(IdRow row);
}
