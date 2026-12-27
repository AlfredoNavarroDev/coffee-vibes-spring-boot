package com.alfredontdev.coffeevibes.shared.security;

import com.alfredontdev.coffeevibes.shared.error.AppException;
import io.github.bucket4j.Bucket;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Slows password guessing and account spam. The client is the connection's address: behind a proxy,
 * server.forward-headers-strategy must be configured or everyone shares one bucket.
 */
@Component
public class AuthRateLimiter implements HandlerInterceptor {

    private static final int MAX_BUCKETS = 10_000;

    private final RateLimitProperties limits;
    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

    public AuthRateLimiter(RateLimitProperties limits) {
        this.limits = limits;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!"POST".equals(request.getMethod())) {
            return true;
        }
        // The matched pattern, not the raw URI: /auth/log%69n also reaches login and must not get a new bucket.
        String route = (String) request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        int perMinute = switch (route) {
            case "/auth/login" -> limits.login();
            case "/auth/google" -> limits.google();
            default -> limits.register();
        };
        // shortcut: in memory and reset when full; use a shared store if there is more than one instance
        if (buckets.size() >= MAX_BUCKETS) {
            buckets.clear();
        }
        Bucket bucket = buckets.computeIfAbsent(route + " " + request.getRemoteAddr(), key -> Bucket.builder()
                .addLimit(limit -> limit.capacity(perMinute).refillGreedy(perMinute, Duration.ofMinutes(1)))
                .build());
        if (!bucket.tryConsume(1)) {
            throw new AppException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_REQUESTS",
                    "Demasiados intentos, espera un momento");
        }
        return true;
    }
}
