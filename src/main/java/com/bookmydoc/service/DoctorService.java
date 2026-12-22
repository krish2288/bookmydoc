package com.bookmydoc.service;

import com.bookmydoc.dto.DoctorResponse;
import com.bookmydoc.entity.AppointmentStatus;
import com.bookmydoc.entity.Doctor;
import com.bookmydoc.exception.ResourceNotFoundException;
import com.bookmydoc.repository.AppointmentRepository;
import com.bookmydoc.repository.DoctorRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class DoctorService {

    private static final LocalTime WORKING_START = LocalTime.of(9, 0);
    private static final LocalTime WORKING_END = LocalTime.of(17, 0);
    private static final int SLOT_INTERVAL_MINUTES = 30;

    private final DoctorRepository doctorRepository;
    private final AppointmentRepository appointmentRepository;
    private final Clock clinicClock;

    public DoctorService(
            DoctorRepository doctorRepository,
            AppointmentRepository appointmentRepository,
            Clock clinicClock
    ) {
        this.doctorRepository = doctorRepository;
        this.appointmentRepository = appointmentRepository;
        this.clinicClock = clinicClock;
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

    public List<LocalDateTime> getDoctorAvailability(Long doctorId, LocalDate date) {
        if (!doctorRepository.existsById(doctorId)) {
            throw new ResourceNotFoundException("Doctor not found with id: " + doctorId);
        }
        LocalDateTime now = LocalDateTime.now(clinicClock);
        LocalDateTime rangeStart = date.atTime(WORKING_START);
        LocalDateTime rangeEnd = date.atTime(WORKING_END);
        // Advance past non-future slots before querying so past days skip the appointments lookup.
        LocalDateTime firstFutureSlot = rangeStart;
        while (firstFutureSlot.isBefore(rangeEnd) && !firstFutureSlot.isAfter(now)) {
            firstFutureSlot = firstFutureSlot.plusMinutes(SLOT_INTERVAL_MINUTES);
        }
        if (!firstFutureSlot.isBefore(rangeEnd)) {
            return List.of();
        }
        Set<LocalDateTime> bookedTimes = new HashSet<>(
                appointmentRepository.findAppointmentTimesByDoctorAndStatusInRange(
                        doctorId, AppointmentStatus.BOOKED, firstFutureSlot, rangeEnd
                )
        );
        List<LocalDateTime> available = new ArrayList<>();
        for (LocalDateTime slot = firstFutureSlot; slot.isBefore(rangeEnd); slot = slot.plusMinutes(SLOT_INTERVAL_MINUTES)) {
            if (!bookedTimes.contains(slot)) {
                available.add(slot);
            }
        }
        return available;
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
