package com.bookmydoc.dto;

import com.bookmydoc.entity.AppointmentStatus;
import java.time.Instant;
import java.time.LocalDateTime;

public record AppointmentResponse(
        Long id,
        Long doctorId,
        Long patientId,
        LocalDateTime appointmentTime,
        AppointmentStatus status,
        Instant createdAt
) {
}
