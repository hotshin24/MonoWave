package com.shop.common.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 회원 액세스 토큰 (결정  짧은 JWT, HS256). 관리자는 JWT를 쓰지 않고 DB 세션이라 관리자 키는 없앴다.
 * 키는 Base64로 쓴 32바이트 이상.
 */
@ConfigurationProperties("shop.jwt")
public record JwtProperties(String issuer, String memberKey, Duration accessTokenTtl) {
}
