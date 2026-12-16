package io.github.alwaysbeginner.aiservicekit.ratelimit;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RateLimitTest {

    private static final RateLimitProperties.Rule RULE =
            new RateLimitProperties.Rule(3, Duration.ofMinutes(1));

    @Test
    void propertyFormOverridesTheDefaultRule() {
        RateLimitProperties props = new RateLimitProperties(
                true, Map.of("login-account", "10/60s", "login-ip", "30/2m", "search", "60/1500ms"));

        assertEquals(10, props.rule("login-account", RULE).limit());
        assertEquals(30, props.rule("login-ip", RULE).limit());
        assertEquals(Duration.ofMinutes(2), props.rule("login-ip", RULE).window());
        assertEquals(Duration.ofMillis(1500), props.rule("search", RULE).window());
        assertEquals(RULE, props.rule("missing", RULE), "an unconfigured name falls back");
    }

    @Test
    void theLimiterBlocksTheRequestAfterTheLimit() {
        RateLimiter limiter = new RateLimitConfig.InMemoryRateLimiter();

        assertTrue(limiter.tryAcquire("t", "acct", RULE).allowed());

        assertTrue(limiter.tryAcquire("t", "acct", RULE).allowed());
        assertTrue(limiter.tryAcquire("t", "acct", RULE).allowed());

        RateLimitDecision fourth = limiter.tryAcquire("t", "acct", RULE);
        assertFalse(fourth.allowed(), "the fourth hit must be refused");
        assertEquals(4, fourth.hit());
        assertTrue(fourth.retryAfterMs() > 0, "the client needs a retry hint");
    }

    @Test
    void separateSubjectsDoNotShareACounter() {
        RateLimiter limiter = new RateLimitConfig.InMemoryRateLimiter();
        for (int i = 0; i < 3; i++) {
            limiter.tryAcquire("t", "a", RULE);
        }
        assertFalse(limiter.tryAcquire("t", "a", RULE).allowed());
        assertTrue(limiter.tryAcquire("t", "b", RULE).allowed(), "b starts from zero");
    }

    @Test
    void theWindowResets() throws InterruptedException {
        RateLimiter limiter = new RateLimitConfig.InMemoryRateLimiter();
        RateLimitProperties.Rule shortRule = new RateLimitProperties.Rule(1, Duration.ofMillis(40));

        assertTrue(limiter.tryAcquire("t", "acct", shortRule).allowed());
        assertFalse(limiter.tryAcquire("t", "acct", shortRule).allowed());

        Thread.sleep(60);
        assertTrue(limiter.tryAcquire("t", "acct", shortRule).allowed(), "the window rolled over");
    }

    @Test
    void retryAfterSecondsRoundsUp() {
        assertEquals(1, RateLimitDecision.deny(11, 10, 200).retryAfterSeconds());
        assertEquals(2, RateLimitDecision.deny(11, 10, 1_001).retryAfterSeconds());
        assertEquals(0, RateLimitDecision.deny(11, 10, 500).remaining());
        assertEquals(1, RateLimitDecision.deny(11, 10, 0).retryAfterSeconds(), "never advertise a 0s retry");
    }

    @Test
    void loginChecksTheAccountBeforeTheIp() {
        RateLimiter limiter = new RateLimitConfig.InMemoryRateLimiter();
        LoginGuard guard = new LoginGuard(limiter);

        for (int i = 0; i < 10; i++) {
            assertTrue(guard.check("13800000000", "10.0.0.1").allowed(), "hit " + i);
        }

        LoginGuard.Decision blocked = guard.check("13800000000", "10.0.0.1");
        assertFalse(blocked.allowed());
        assertEquals("account", blocked.rejectedBy());

        // The IP dimension never ran, so a different account from the same host
        // still passes until its own limit trips.
        assertTrue(guard.check("13900000001", "10.0.0.1").allowed());
    }
}
