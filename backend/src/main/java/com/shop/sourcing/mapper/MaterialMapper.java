package com.shop.sourcing.mapper;

import com.shop.sourcing.domain.MaterialRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Map;

/** 부자재 마스터 SCM_MATERIAL */
@Mapper
public interface MaterialMapper {
    String maxCd();
    void insert(MaterialRow r);
    MaterialRow lock(@Param("id") long id);
    boolean exists(@Param("id") long id);
    int update(MaterialRow r);
    long count(@Param("kindCd") String kindCd, @Param("useYn") String useYn, @Param("q") String q);
    List<Map<String, Object>> list(@Param("kindCd") String kindCd, @Param("useYn") String useYn, @Param("q") String q, @Param("offset") int offset, @Param("size") int size);
    Map<String, Object> find(@Param("id") long id);
}
