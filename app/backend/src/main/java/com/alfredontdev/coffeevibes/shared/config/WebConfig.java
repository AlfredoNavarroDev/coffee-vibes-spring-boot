package com.alfredontdev.coffeevibes.shared.config;

import com.alfredontdev.coffeevibes.shared.security.AuthRateLimiter;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final AuthRateLimiter rateLimiter;

    public WebConfig(AuthRateLimiter rateLimiter) {
        this.rateLimiter = rateLimiter;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(rateLimiter).addPathPatterns("/auth/login", "/auth/google", "/auth/register");
    }
}
