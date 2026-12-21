package com.bookmydoc.service;

import com.bookmydoc.dto.AppointmentResponse;
import com.bookmydoc.dto.BookAppointmentRequest;
import com.bookmydoc.entity.Appointment;
import com.bookmydoc.entity.AppointmentStatus;
import com.bookmydoc.entity.Doctor;
import com.bookmydoc.entity.Patient;
import com.bookmydoc.exception.BookingConflictException;
import com.bookmydoc.exception.InvalidAppointmentTimeException;
import com.bookmydoc.exception.ResourceNotFoundException;
import com.bookmydoc.repository.AppointmentRepository;
import com.bookmydoc.repository.DoctorRepository;
import com.bookmydoc.repository.PatientRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AppointmentService {

    private static final String UNIQUE_VIOLATION_SQL_STATE = "23505";
    private static final String BOOKED_SLOT_CONSTRAINT = "uq_doctor_booked_slot";

    private final AppointmentRepository appointmentRepository;
    private final DoctorRepository doctorRepository;
    private final PatientRepository patientRepository;
    private final Clock clinicClock;

    public AppointmentService(
            AppointmentRepository appointmentRepository,
            DoctorRepository doctorRepository,
            PatientRepository patientRepository,
            Clock clinicClock
    ) {
        this.appointmentRepository = appointmentRepository;
        this.doctorRepository = doctorRepository;
        this.patientRepository = patientRepository;
        this.clinicClock = clinicClock;
    }

    @Transactional
    public AppointmentResponse bookAppointment(BookAppointmentRequest request) {
        LocalDateTime now = LocalDateTime.now(clinicClock);
        if (!request.appointmentTime().isAfter(now)) {
            throw new InvalidAppointmentTimeException("Appointment time must be in the future.");
        }

        Doctor doctor = doctorRepository.findById(request.doctorId())
                .orElseThrow(() -> new ResourceNotFoundException("Doctor not found with id: " + request.doctorId()));
        Patient patient = patientRepository.findById(request.patientId())
                .orElseThrow(() -> new ResourceNotFoundException("Patient not found with id: " + request.patientId()));

        Appointment appointment = new Appointment(
                doctor,
                patient,
                request.appointmentTime(),
                AppointmentStatus.BOOKED
        );

        try {
            // Flush inside the transaction so uq_doctor_booked_slot violations are translated before commit.
            Appointment saved = appointmentRepository.saveAndFlush(appointment);
            return toResponse(saved);
        } catch (DataIntegrityViolationException ex) {
            if (isBookedSlotConflict(ex)) {
                throw new BookingConflictException("Selected doctor slot is already booked.", ex);
            }
            throw ex;
        }
    }

    @Transactional(readOnly = true)
    public List<AppointmentResponse> getPatientAppointments(Long patientId) {
        return appointmentRepository.findByPatientIdOrderByAppointmentTimeDesc(patientId).stream()
                .map(AppointmentService::toResponse)
                .toList();
    }

    @Transactional
    public AppointmentResponse cancelAppointment(Long appointmentId) {
        Appointment appointment = appointmentRepository.findById(appointmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Appointment not found with id: " + appointmentId));
        appointment.cancel();
        // Rely on JPA dirty checking within the active transaction instead of calling save().
        return toResponse(appointment);
    }

    private static boolean isBookedSlotConflict(DataIntegrityViolationException ex) {
        Throwable cause = ex.getCause();
        while (cause != null) {
            if (cause instanceof ConstraintViolationException cve
                    && UNIQUE_VIOLATION_SQL_STATE.equals(cve.getSQLState())
                    && BOOKED_SLOT_CONSTRAINT.equals(cve.getConstraintName())) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }

    private static AppointmentResponse toResponse(Appointment appointment) {
        return new AppointmentResponse(
                appointment.getId(),
                appointment.getDoctor().getId(),
                appointment.getPatient().getId(),
                appointment.getAppointmentTime(),
                appointment.getStatus(),
                appointment.getCreatedAt()
        );
    }
}
