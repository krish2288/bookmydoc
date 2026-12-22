package com.bookmydoc.dto;

public record DoctorAppointmentCountResponse(
        Long doctorId,
        String doctorName,
        Long appointmentCount
) {
}
