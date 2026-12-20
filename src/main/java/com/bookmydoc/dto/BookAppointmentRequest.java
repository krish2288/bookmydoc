package com.bookmydoc.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.LocalDateTime;

public record BookAppointmentRequest(
        @NotNull @Positive Long doctorId,
        @NotNull @Positive Long patientId,
        @NotNull LocalDateTime appointmentTime
) {
}
