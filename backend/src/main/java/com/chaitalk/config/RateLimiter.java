package com.chaitalk.config;

/** Counts requests per key per minute. Local: per JVM. Redis: shared by every instance. */
public interface RateLimiter {
    /** @return true if the request is within the limit */
    boolean allow(String key, int perMinute);
}
