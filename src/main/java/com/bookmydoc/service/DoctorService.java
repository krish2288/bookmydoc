package com.bookmydoc.service;

import com.bookmydoc.dto.DoctorResponse;
import com.bookmydoc.entity.Doctor;
import com.bookmydoc.exception.ResourceNotFoundException;
import com.bookmydoc.repository.DoctorRepository;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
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
        String normalized = normalizeSpecialty(specialty);
        List<Doctor> doctors = (normalized == null)
                ? doctorRepository.findAll()
                : doctorRepository.findBySpecialtyIgnoreCase(normalized);
        return doctors.stream()
                .map(this::toResponse)
                .toList();
    }

    public List<DoctorResponse> getDoctors(String specialty, Sort sort) {
        String normalized = normalizeSpecialty(specialty);
        List<Doctor> doctors = (normalized == null)
                ? doctorRepository.findAll(sort)
                : doctorRepository.findBySpecialtyIgnoreCase(normalized, sort);
        return doctors.stream()
                .map(this::toResponse)
                .toList();
    }

    public Page<DoctorResponse> getDoctors(String specialty, Pageable pageable) {
        String normalized = normalizeSpecialty(specialty);
        Page<Doctor> doctors = (normalized == null)
                ? doctorRepository.findAll(pageable)
                : doctorRepository.findBySpecialtyIgnoreCase(normalized, pageable);
        return doctors.map(this::toResponse);
    }

    public DoctorResponse getDoctorById(Long id) {
        Doctor doctor = doctorRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Doctor not found with id: " + id));
        return toResponse(doctor);
    }

    private static String normalizeSpecialty(String specialty) {
        return (specialty == null || specialty.isBlank()) ? null : specialty.trim();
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
