package com.shop.security;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 보안 신호의 조회. SELECT만 있고, 사람을 가리키는 값(회원, 관리자, 로그인 ID, IP, 카드)은 세는 데만 쓰고 돌려주지 않는다 */
@Mapper
public interface SecuritySignalMapper {

    /** 건수와 마지막 시각 */
    class Count {
        public String code;
        public long cnt;
        public LocalDateTime lastAt;
    }

    /** failed 결제 실패, abnormal 이상 승인, unknown 지금 결과 불명, exceptionOpen 처리하지 않은 결제 예외 */
    List<Count> countPayments(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until);

    /**
     * 기간 안에 반복 실패가 기준에 닿은 회원, 카드, IP의 수. 세는 실패와 시간의 뜻은 PaymentFailureGuard와 같다.
     * @param back 기준 횟수 - 1. 이만큼 앞의 실패가 windowSeconds 안이면 기준에 닿은 것이다
     */
    Count countMemberBursts(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until, @Param("back") int back, @Param("windowSeconds") long windowSeconds);

    Count countCardBursts(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until, @Param("back") int back, @Param("windowSeconds") long windowSeconds);

    Count countIpBursts(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until, @Param("back") int back, @Param("windowSeconds") long windowSeconds);

    /** 거절된 AI 도구 호출. code = 거절 사유 */
    List<Count> countToolRejections(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until);

    /** 실패로 끝난 AI 실행. code = 실패 사유 */
    List<Count> countRunFailures(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until);

    /** 날마다 쓴 AI 비용(USD). dt, usd */
    List<Map<String, Object>> sumDailyCost(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until);
}
