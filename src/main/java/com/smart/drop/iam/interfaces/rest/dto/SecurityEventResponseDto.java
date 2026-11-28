package com.smart.drop.iam.interfaces.rest.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;

@Schema(description = "Evento de trazabilidad de seguridad e identidad en IAM")
public record SecurityEventResponseDto(
        long eventId,
        Integer userId,
        String email,
        String eventType,
        String detail,
        LocalDateTime timestamp
) {
}
