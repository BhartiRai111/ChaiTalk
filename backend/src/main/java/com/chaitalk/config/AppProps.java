package com.chaitalk.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app")
public record AppProps(Jwt jwt, Otp otp, String mailFrom, String corsOrigins, RateLimit rateLimit) {
    public record Jwt(String secret, long accessTtlMinutes, long refreshTtlDays) {}
    public record Otp(long ttlMinutes, int maxAttempts, long resendSeconds) {}
    public record RateLimit(int authPerMinute) {}
}
