package com.shop.warehouse.mapper;

import com.shop.warehouse.domain.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/** 선반 창고: 구역, 선반 재고, 이동 기록, 실사 (창고) */
@Mapper
public interface ShelfMapper {

    // ---- 창고와 구역

    /** 선반 재고를 켠 시각. 행이 있으면 WAREHOUSE_ID가 들어 있다. share = 공유 잠금, 아니면 배타 잠금 */
    Map<String, Object> lockWarehouse(@Param("id") long id, @Param("share") boolean share);

    int startWarehouse(@Param("id") long id, @Param("r") ZoneRow audit, @Param("at") LocalDateTime at);

    List<Map<String, Object>> findZones(@Param("warehouseId") long warehouseId);

    ZoneRow lockZone(@Param("id") long id);

    ZoneRow findZone(@Param("id") long id);

    boolean existsZone(@Param("warehouseId") long warehouseId, @Param("zoneCd") String zoneCd);

    void insertZone(ZoneRow r);

    int updateZone(ZoneRow r);

    /** 그 구역의 선반에 남은 수량 */
    long sumZoneStock(@Param("warehouseId") long warehouseId, @Param("zoneCd") String zoneCd);

    /** 쓰고 있는 로케이션인데 구역 행이 없는 구역 코드 */
    List<String> findMissingZones(@Param("warehouseId") long warehouseId);

    // ---- 로케이션과 선반 재고

    List<ShelfLocation> lockLocations(@Param("ids") Collection<Long> ids);

    /** 잠그지 않고 로케이션마다의 수량 구분만 (용도는 물건이 있으면 바뀌지 않는다) */
    List<Map<String, Object>> findBuckets(@Param("ids") Collection<Long> ids);

    /** 우리 재고를 두는, 쓰고 있는 로케이션 번호. zoneCd와 ids는 없으면 전체 */
    List<Long> findStockLocationIds(@Param("warehouseId") long warehouseId, @Param("zoneCd") String zoneCd, @Param("ids") Collection<Long> ids);

    List<LocationStockRow> lockStocksAt(@Param("locationIds") Collection<Long> locationIds);

    int markCounting(LocationStockRow r);

    /** 이 실사가 붙인 "세는 중" 표시를 뗀다. locationId가 없으면 실사 전체 */
    int clearCounting(@Param("stocktakeId") long stocktakeId, @Param("locationId") Long locationId, @Param("r") LocationStockRow audit);

    void insertStock(LocationStockRow r);

    int setCounted(LocationStockRow r);

    void insertMovement(StockMovementRow r);

    List<Map<String, Object>> findStocks(@Param("warehouseId") long warehouseId, @Param("zoneCd") String zoneCd, @Param("locationCd") String locationCd, @Param("itemType") String itemType,
                                         @Param("itemId") Long itemId, @Param("limit") int limit, @Param("offset") int offset);

    long countStocks(@Param("warehouseId") long warehouseId, @Param("zoneCd") String zoneCd, @Param("locationCd") String locationCd, @Param("itemType") String itemType, @Param("itemId") Long itemId);

    // ---- 로트

    ShelfLotRow findLot(@Param("lotNo") String lotNo);

    ShelfLotRow findLotById(@Param("id") long id);

    ShelfLotRow findUnknownLot(@Param("itemType") String itemType, @Param("itemId") long itemId);

    boolean existsItem(@Param("itemType") String itemType, @Param("itemId") long itemId);

    void insertUnknownLot(ShelfLotRow r);

    // ---- 실사

    void insertStocktake(StocktakeRow r);

    StocktakeRow lockStocktake(@Param("no") String no);

    int updateStocktake(StocktakeRow r);

    String maxStocktakeNo(@Param("prefix") String prefix);

    List<StocktakeLineRow> lockLines(@Param("stocktakeId") long stocktakeId, @Param("locationId") Long locationId);

    void insertLine(StocktakeLineRow r);

    int updateLine(StocktakeLineRow r);

    int deleteLine(@Param("id") long id);

    /** 이 선반을 다루는 끝나지 않은 다른 실사 번호. countingOnly = 세기 시작한 것만 */
    List<String> findOpenStocktakesAt(@Param("locationIds") Collection<Long> locationIds, @Param("exceptId") Long exceptId, @Param("countingOnly") boolean countingOnly);

    List<String> findOpenStocktakes(@Param("warehouseId") long warehouseId);

    Map<String, Object> findStocktake(@Param("no") String no);

    List<Map<String, Object>> findStocktakes(@Param("warehouses") Collection<Long> warehouses, @Param("warehouseId") Long warehouseId, @Param("openOnly") boolean openOnly,
                                             @Param("limit") int limit, @Param("offset") int offset);

    long countStocktakes(@Param("warehouses") Collection<Long> warehouses, @Param("warehouseId") Long warehouseId, @Param("openOnly") boolean openOnly);

    List<Map<String, Object>> findLines(@Param("stocktakeId") long stocktakeId);

    Long findWarehouseOf(@Param("no") String no);

    // ---- 창고 현재고와 견줌

    Long findStockId(@Param("warehouseId") long warehouseId, @Param("skuId") long skuId);

    /** 창고의 현재고 행을 모두 잠근다: 판매 상품, 사은품, 운영자재. 켜는 동안 재고가 바뀌지 않게 */
    List<Long> lockSkuStocks(@Param("warehouseId") long warehouseId);

    List<Long> lockFreebieStocks(@Param("warehouseId") long warehouseId);

    List<Long> lockSupplyStocks(@Param("warehouseId") long warehouseId);

    /** 품목과 수량 구분마다 선반 합계와 현재고가 다른 것 */
    List<Map<String, Object>> findDifferences(@Param("warehouseId") long warehouseId, @Param("limit") int limit);

    long countCheck(@Param("rule") String rule, @Param("before") LocalDateTime before);

    List<String> check(@Param("rule") String rule, @Param("limit") int limit, @Param("before") LocalDateTime before);
}
