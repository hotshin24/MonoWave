package com.shop.warehouse.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 창고 1행 중 화면이 고치는 칸 (창고). 코드·역할·고객 출고 여부는 고치지 않는다  */
public class WarehouseRow extends Audited {
    public long warehouseId;
    public String warehouseNm;
    public String waybillSenderNm;
    public String postalCodeVal;
    public String roadAddr;
    public String detailAddr;
    public String representativePhoneNumberVal;
    public String carrierCustomerCd;
    public String carrierPickupBranchCd;
    public Long responsibleAdminUserId;
    public String useYn;
    public LocalDateTime useStatusChangedAt;
}
