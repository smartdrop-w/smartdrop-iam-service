package com.smart.drop.iam.application.services;

import com.smart.drop.iam.domain.exceptions.AccountLockedException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Pruebas Unitarias - Protección contra Fuerza Bruta en Login")
class LoginProtectionServiceTest {

    @Test
    @DisplayName("Debe bloquear la cuenta al 5to intento fallido y limpiar contador tras éxito")
    void shouldLockAfterFiveFailedAttempts() {
        LoginProtectionService service = new LoginProtectionService();
        String email = "demo@smartdrop.io";

        for (int i = 1; i < LoginProtectionService.MAX_FAILED_ATTEMPTS; i++) {
            assertThat(service.recordFailure(email)).isEqualTo(i);
            service.assertNotLocked(email);
        }

        assertThat(service.recordFailure(email)).isEqualTo(LoginProtectionService.MAX_FAILED_ATTEMPTS);
        assertThatThrownBy(() -> service.assertNotLocked(email))
                .isInstanceOf(AccountLockedException.class);

        service.recordSuccess(email);
        service.assertNotLocked(email);
    }
}
