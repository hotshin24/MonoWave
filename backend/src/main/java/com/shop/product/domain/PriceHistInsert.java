package com.shop.product.domain;

import com.shop.common.persistence.Audited;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 가격 이력 행 INSERT. 복귀 행은 서버가 만든다  */
public class PriceHistInsert extends Audited {
    public Long priceHistId;
    public Long priceChangeRequestId;
    public Long styleId;
    public Long styleColorId;
    public Long skuId;
    public String priceRowTypeCd;
    public BigDecimal listPriceAmt;
    public BigDecimal salePriceAmt;
    public BigDecimal extraPriceAmt;
    public LocalDateTime applyStartAt;
    public LocalDateTime applyEndAt;
    public String priceChangeReasonCd;
    public int markdownRoundSn;
    public Long previousPriceHistId;
}
