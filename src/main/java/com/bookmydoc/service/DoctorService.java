package com.bookmydoc.service;

import com.bookmydoc.dto.DoctorResponse;
import com.bookmydoc.entity.Doctor;
import com.bookmydoc.exception.ResourceNotFoundException;
import com.bookmydoc.repository.DoctorRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class DoctorService {

    private final DoctorRepository doctorRepository;

    public DoctorService(DoctorRepository doctorRepository) {
        this.doctorRepository = doctorRepository;
    }

    public List<DoctorResponse> getDoctors(String specialty) {
        List<Doctor> doctors = (specialty == null || specialty.isBlank())
                ? doctorRepository.findAll()
                : doctorRepository.findBySpecialtyIgnoreCase(specialty.trim());
        return doctors.stream()
                .map(this::toResponse)
                .toList();
    }

    public DoctorResponse getDoctorById(Long id) {
        Doctor doctor = doctorRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Doctor not found with id: " + id));
        return toResponse(doctor);
    }

    private DoctorResponse toResponse(Doctor doctor) {
        return new DoctorResponse(
                doctor.getId(),
                doctor.getName(),
                doctor.getSpecialty(),
                doctor.getConsultationFee(),
                doctor.getExperienceYears()
        );
    }
}
