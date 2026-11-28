package edu.bu.met.wildmancs763.discussions.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

public class ApiAuditFilter extends OncePerRequestFilter {

    private static final Logger logger = LoggerFactory.getLogger(ApiAuditFilter.class);

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        try {
            filterChain.doFilter(request, response);
        } finally {
            if (!"/api/v1/auth/login".equals(request.getRequestURI())) {
                Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
                String username = authentication == null
                        || !authentication.isAuthenticated()
                        || authentication instanceof AnonymousAuthenticationToken
                        ? "anonymous"
                        : authentication.getName();
                logger.info("api_audit time={} username={} method={} path={} status={}",
                        OffsetDateTime.now(ZoneOffset.UTC),
                        username,
                        request.getMethod(),
                        request.getRequestURI().replaceAll("[\\r\\n\\t]", "_"),
                        response.getStatus());
            }
        }
    }
}
