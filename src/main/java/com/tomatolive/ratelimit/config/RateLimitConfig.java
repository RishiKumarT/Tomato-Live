package com.tomatolive.ratelimit.config;

import com.tomatolive.ratelimit.service.RateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
class RateLimitConfig implements WebMvcConfigurer {

    private static final String LOGIN_PATHS = "/api/auth/**";
    private static final String SUPPORT_PATH = "/api/support/ask";

    private final RateLimiter limiter;
    private final RateLimitProperties properties;

    RateLimitConfig(RateLimiter limiter, RateLimitProperties properties) {
        this.limiter = limiter;
        this.properties = properties;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new RateLimitInterceptor(limiter, "login", properties.login(),
                        HttpServletRequest::getRemoteAddr))
                .addPathPatterns(LOGIN_PATHS);
        registry.addInterceptor(new RateLimitInterceptor(limiter, "user", properties.user(),
                        RateLimitConfig::userId))
                .addPathPatterns("/api/**")
                .excludePathPatterns(LOGIN_PATHS, "/api/eval/**", "/api/payments/webhook");
        registry.addInterceptor(new RateLimitInterceptor(limiter, "support", properties.support(),
                        RateLimitConfig::userId))
                .addPathPatterns(SUPPORT_PATH);
    }

    private static String userId(HttpServletRequest request) {
        return request.getUserPrincipal().getName();
    }
}
