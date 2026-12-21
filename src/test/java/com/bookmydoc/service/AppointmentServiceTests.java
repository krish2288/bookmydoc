package com.bookmydoc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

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
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class AppointmentServiceTests {

    // 2027-01-10T04:30:00Z equals 2027-01-10T10:00:00 in Asia/Kolkata.
    private static final Clock FIXED_CLINIC_CLOCK = Clock.fixed(
            Instant.parse("2027-01-10T04:30:00Z"),
            ZoneId.of("Asia/Kolkata")
    );
    private static final Long DOCTOR_ID = 101L;
    private static final Long PATIENT_ID = 202L;
    private static final LocalDateTime FUTURE_SLOT = LocalDateTime.of(2027, 1, 10, 10, 0, 1);

    @Mock
    private AppointmentRepository appointmentRepository;

    @Mock
    private DoctorRepository doctorRepository;

    @Mock
    private PatientRepository patientRepository;

    private AppointmentService appointmentService;

    @BeforeEach
    void setUp() {
        appointmentService = new AppointmentService(
                appointmentRepository,
                doctorRepository,
                patientRepository,
                FIXED_CLINIC_CLOCK
        );
    }

    @Test
    void bookAppointmentSavesBookedAppointmentAndReturnsResponse() {
        Doctor doctor = doctorWithId(DOCTOR_ID);
        Patient patient = patientWithId(PATIENT_ID);
        Instant createdAt = Instant.parse("2027-01-10T04:30:05Z");
        when(doctorRepository.findById(DOCTOR_ID)).thenReturn(Optional.of(doctor));
        when(patientRepository.findById(PATIENT_ID)).thenReturn(Optional.of(patient));
        when(appointmentRepository.saveAndFlush(any(Appointment.class))).thenAnswer(invocation -> {
            Appointment entity = invocation.getArgument(0);
            ReflectionTestUtils.setField(entity, "id", 303L);
            ReflectionTestUtils.setField(entity, "createdAt", createdAt);
            return entity;
        });

        AppointmentResponse response = appointmentService.bookAppointment(
                new BookAppointmentRequest(DOCTOR_ID, PATIENT_ID, FUTURE_SLOT)
        );

        assertThat(response).isEqualTo(
                new AppointmentResponse(303L, DOCTOR_ID, PATIENT_ID, FUTURE_SLOT, AppointmentStatus.BOOKED, createdAt)
        );
        ArgumentCaptor<Appointment> captor = ArgumentCaptor.forClass(Appointment.class);
        verify(appointmentRepository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(AppointmentStatus.BOOKED);
        assertThat(captor.getValue().getDoctor()).isSameAs(doctor);
        assertThat(captor.getValue().getPatient()).isSameAs(patient);
        assertThat(captor.getValue().getAppointmentTime()).isEqualTo(FUTURE_SLOT);
        verifyNoMoreInteractions(doctorRepository, patientRepository, appointmentRepository);
    }

    @Test
    void bookAppointmentTranslatesBookedSlotUniqueViolationToConflict() {
        when(doctorRepository.findById(DOCTOR_ID)).thenReturn(Optional.of(doctorWithId(DOCTOR_ID)));
        when(patientRepository.findById(PATIENT_ID)).thenReturn(Optional.of(patientWithId(PATIENT_ID)));
        DataIntegrityViolationException violation = dataIntegrityViolation("23505", "uq_doctor_booked_slot");
        when(appointmentRepository.saveAndFlush(any(Appointment.class))).thenThrow(violation);

        assertThatThrownBy(() -> appointmentService.bookAppointment(
                new BookAppointmentRequest(DOCTOR_ID, PATIENT_ID, FUTURE_SLOT)
        ))
                .isInstanceOf(BookingConflictException.class)
                .hasMessage("Selected doctor slot is already booked.")
                .hasCause(violation);
    }

    @Test
    void bookAppointmentRejectsPastTimeInClinicTimezone() {
        // 09:59:59 IST is in the past even though it is after 04:30:00 UTC.
        LocalDateTime pastInClinicZone = LocalDateTime.of(2027, 1, 10, 9, 59, 59);

        assertThatThrownBy(() -> appointmentService.bookAppointment(
                new BookAppointmentRequest(DOCTOR_ID, PATIENT_ID, pastInClinicZone)
        ))
                .isInstanceOf(InvalidAppointmentTimeException.class)
                .hasMessage("Appointment time must be in the future.");
        verifyNoInteractions(doctorRepository, patientRepository, appointmentRepository);
    }

    @Test
    void bookAppointmentRejectsTimeEqualToNow() {
        LocalDateTime nowInClinicZone = LocalDateTime.of(2027, 1, 10, 10, 0, 0);

        assertThatThrownBy(() -> appointmentService.bookAppointment(
                new BookAppointmentRequest(DOCTOR_ID, PATIENT_ID, nowInClinicZone)
        ))
                .isInstanceOf(InvalidAppointmentTimeException.class)
                .hasMessage("Appointment time must be in the future.");
        verifyNoInteractions(doctorRepository, patientRepository, appointmentRepository);
    }

    @Test
    void bookAppointmentRejectsMissingDoctor() {
        when(doctorRepository.findById(DOCTOR_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> appointmentService.bookAppointment(
                new BookAppointmentRequest(DOCTOR_ID, PATIENT_ID, FUTURE_SLOT)
        ))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Doctor not found with id: " + DOCTOR_ID);
        verifyNoInteractions(patientRepository, appointmentRepository);
    }

    @Test
    void bookAppointmentRejectsMissingPatient() {
        when(doctorRepository.findById(DOCTOR_ID)).thenReturn(Optional.of(doctorWithId(DOCTOR_ID)));
        when(patientRepository.findById(PATIENT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> appointmentService.bookAppointment(
                new BookAppointmentRequest(DOCTOR_ID, PATIENT_ID, FUTURE_SLOT)
        ))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Patient not found with id: " + PATIENT_ID);
        verifyNoInteractions(appointmentRepository);
    }

    @Test
    void bookAppointmentPropagatesUnrelatedIntegrityViolations() {
        when(doctorRepository.findById(DOCTOR_ID)).thenReturn(Optional.of(doctorWithId(DOCTOR_ID)));
        when(patientRepository.findById(PATIENT_ID)).thenReturn(Optional.of(patientWithId(PATIENT_ID)));

        DataIntegrityViolationException differentConstraint = dataIntegrityViolation("23505", "uq_other_constraint");
        when(appointmentRepository.saveAndFlush(any(Appointment.class))).thenThrow(differentConstraint);

        assertThatThrownBy(() -> appointmentService.bookAppointment(
                new BookAppointmentRequest(DOCTOR_ID, PATIENT_ID, FUTURE_SLOT)
        )).isSameAs(differentConstraint);

        DataIntegrityViolationException differentSqlState = dataIntegrityViolation("23503", "uq_doctor_booked_slot");
        when(appointmentRepository.saveAndFlush(any(Appointment.class))).thenThrow(differentSqlState);

        assertThatThrownBy(() -> appointmentService.bookAppointment(
                new BookAppointmentRequest(DOCTOR_ID, PATIENT_ID, FUTURE_SLOT)
        )).isSameAs(differentSqlState);
    }

    @Test
    void getPatientAppointmentsReturnsMappedHistoryInRepositoryOrder() {
        Doctor doctor = doctorWithId(DOCTOR_ID);
        Patient patient = patientWithId(PATIENT_ID);
        LocalDateTime earlier = LocalDateTime.of(2027, 1, 10, 11, 0);
        LocalDateTime later = LocalDateTime.of(2027, 1, 11, 15, 30);
        Instant firstCreated = Instant.parse("2027-01-10T04:31:00Z");
        Instant secondCreated = Instant.parse("2027-01-10T04:32:00Z");
        Appointment cancelled = appointmentWithId(301L, doctor, patient, earlier, AppointmentStatus.CANCELLED, firstCreated);
        Appointment booked = appointmentWithId(302L, doctor, patient, later, AppointmentStatus.BOOKED, secondCreated);
        when(appointmentRepository.findByPatientIdOrderByAppointmentTimeDesc(PATIENT_ID))
                .thenReturn(List.of(booked, cancelled));

        List<AppointmentResponse> history = appointmentService.getPatientAppointments(PATIENT_ID);

        assertThat(history).containsExactly(
                new AppointmentResponse(302L, DOCTOR_ID, PATIENT_ID, later, AppointmentStatus.BOOKED, secondCreated),
                new AppointmentResponse(301L, DOCTOR_ID, PATIENT_ID, earlier, AppointmentStatus.CANCELLED, firstCreated)
        );
        verify(appointmentRepository).findByPatientIdOrderByAppointmentTimeDesc(PATIENT_ID);
        verifyNoInteractions(doctorRepository, patientRepository);
        verifyNoMoreInteractions(appointmentRepository);
    }

    @Test
    void getPatientAppointmentsReturnsEmptyListWhenNoHistoryExists() {
        when(appointmentRepository.findByPatientIdOrderByAppointmentTimeDesc(PATIENT_ID))
                .thenReturn(List.of());

        assertThat(appointmentService.getPatientAppointments(PATIENT_ID)).isEmpty();
        verify(appointmentRepository).findByPatientIdOrderByAppointmentTimeDesc(PATIENT_ID);
        verifyNoInteractions(doctorRepository, patientRepository);
        verifyNoMoreInteractions(appointmentRepository);
    }

    @Test
    void cancelAppointmentTransitionsStatusWithoutCallingSaveOrDelete() {
        Instant createdAt = Instant.parse("2027-01-10T04:30:05Z");
        Appointment appointment = appointmentWithId(
                303L,
                doctorWithId(DOCTOR_ID),
                patientWithId(PATIENT_ID),
                FUTURE_SLOT,
                AppointmentStatus.BOOKED,
                createdAt
        );
        when(appointmentRepository.findById(303L)).thenReturn(Optional.of(appointment));

        AppointmentResponse response = appointmentService.cancelAppointment(303L);

        assertThat(response).isEqualTo(
                new AppointmentResponse(303L, DOCTOR_ID, PATIENT_ID, FUTURE_SLOT, AppointmentStatus.CANCELLED, createdAt)
        );
        assertThat(appointment.getStatus()).isEqualTo(AppointmentStatus.CANCELLED);
        verify(appointmentRepository).findById(303L);
        verifyNoMoreInteractions(appointmentRepository);
        verifyNoInteractions(doctorRepository, patientRepository);
    }

    @Test
    void cancelAppointmentThrowsWhenAppointmentIsMissing() {
        when(appointmentRepository.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> appointmentService.cancelAppointment(999L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Appointment not found with id: 999");
        verify(appointmentRepository).findById(999L);
        verifyNoMoreInteractions(appointmentRepository);
        verifyNoInteractions(doctorRepository, patientRepository);
    }

    @Test
    void cancelAppointmentIsIdempotentWhenAlreadyCancelled() {
        Instant createdAt = Instant.parse("2027-01-10T04:30:05Z");
        Appointment appointment = appointmentWithId(
                304L,
                doctorWithId(DOCTOR_ID),
                patientWithId(PATIENT_ID),
                FUTURE_SLOT,
                AppointmentStatus.CANCELLED,
                createdAt
        );
        when(appointmentRepository.findById(304L)).thenReturn(Optional.of(appointment));

        AppointmentResponse response = appointmentService.cancelAppointment(304L);

        assertThat(response.status()).isEqualTo(AppointmentStatus.CANCELLED);
        assertThat(appointment.getStatus()).isEqualTo(AppointmentStatus.CANCELLED);
        verify(appointmentRepository).findById(304L);
        verifyNoMoreInteractions(appointmentRepository);
        verifyNoInteractions(doctorRepository, patientRepository);
    }

    private static Appointment appointmentWithId(
            Long id,
            Doctor doctor,
            Patient patient,
            LocalDateTime slot,
            AppointmentStatus status,
            Instant createdAt
    ) {
        Appointment appointment = new Appointment(doctor, patient, slot, status);
        ReflectionTestUtils.setField(appointment, "id", id);
        ReflectionTestUtils.setField(appointment, "createdAt", createdAt);
        return appointment;
    }

    private static DataIntegrityViolationException dataIntegrityViolation(String sqlState, String constraintName) {
        SQLException sqlException = new SQLException("constraint violation", sqlState);
        ConstraintViolationException cve = new ConstraintViolationException(
                "constraint violation",
                sqlException,
                constraintName
        );
        return new DataIntegrityViolationException("data integrity violation", cve);
    }

    private static Doctor doctorWithId(Long id) {
        Doctor doctor = new Doctor("Dr. Test Doctor", "Cardiology", new BigDecimal("1000.00"), 8);
        ReflectionTestUtils.setField(doctor, "id", id);
        return doctor;
    }

    private static Patient patientWithId(Long id) {
        Patient patient = new Patient("Test Patient", "+1-555-0199", "patient.test@example.com");
        ReflectionTestUtils.setField(patient, "id", id);
        return patient;
    }
}
