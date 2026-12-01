package com.smart.drop.iam.interfaces.rest;

import com.smart.drop.iam.application.services.AuthService;
import com.smart.drop.iam.application.services.LoginProtectionService;
import com.smart.drop.iam.application.services.SecurityEventService;
import com.smart.drop.iam.domain.exceptions.TwoFactorRequiredException;
import com.smart.drop.iam.domain.model.Role;
import com.smart.drop.iam.domain.model.User;
import com.smart.drop.iam.infrastructure.security.jwt.JwtTokenService;
import com.smart.drop.iam.interfaces.rest.dto.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Controlador REST para autenticación JWT, revocación de sesiones, 2FA, bloqueo preventivo y trazabilidad IAM.
 */
@Tag(name = "Authentication & Identity Management", description = "Registro, login con bloqueo preventivo, JWT HMAC-SHA256 con jti/blacklist, 2FA, roles RBAC y bitácora de seguridad")
@RestController
@RequestMapping("/api/iam/auth")
public class AuthController {

    private final AuthService authService;
    private final JwtTokenService jwtTokenService;
    private final LoginProtectionService loginProtectionService;
    private final SecurityEventService securityEventService;

    @Value("${smartdrop.auth.sandbox-reset:false}")
    private boolean sandboxReset;

    public AuthController(
            AuthService authService,
            JwtTokenService jwtTokenService,
            LoginProtectionService loginProtectionService,
            SecurityEventService securityEventService
    ) {
        this.authService = authService;
        this.jwtTokenService = jwtTokenService;
        this.loginProtectionService = loginProtectionService;
        this.securityEventService = securityEventService;
    }

