package com.bookmydoc.controller;

import com.bookmydoc.dto.DoctorAppointmentCountResponse;
import com.bookmydoc.service.DoctorAppointmentCountService;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/doctors")
public class DoctorAppointmentCountController {

    private final DoctorAppointmentCountService doctorAppointmentCountService;

    public DoctorAppointmentCountController(DoctorAppointmentCountService doctorAppointmentCountService) {
        this.doctorAppointmentCountService = doctorAppointmentCountService;
    }

    @GetMapping("/appointment-counts")
    public List<DoctorAppointmentCountResponse> getDoctorAppointmentCounts() {
        return doctorAppointmentCountService.getDoctorAppointmentCounts();
    }
}
