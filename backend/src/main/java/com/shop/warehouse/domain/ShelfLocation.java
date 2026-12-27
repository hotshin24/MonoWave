package com.shop.warehouse.domain;

/** 잠근 로케이션의 필요한 칸만. stockBucketCd는 이 용도의 선반이 창고 현재고의 어느 수량에 드는지 (창고). 우리 재고를 두지 않는 고객 물품 자리는 NULL */
public class ShelfLocation {
    public Long warehouseLocationId;
    public Long warehouseId;
    public String locationCd;
    public String zoneCd;
    public String useYn;
    public String stockBucketCd;
}