    @Operation(summary = "Registrar nuevo usuario", description = "Crea una cuenta nueva con contraseña cifrada en BCrypt.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Usuario registrado exitosamente", content = @Content(schema = @Schema(implementation = UserResponseDto.class))),
            @ApiResponse(responseCode = "409", description = "Correo electrónico ya registrado")
    })
    @PostMapping("/register")
    public ResponseEntity<UserResponseDto> registerUser(@Valid @RequestBody RegisterUserRequestDto request) {
        User user = authService.registerUser(request.fullName(), request.email(), request.password());
        securityEventService.record(user.getId(), user.getEmail(), "USER_REGISTERED", "New account registered");
        return ResponseEntity.status(HttpStatus.CREATED).body(toUserResponseDto(user));
    }

    @Operation(summary = "Iniciar sesión y obtener token JWT", description = "Valida credenciales con protección ante fuerza bruta (bloqueo 5 intentos / 5 min) y emite JWT con jti.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Autenticación exitosa y token emitido", content = @Content(schema = @Schema(implementation = UserResponseDto.class))),
            @ApiResponse(responseCode = "202", description = "Doble factor requerido (código OTP sandbox generado)"),
            @ApiResponse(responseCode = "401", description = "Credenciales incorrectas"),
            @ApiResponse(responseCode = "423", description = "Cuenta bloqueada temporalmente tras intentos fallidos")
    })
    @PostMapping("/login")
    public ResponseEntity<?> loginUser(@Valid @RequestBody LoginUserRequestDto request) {
        loginProtectionService.assertNotLocked(request.email());

        try {
            User user = authService.loginUser(request.email(), request.password());
            loginProtectionService.recordSuccess(request.email());
            String token = jwtTokenService.generateToken(user);
            securityEventService.record(user.getId(), user.getEmail(), "LOGIN_SUCCESS", "Authenticated with JWT issued");
            return ResponseEntity.ok(toUserResponseDto(user, token));
        } catch (TwoFactorRequiredException e) {
            loginProtectionService.recordSuccess(request.email());
            securityEventService.record(null, request.email(), "2FA_CHALLENGE", "Email OTP challenge issued (5m TTL)");
            return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of(
                    "requires2FA", true,
                    "simulatedCode", e.getSimulatedCode(),
                    "expiresInSeconds", 300,
                    "message", "A 6-digit code has been sent to your email."
            ));
        } catch (IllegalArgumentException e) {
            int failures = loginProtectionService.recordFailure(request.email());
            if (failures >= LoginProtectionService.MAX_FAILED_ATTEMPTS) {
                securityEventService.record(null, request.email(), "ACCOUNT_LOCKED",
                        "Account locked for 5 minutes after " + failures + " failed login attempts");
                return ResponseEntity.status(HttpStatus.LOCKED).body(Map.of(
                        "locked", true,
                        "detail", "Account temporarily locked for 5 minutes after 5 failed attempts."
                ));
            }
            securityEventService.record(null, request.email(), "LOGIN_FAILED",
                    "Invalid credentials (attempt " + failures + "/" + LoginProtectionService.MAX_FAILED_ATTEMPTS + ")");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of(
                    "detail", e.getMessage(),
                    "attempts", failures
            ));
        }
    }

    @Operation(summary = "Cerrar sesión y revocar JWT", description = "Agrega el identificador jti del token a la blacklist en memoria impidiendo su reutilización.")
    @PostMapping("/logout")
    public ResponseEntity<?> logout(
            @RequestHeader(value = "Authorization", required = false) String authHeader,
            @RequestBody(required = false) ValidateTokenRequestDto body
    ) {
        String rawToken = (body != null && body.token() != null && !body.token().isBlank())
                ? body.token()
                : authHeader;
        if (rawToken != null && !rawToken.isBlank()) {
            ValidateTokenResponseDto revoked = jwtTokenService.revokeToken(rawToken);
            if (revoked.valid()) {
                securityEventService.record(revoked.userId(), revoked.username(), "TOKEN_REVOKED",
                        "JWT session revoked on logout");
            }
        }
        return ResponseEntity.ok(Map.of("success", true, "message", "Session revoked."));
    }

    @Operation(summary = "Rotar / refrescar sesión JWT", description = "Valida el JWT actual, revoca el jti anterior y emite un token nuevo sin pedir contraseña nuevamente.")
    @PostMapping("/refresh")
    public ResponseEntity<?> refreshToken(
            @RequestHeader(value = "Authorization", required = false) String authHeader,
            @RequestBody(required = false) ValidateTokenRequestDto body
    ) {
        String rawToken = (body != null && body.token() != null && !body.token().isBlank())
                ? body.token()
                : authHeader;
        ValidateTokenResponseDto validation = jwtTokenService.validateToken(rawToken);
        if (!validation.valid() || validation.username() == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("detail", validation.message()));
        }

        User user = authService.getUserByEmail(validation.username()).orElse(null);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("detail", "User not found"));
        }

        jwtTokenService.revokeToken(rawToken);
        String nextToken = jwtTokenService.generateToken(user);
        securityEventService.record(user.getId(), user.getEmail(), "TOKEN_REFRESHED",
                "Rotated JWT token and invalidated previous jti");
        return ResponseEntity.ok(toUserResponseDto(user, nextToken));
    }

    @Operation(summary = "Validar e introspeccionar token JWT", description = "Verifica firma HMAC-SHA256, expiración y blacklist del token retornando sus claims RBAC.")
    @PostMapping("/validate-token")
    public ResponseEntity<ValidateTokenResponseDto> validateToken(@Valid @RequestBody ValidateTokenRequestDto request) {
        return ResponseEntity.ok(jwtTokenService.validateToken(request.token()));
    }

    @Operation(summary = "Listar eventos globales de seguridad IAM", description = "Retorna el historial reciente de eventos de autenticación, bloqueo, rotación y RBAC.")
    @GetMapping("/security-events")
    public ResponseEntity<List<SecurityEventResponseDto>> getSecurityEvents() {
        return ResponseEntity.ok(securityEventService.getRecentEvents(40));
    }

    @Operation(summary = "Listar eventos de seguridad por usuario", description = "Retorna la bitácora de actividad de sesión del usuario.")
    @GetMapping("/security-events/user/{userId}")
    public ResponseEntity<List<SecurityEventResponseDto>> getSecurityEventsByUser(@PathVariable Integer userId) {
        return ResponseEntity.ok(securityEventService.getEventsByUser(userId, 20));
    }

    @Operation(summary = "Solicitar recuperación de contraseña", description = "Genera un token de reseteo temporal.")
    @PostMapping("/forgot-password")
    public ResponseEntity<?> forgotPassword(@Valid @RequestBody ForgotPasswordRequestDto request) {
        String token = authService.generatePasswordResetToken(request.email());
        securityEventService.record(null, request.email(), "PASSWORD_RESET_REQUESTED", "Generated password reset token");
        if (sandboxReset) {
            return ResponseEntity.ok(Map.of("success", true, "token", token, "message", "Recovery link simulated in console."));
        }
        return ResponseEntity.ok(Map.of("success", true, "message", "Recovery instructions processed."));
    }

    @Operation(summary = "Restablecer contraseña con token", description = "Actualiza la contraseña utilizando un token válido de recuperación.")
    @PostMapping("/reset-password")
    public ResponseEntity<?> resetPassword(@Valid @RequestBody ResetPasswordRequestDto request) {
        authService.resetPassword(request.token(), request.newPassword());
        return ResponseEntity.ok(Map.of("success", true, "message", "Password successfully updated."));
    }

    @Operation(summary = "Habilitar autenticación de doble factor (2FA)", description = "Activa el OTP por correo electrónico para el usuario.")
    @PostMapping("/2fa/enable")
    public ResponseEntity<?> enable2FA(@Valid @RequestBody Enable2FARequestDto request) {
        authService.enable2FA(request.email());
        securityEventService.record(null, request.email(), "2FA_ENABLED", "Email OTP two-factor authentication enabled");
        return ResponseEntity.ok(Map.of("success", true, "message", "2FA has been enabled successfully via Email."));
    }

    @Operation(summary = "Consultar estado de 2FA", description = "Retorna si 2FA está activo para el usuario.")
    @GetMapping("/2fa/status/{email}")
    public ResponseEntity<?> get2FAStatus(@PathVariable String email) {
        return authService.getUserByEmail(email)
                .map(user -> ResponseEntity.ok(Map.of("enabled", Boolean.TRUE.equals(user.getIsTwoFactorEnabled()))))
                .orElse(ResponseEntity.notFound().build());
    }

    @Operation(summary = "Verificar código 2FA y completar login", description = "Valida el OTP de 6 dígitos y emite el JWT de sesión.")
    @PostMapping("/2fa/verify")
    public ResponseEntity<UserResponseDto> verify2FA(@Valid @RequestBody Verify2FARequestDto request) {
        User user = authService.verify2FA(request.email(), request.code());
        String token = jwtTokenService.generateToken(user);
        securityEventService.record(user.getId(), user.getEmail(), "2FA_VERIFIED", "Completed 2FA login challenge");
        return ResponseEntity.ok(toUserResponseDto(user, token));
    }

    @Operation(summary = "Reenviar código OTP 2FA", description = "Regenera un código OTP temporal de 6 dígitos con vigencia de 5 minutos.")
    @PostMapping("/2fa/resend")
    public ResponseEntity<?> resend2FA(@Valid @RequestBody Enable2FARequestDto request) {
        String code = authService.resend2FACode(request.email());
        return ResponseEntity.ok(Map.of(
                "requires2FA", true,
                "simulatedCode", code,
                "expiresInSeconds", 300,
                "message", "A new 6-digit verification code has been generated."
        ));
    }

    @Operation(summary = "Cambiar contraseña de usuario", description = "Permite cambiar la clave confirmando la contraseña actual.")
    @PutMapping("/change-password")
    public ResponseEntity<?> changePassword(@Valid @RequestBody ChangePasswordRequestDto request) {
        authService.changePassword(request.email(), request.currentPassword(), request.newPassword());
        securityEventService.record(null, request.email(), "PASSWORD_CHANGED", "User updated account password");
        return ResponseEntity.ok(Map.of("success", true, "message", "Password changed successfully."));
    }

    @Operation(summary = "Actualizar nombre del usuario", description = "Modifica el nombre completo registrado en IAM.")
    @PutMapping("/change-name")
    public ResponseEntity<?> changeName(@Valid @RequestBody ChangeNameRequestDto request) {
        authService.changeName(request.email(), request.newName());
        return ResponseEntity.ok(Map.of("success", true, "message", "Name changed successfully."));
    }

    @Operation(summary = "Deshabilitar autenticación 2FA", description = "Desactiva la verificación en dos pasos para el usuario.")
    @PostMapping("/2fa/disable")
    public ResponseEntity<?> disable2FA(@Valid @RequestBody Disable2FARequestDto request) {
        authService.disable2FA(request.email());
        securityEventService.record(null, request.email(), "2FA_DISABLED", "Two-factor authentication disabled");
        return ResponseEntity.ok(Map.of("success", true, "message", "2FA has been disabled."));
    }

    @Operation(summary = "Listar todos los usuarios", description = "Retorna las cuentas registradas con sus roles RBAC.")
    @GetMapping("/users")
    public ResponseEntity<List<UserResponseDto>> getAllUsers() {
        List<UserResponseDto> users = authService.getAllUsers().stream()
                .map(this::toUserResponseDto)
                .toList();
        return ResponseEntity.ok(users);
    }

    @Operation(summary = "Asignar rol a usuario", description = "Agrega un rol RBAC al conjunto de permisos del usuario.")
    @PostMapping("/assign-role")
    public ResponseEntity<UserResponseDto> assignRoleToUser(@Valid @RequestBody AssignRoleRequestDto request) {
        User user = authService.assignRoleToUser(request.userId(), request.roleName());
        securityEventService.record(user.getId(), user.getEmail(), "ROLE_ASSIGNED", "Granted " + request.roleName());
        return ResponseEntity.ok(toUserResponseDto(user));
    }

    @Operation(summary = "Revocar rol a usuario", description = "Remueve un rol RBAC del perfil del usuario.")
    @PostMapping("/revoke-role")
    public ResponseEntity<UserResponseDto> revokeRoleFromUser(@Valid @RequestBody AssignRoleRequestDto request) {
        User user = authService.revokeRoleFromUser(request.userId(), request.roleName());
        securityEventService.record(user.getId(), user.getEmail(), "ROLE_REVOKED", "Revoked " + request.roleName());
        return ResponseEntity.ok(toUserResponseDto(user));
    }

    @Operation(summary = "Verificar pertenencia de rol", description = "Comprueba si un usuario posee un rol específico.")
    @GetMapping("/users/{userId}/has-role/{roleName}")
    public ResponseEntity<Boolean> userHasRole(@PathVariable Integer userId, @PathVariable String roleName) {
        return ResponseEntity.ok(authService.userHasRole(userId, roleName));
    }

    private UserResponseDto toUserResponseDto(User user) {
        return toUserResponseDto(user, null);
    }

    private UserResponseDto toUserResponseDto(User user, String token) {
        List<String> roleNames = user.getRoles() == null ? List.of() :
                user.getRoles().stream().map(Role::getName).toList();
        return new UserResponseDto(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getCreatedAt(),
                token,
                roleNames
        );
    }
}
