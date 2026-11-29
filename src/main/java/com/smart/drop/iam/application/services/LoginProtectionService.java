package com.smart.drop.iam.application.services;

import com.smart.drop.iam.domain.exceptions.AccountLockedException;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Protección contra ataques de fuerza bruta en login mediante bloqueo temporal tras 5 intentos fallidos.
 */
@Service
public class LoginProtectionService {

    public static final int MAX_FAILED_ATTEMPTS = 5;
    private static final long LOCK_DURATION_SECONDS = 300;

    private record AttemptState(int failures, Instant lockedUntil) {}

    private final Map<String, AttemptState> attempts = new ConcurrentHashMap<>();

    public void assertNotLocked(String email) {
        String key = normalize(email);
        if (key == null) {
            return;
        }
        AttemptState state = attempts.get(key);
        if (state == null || state.lockedUntil() == null) {
            return;
        }
        long remaining = state.lockedUntil().getEpochSecond() - Instant.now().getEpochSecond();
        if (remaining > 0) {
            throw new AccountLockedException(email, remaining);
        }
        attempts.remove(key);
    }

    public int recordFailure(String email) {
        String key = normalize(email);
        if (key == null) {
            return 0;
        }
        AttemptState updated = attempts.compute(key, (k, current) -> {
            int nextFailures = (current == null ? 0 : current.failures()) + 1;
            Instant lockUntil = nextFailures >= MAX_FAILED_ATTEMPTS
                    ? Instant.now().plusSeconds(LOCK_DURATION_SECONDS)
                    : null;
            return new AttemptState(nextFailures, lockUntil);
        });
        return updated.failures();
    }

    public void recordSuccess(String email) {
        String key = normalize(email);
        if (key != null) {
            attempts.remove(key);
        }
    }

    private String normalize(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }
}
