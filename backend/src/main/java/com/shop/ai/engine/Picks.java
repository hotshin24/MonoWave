package com.shop.ai.engine;

/** 도구가 고를 것을 준 결과. 모델이 답의 그 칸을 비워 내면 엔진이 한 번 다시 묻는다 ({@link AiRunLoop}) */
public interface Picks {
    /** 답에서 고른 것을 적는 칸의 이름. 고를 것이 없으면 null */
    String pickKey();
}
