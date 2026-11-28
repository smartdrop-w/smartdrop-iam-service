package com.smart.drop.iam.domain.exceptions;

/**
 * Excepción lanzada cuando una cuenta queda bloqueada temporalmente tras intentos fallidos de acceso.
 */
public class AccountLockedException extends RuntimeException {

    private final long remainingSeconds;

    public AccountLockedException(String email, long remainingSeconds) {
        super("Account locked due to multiple failed login attempts for " + email
                + ". Retry in " + remainingSeconds + " seconds.");
        this.remainingSeconds = remainingSeconds;
    }

    public long getRemainingSeconds() {
        return remainingSeconds;
    }
}
