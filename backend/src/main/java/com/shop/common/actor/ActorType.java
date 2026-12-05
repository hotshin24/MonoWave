package com.shop.common.actor;

/** 행위자 유형. 모든 테이블의 *_BY_TYPE_CD 컬럼 CHECK 값과 같다. */
public enum ActorType {
    MEMBER, ADMIN, SYSTEM, BATCH, EXTERNAL, GUEST
}
