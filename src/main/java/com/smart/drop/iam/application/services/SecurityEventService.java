package com.smart.drop.iam.application.services;

import com.smart.drop.iam.interfaces.rest.dto.SecurityEventResponseDto;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Bitácora circular en memoria para eventos de seguridad e identidad (QA-06 / QA-07).
 */
@Service
public class SecurityEventService {

    private static final int MAX_EVENTS = 200;

    private final Deque<SecurityEventResponseDto> events = new ConcurrentLinkedDeque<>();
    private final AtomicLong sequence = new AtomicLong(1);

    public SecurityEventService() {
        record(null, "system@smartdrop.io", "RBAC_POLICY_VERIFIED", "Initialized RBAC roles and protection thresholds");
        record(null, "system@smartdrop.io", "TOKEN_SIGNING_READY", "HMAC-SHA256 JWT signing & jti blacklist active");
    }

    public SecurityEventResponseDto record(Integer userId, String email, String eventType, String detail) {
        SecurityEventResponseDto event = new SecurityEventResponseDto(
                sequence.getAndIncrement(),
                userId,
                email,
                eventType,
                detail,
                LocalDateTime.now()
        );
        events.addFirst(event);
        while (events.size() > MAX_EVENTS) {
            events.pollLast();
        }
        return event;
    }

    public List<SecurityEventResponseDto> getRecentEvents(int limit) {
        int safeLimit = Math.max(1, limit);
        List<SecurityEventResponseDto> result = new ArrayList<>();
        for (SecurityEventResponseDto event : events) {
            result.add(event);
            if (result.size() >= safeLimit) {
                break;
            }
        }
        return result;
    }

    public List<SecurityEventResponseDto> getEventsByUser(Integer userId, int limit) {
        int safeLimit = Math.max(1, limit);
        List<SecurityEventResponseDto> result = new ArrayList<>();
        for (SecurityEventResponseDto event : events) {
            if (userId != null && userId.equals(event.userId())) {
                result.add(event);
                if (result.size() >= safeLimit) {
                    break;
                }
            }
        }
        return result;
    }
}
