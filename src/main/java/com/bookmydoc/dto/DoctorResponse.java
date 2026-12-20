package com.bookmydoc.dto;

import java.math.BigDecimal;

public record DoctorResponse(
        Long id,
        String name,
        String specialty,
        BigDecimal consultationFee,
        Integer experienceYears
) {
}
