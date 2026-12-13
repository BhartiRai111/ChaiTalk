package com.chaitalk.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app")
public record AppProps(Jwt jwt, Otp otp, String mailFrom, String corsOrigins, RateLimit rateLimit, Storage storage, Realtime realtime) {
    /** mode: local = everything in this JVM; redis = events, presence and rate limits shared across instances. */
    public record Realtime(String mode, String instanceId) {}
    public record Jwt(String secret, long accessTtlMinutes, long refreshTtlDays) {}
    public record Otp(long ttlMinutes, int maxAttempts, long resendSeconds) {}
    public record RateLimit(int authPerMinute) {}
    public record Storage(String type, String localDir, Minio minio) {}
    public record Minio(String endpoint, String accessKey, String secretKey, String bucket) {}
}
