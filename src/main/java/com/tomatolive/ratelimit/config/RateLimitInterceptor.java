package com.tomatolive.ratelimit.config;

import com.tomatolive.common.ApiException;
import com.tomatolive.ratelimit.config.RateLimitProperties.Limit;
import com.tomatolive.ratelimit.service.RateLimiter;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.function.Function;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.HandlerInterceptor;

class RateLimitInterceptor implements HandlerInterceptor {

    private final RateLimiter limiter;
    private final String name;
    private final Limit limit;
    private final Function<HttpServletRequest, String> caller;

    RateLimitInterceptor(RateLimiter limiter, String name, Limit limit, Function<HttpServletRequest, String> caller) {
        this.limiter = limiter;
        this.name = name;
        this.limit = limit;
        this.caller = caller;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (request.getDispatcherType() != DispatcherType.REQUEST) {
            return true;
        }
        Duration wait = limiter.waitFor(name + ":" + caller.apply(request), limit);
        if (wait.isPositive()) {
            long seconds = wait.plusMillis(999).toSeconds();
            response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(seconds));
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED",
                    "Too many requests, try again in " + seconds + " s");
        }
        return true;
    }
}
