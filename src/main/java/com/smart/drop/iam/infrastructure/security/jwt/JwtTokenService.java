package com.smart.drop.iam.infrastructure.security.jwt;

import com.smart.drop.iam.domain.model.Role;
import com.smart.drop.iam.domain.model.User;
import com.smart.drop.iam.interfaces.rest.dto.ValidateTokenResponseDto;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/**
 * Servicio de infraestructura para generación, firma HMAC-SHA256, revocación e introspección de tokens JWT.
 */
@Service
public class JwtTokenService {

    private final SecretKey signingKey;
    private final long expirationMillis;
    private final TokenBlacklistService blacklistService;

    public JwtTokenService(
            @Value("${JWT_SECRET:${authorization.jwt.secret:WriteHereYourSecretStringForTokenSigningCredentialsSecureKey2026SmartDrop}}") String secret,
            @Value("${authorization.jwt.expiration.days:7}") int expirationDays
    ) {
        this(secret, expirationDays, new TokenBlacklistService());
    }

    @Autowired
    public JwtTokenService(
            @Value("${JWT_SECRET:${authorization.jwt.secret:WriteHereYourSecretStringForTokenSigningCredentialsSecureKey2026SmartDrop}}") String secret,
            @Value("${authorization.jwt.expiration.days:7}") int expirationDays,
            TokenBlacklistService blacklistService
    ) {
        this.signingKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expirationMillis = (long) expirationDays * 24L * 60 * 60 * 1000;
        this.blacklistService = blacklistService;
    }

    /**
     * Genera un token JWT firmado con identificador único jti y claims RBAC.
     */
    public String generateToken(User user) {
        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + expirationMillis);

        List<String> roleNames = user.getRoles() == null ? List.of() :
                user.getRoles().stream()
                        .map(Role::getName)
                        .toList();

        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject(user.getEmail())
                .claim("userId", user.getId())
                .claim("fullName", user.getFullName())
                .claim("roles", roleNames)
                .issuedAt(now)
                .expiration(expiryDate)
                .signWith(signingKey, Jwts.SIG.HS256)
                .compact();
    }

    /**
     * Valida firma HMAC-SHA256, expiración y estado en blacklist del token JWT.
     */
    public ValidateTokenResponseDto validateToken(String token) {
        if (token == null || token.isBlank()) {
            return new ValidateTokenResponseDto(false, null, List.of(), null, "Token cannot be empty");
        }

        try {
            Claims claims = parseClaims(token);
            String username = claims.getSubject();
            Number userIdNum = claims.get("userId", Number.class);
            Integer userId = userIdNum != null ? userIdNum.intValue() : null;

            @SuppressWarnings("unchecked")
            List<String> roles = claims.get("roles", List.class);
            if (roles == null) {
                roles = List.of();
            }

            if (blacklistService.isRevoked(claims.getId())) {
                return new ValidateTokenResponseDto(false, username, roles, userId,
                        "Token has been revoked (session logged out)");
            }

            return new ValidateTokenResponseDto(true, username, roles, userId, "Token is valid");
        } catch (JwtException | IllegalArgumentException e) {
            return new ValidateTokenResponseDto(false, null, List.of(), null,
                    "Invalid or expired token: " + e.getMessage());
        }
    }

    /**
     * Revoca un token JWT válido agregando su jti a la blacklist hasta su expiración.
     */
    public ValidateTokenResponseDto revokeToken(String token) {
        if (token == null || token.isBlank()) {
            return new ValidateTokenResponseDto(false, null, List.of(), null, "Token cannot be empty");
        }

        try {
            Claims claims = parseClaims(token);
            String username = claims.getSubject();
            Number userIdNum = claims.get("userId", Number.class);
            Integer userId = userIdNum != null ? userIdNum.intValue() : null;
            @SuppressWarnings("unchecked")
            List<String> roles = claims.get("roles", List.class);
            if (roles == null) {
                roles = List.of();
            }

            Instant expiresAt = claims.getExpiration() != null
                    ? claims.getExpiration().toInstant()
                    : Instant.now().plusMillis(expirationMillis);
            blacklistService.revoke(claims.getId(), expiresAt);

            return new ValidateTokenResponseDto(true, username, roles, userId, "Token revoked");
        } catch (JwtException | IllegalArgumentException e) {
            return new ValidateTokenResponseDto(false, null, List.of(), null,
                    "Invalid or expired token: " + e.getMessage());
        }
    }

    private Claims parseClaims(String token) {
        String cleanToken = token.startsWith("Bearer ") ? token.substring(7).trim() : token.trim();
        return Jwts.parser()
                .verifyWith(signingKey)
                .build()
                .parseSignedClaims(cleanToken)
                .getPayload();
    }
}
