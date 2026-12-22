package com.bookmydoc.service;

import com.bookmydoc.dto.DoctorAppointmentCountResponse;
import com.bookmydoc.entity.AppointmentStatus;
import com.bookmydoc.repository.DoctorAppointmentCountRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class DoctorAppointmentCountService {

    private final DoctorAppointmentCountRepository doctorAppointmentCountRepository;

    public DoctorAppointmentCountService(DoctorAppointmentCountRepository doctorAppointmentCountRepository) {
        this.doctorAppointmentCountRepository = doctorAppointmentCountRepository;
    }

    public List<DoctorAppointmentCountResponse> getDoctorAppointmentCounts() {
        return doctorAppointmentCountRepository.findDoctorAppointmentCounts(AppointmentStatus.BOOKED);
    }
}
