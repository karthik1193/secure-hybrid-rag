package com.ai.secure_hybrid_rag.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Token-bucket limits. Per Cloud Run instance (in memory); a shared limit would need Redis. */
@ConfigurationProperties("rag.rate-limit")
public record RateLimitProperties(boolean enabled, int askPerMinute, int askPerDayGlobal, int loginPerMinute) {
}
