package com.shop.admin.web;

import com.shop.admin.service.AdminSessionService;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * 관리자 세션 쿠키로 인증하고 행위자를 ADMIN + 관리자 번호로 정한다 (공통 결정 8번).
 * 권한(authority)은 단계 이름 하나: MFA_PENDING, PASSWORD_CHANGE, ACTIVE. 경로별 허용 단계는 AdminSecurityConfig.
 */
public class AdminSessionFilter extends OncePerRequestFilter {

    public static final String COOKIE = "SHOP_ADMIN_SESSION";
    /** 관리자 앱이 스스로 다시 읽는 조회에 붙이는 머리글 (frontend/admin/src/lib/activity.ts) */
    public static final String AUTO_REFRESH = "X-Auto-Refresh";
    private final AdminSessionService sessions;

    public AdminSessionFilter(AdminSessionService sessions) {
        this.sessions = sessions;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws ServletException, IOException {
        AdminPrincipal p = sessions.authenticate(token(req), req.getHeader(AUTO_REFRESH) != null);
        if (p == null) {
            chain.doFilter(req, res);
            return;
        }
        var auth = new UsernamePasswordAuthenticationToken(p, null, List.of(new SimpleGrantedAuthority(p.stage().name())));
        SecurityContextHolder.getContext().setAuthentication(auth);
        try (ActorContext.Scope ignored = ActorContext.open(Actor.admin(p.adminUserId()))) {
            chain.doFilter(req, res);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    static String token(HttpServletRequest req) {
        if (req.getCookies() == null) return null;
        for (Cookie c : req.getCookies()) if (COOKIE.equals(c.getName())) return c.getValue();
        return null;
    }
}
