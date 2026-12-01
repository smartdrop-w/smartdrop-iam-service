package com.smart.drop.iam.infrastructure.security.jwt;

import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Almacén en memoria de identificadores JWT (jti) revocados tras cierre de sesión o rotación.
 */
@Service
public class TokenBlacklistService {

    // shortcut: in-memory ConcurrentHashMap for single-instance demo; move to Azure Cache for Redis when scaling >1 replica.
    private final Map<String, Instant> revokedTokens = new ConcurrentHashMap<>();

    public void revoke(String jti, Instant expiresAt) {
        if (jti == null || jti.isBlank()) {
            return;
        }
        Instant expiry = expiresAt != null ? expiresAt : Instant.now().plusSeconds(3600);
        revokedTokens.put(jti, expiry);
    }

    public boolean isRevoked(String jti) {
        if (jti == null || jti.isBlank()) {
            return false;
        }
        Instant expiry = revokedTokens.get(jti);
        if (expiry == null) {
            return false;
        }
        if (Instant.now().isAfter(expiry)) {
            revokedTokens.remove(jti);
            return false;
        }
        return true;
    }

    public int getRevokedCount() {
        Instant now = Instant.now();
        revokedTokens.entrySet().removeIf(entry -> now.isAfter(entry.getValue()));
        return revokedTokens.size();
    }
}
