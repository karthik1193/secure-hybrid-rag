package com.ai.secure_hybrid_rag.ratelimit;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * Token buckets in front of the expensive or public endpoints.
 * Runs AFTER BearerTokenAuthenticationFilter, so the JWT subject is known.
 * Deliberately not a @Component: Boot would also register it as a plain servlet filter (running it twice).
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

    private final RateLimitProperties props;
    /** One bucket per key ("user:demo-alice", "ip:203.0.113.7"); idle buckets expire so random IPs can't fill memory. */
    private final Cache<String, Bucket> buckets = Caffeine.newBuilder()
            .expireAfterAccess(Duration.ofMinutes(10))
            .maximumSize(100_000)
            .build();
    /** One shared bucket for every ask: a hard ceiling on LLM calls (and cost) per day. */
    private final Bucket globalAsk;

    public RateLimitFilter(RateLimitProperties props) {
        this.props = props;
        this.globalAsk = perDuration(props.askPerDayGlobal(), Duration.ofDays(1));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        boolean post = "POST".equals(req.getMethod());
        String path = req.getRequestURI();

        if (post && "/api/ask".equals(path)) {
            String sub = subject();
            if (sub != null) { // no valid token: skip, the AuthorizationFilter answers 401
                Bucket user = buckets.get("user:" + sub, k -> perDuration(props.askPerMinute(), Duration.ofMinutes(1)));
                if (reject(user, res, "ask-user") || reject(globalAsk, res, "ask-global")) {
                    return;
                }
            }
        } else if (post && "/api/demo/login".equals(path)) {
            Bucket ip = buckets.get("ip:" + clientIp(req), k -> perDuration(props.loginPerMinute(), Duration.ofMinutes(1)));
            if (reject(ip, res, "login-ip")) {
                return;
            }
        }
        chain.doFilter(req, res);
    }

    /** Takes one token; if the bucket is empty, writes 429 + Retry-After and returns true. */
    private boolean reject(Bucket bucket, HttpServletResponse res, String limit) throws IOException {
        ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
        if (probe.isConsumed()) {
            return false;
        }
        long retryAfter = Math.max(1, TimeUnit.NANOSECONDS.toSeconds(probe.getNanosToWaitForRefill()) + 1);
        log.warn("Rate limit hit limit={}", limit); // the limit name only: never the user or IP
        res.setStatus(429);
        res.setHeader("Retry-After", String.valueOf(retryAfter));
        res.setContentType("application/json");
        res.getWriter().write("{\"error\":\"rate limit exceeded\",\"retryAfterSeconds\":" + retryAfter + "}");
        return true;
    }

    /** Holds n tokens; refills n per period, smoothly (one every period/n). */
    private static Bucket perDuration(int n, Duration period) {
        return Bucket.builder().addLimit(l -> l.capacity(n).refillGreedy(n, period)).build();
    }

    private static String subject() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth instanceof JwtAuthenticationToken jwt ? jwt.getToken().getSubject() : null;
    }

    /**
     * On Cloud Run the socket address is Google's front end. The real client IP is the LAST
     * X-Forwarded-For entry (appended by Google); earlier entries are whatever the client sent.
     */
    static String clientIp(HttpServletRequest req) {
        String xff = req.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            String[] parts = xff.split(",");
            return parts[parts.length - 1].trim();
        }
        return req.getRemoteAddr();
    }
}
