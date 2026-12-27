package com.shop.warehouse.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 로트의 품목과 번호. 선반이 새로 만드는 것은 품목마다 하나뿐인 "로트 미상"뿐이다 (창고) */
public class ShelfLotRow extends Audited {
    public Long stockLotId;
    public String stockLotNo;
    public Long skuId;
    public Long freebieItemId;
    public Long supplyItemId;
    public LocalDateTime firstReceivedAt;
}
