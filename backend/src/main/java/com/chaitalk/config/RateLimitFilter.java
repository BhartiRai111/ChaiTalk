package com.chaitalk.config;

import com.chaitalk.common.ErrorCode;
import com.chaitalk.common.JsonErrors;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Per-IP limiter for /api/auth/** (shared across instances when REALTIME_MODE=redis). */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class RateLimitFilter extends OncePerRequestFilter {
    private final RateLimiter limiter;
    private final int limit;
    private final ObjectMapper mapper;

    public RateLimitFilter(AppProps props, ObjectMapper mapper, RateLimiter limiter) {
        this.limit = props.rateLimit().authPerMinute();
        this.mapper = mapper;
        this.limiter = limiter;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        return !req.getRequestURI().startsWith("/api/auth/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        if (!limiter.allow(req.getRemoteAddr(), limit)) {
            res.setHeader("Retry-After", "60");
            JsonErrors.write(mapper, res, ErrorCode.RATE_LIMITED, "Too many requests, slow down");
            return;
        }
        chain.doFilter(req, res);
    }
}
