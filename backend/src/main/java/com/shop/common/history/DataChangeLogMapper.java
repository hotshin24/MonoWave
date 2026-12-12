package com.shop.common.history;

import org.apache.ibatis.annotations.Mapper;

/** 데이터 변경 로그 SYS_DATA_CHANGE_LOG. 앱 DB 계정은 INSERT·SELECT만 쓴다. */
@Mapper
public interface DataChangeLogMapper {

    int insert(DataChangeLog.Row row);
}
