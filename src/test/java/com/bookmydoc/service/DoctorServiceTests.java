package com.bookmydoc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.bookmydoc.dto.DoctorResponse;
import com.bookmydoc.entity.AppointmentStatus;
import com.bookmydoc.entity.Doctor;
import com.bookmydoc.exception.ResourceNotFoundException;
import com.bookmydoc.repository.AppointmentRepository;
import com.bookmydoc.repository.DoctorRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class DoctorServiceTests {

    // 2027-01-05T05:00:00Z equals 2027-01-05T10:30:00 in Asia/Kolkata.
    private static final Clock FIXED_CLINIC_CLOCK = Clock.fixed(
            Instant.parse("2027-01-05T05:00:00Z"),
            ZoneId.of("Asia/Kolkata")
    );

    @Mock
    private DoctorRepository doctorRepository;

    @Mock
    private AppointmentRepository appointmentRepository;

    private DoctorService doctorService;

    @BeforeEach
    void setUp() {
        doctorService = new DoctorService(doctorRepository, appointmentRepository, FIXED_CLINIC_CLOCK);
    }

    @Test
    void getDoctorsReturnsAllWhenSpecialtyIsNullOrBlank() {
        Doctor first = doctorWithId(7L, "Dr. Asha Nair", "Cardiology", "1200.00", 12);
        Doctor second = doctorWithId(8L, "Dr. Priya Kulkarni", "Dermatology", "800.00", 6);
        when(doctorRepository.findAll()).thenReturn(List.of(first, second));

        List<DoctorResponse> fromNull = doctorService.getDoctors(null);
        List<DoctorResponse> fromBlank = doctorService.getDoctors("   ");

        assertThat(fromNull).containsExactly(
                new DoctorResponse(7L, "Dr. Asha Nair", "Cardiology", new BigDecimal("1200.00"), 12),
                new DoctorResponse(8L, "Dr. Priya Kulkarni", "Dermatology", new BigDecimal("800.00"), 6)
        );
        assertThat(fromBlank).isEqualTo(fromNull);
        verify(doctorRepository, times(2)).findAll();
        verifyNoMoreInteractions(doctorRepository);
    }

    @Test
    void getDoctorsTrimsSpecialtyAndDelegatesToRepository() {
        Doctor cardiologist = doctorWithId(7L, "Dr. Asha Nair", "Cardiology", "1200.00", 12);
        when(doctorRepository.findBySpecialtyIgnoreCase("cardiology")).thenReturn(List.of(cardiologist));

        List<DoctorResponse> result = doctorService.getDoctors("  cardiology  ");

        assertThat(result).containsExactly(
                new DoctorResponse(7L, "Dr. Asha Nair", "Cardiology", new BigDecimal("1200.00"), 12)
        );
        verify(doctorRepository).findBySpecialtyIgnoreCase("cardiology");
        verifyNoMoreInteractions(doctorRepository);
    }

    @Test
    void getDoctorByIdMapsEntityToResponse() {
        Doctor doctor = doctorWithId(9L, "Dr. Vikram Rao", "Orthopedics", "1100.00", 10);
        when(doctorRepository.findById(9L)).thenReturn(Optional.of(doctor));

        DoctorResponse response = doctorService.getDoctorById(9L);

        assertThat(response).isEqualTo(
                new DoctorResponse(9L, "Dr. Vikram Rao", "Orthopedics", new BigDecimal("1100.00"), 10)
        );
        verify(doctorRepository).findById(9L);
        verifyNoMoreInteractions(doctorRepository);
    }

    @Test
    void getDoctorByIdThrowsWhenDoctorIsMissing() {
        when(doctorRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> doctorService.getDoctorById(99L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Doctor not found with id: 99");
        verify(doctorRepository).findById(99L);
        verifyNoMoreInteractions(doctorRepository);
    }

    @Test
    void getDoctorsWithSortDelegatesSortedRepositoryCalls() {
        Sort sort = Sort.by(Sort.Direction.ASC, "consultationFee");
        Doctor doctor = doctorWithId(7L, "Dr. Asha Nair", "Cardiology", "1200.00", 12);
        when(doctorRepository.findAll(sort)).thenReturn(List.of(doctor));
        when(doctorRepository.findBySpecialtyIgnoreCase("cardiology", sort)).thenReturn(List.of(doctor));

        assertThat(doctorService.getDoctors("   ", sort)).hasSize(1);
        assertThat(doctorService.getDoctors("  cardiology  ", sort)).hasSize(1);
        verify(doctorRepository).findAll(sort);
        verify(doctorRepository).findBySpecialtyIgnoreCase("cardiology", sort);
        verifyNoMoreInteractions(doctorRepository);
    }

    @Test
    void getDoctorsWithPageableDelegatesAndPreservesPageMetadata() {
        Pageable pageable = PageRequest.of(1, 2, Sort.by(Sort.Direction.DESC, "experienceYears"));
        Pageable filteredPageable = PageRequest.of(0, 2, Sort.by(Sort.Direction.DESC, "experienceYears"));
        Doctor doctor = doctorWithId(7L, "Dr. Asha Nair", "Cardiology", "1200.00", 12);
        when(doctorRepository.findAll(pageable)).thenReturn(new PageImpl<>(List.of(doctor), pageable, 5));
        when(doctorRepository.findBySpecialtyIgnoreCase("Cardiology", filteredPageable))
                .thenReturn(new PageImpl<>(List.of(doctor), filteredPageable, 2));

        Page<DoctorResponse> allPage = doctorService.getDoctors(null, pageable);
        Page<DoctorResponse> filteredPage = doctorService.getDoctors("  Cardiology  ", filteredPageable);

        assertThat(allPage.getTotalElements()).isEqualTo(5);
        assertThat(allPage.getTotalPages()).isEqualTo(3);
        assertThat(allPage.getNumber()).isEqualTo(1);
        assertThat(allPage.getSize()).isEqualTo(2);
        assertThat(allPage.getContent()).extracting(DoctorResponse::id).containsExactly(7L);
        assertThat(filteredPage.getTotalElements()).isEqualTo(2);
        assertThat(filteredPage.getTotalPages()).isEqualTo(1);
        verify(doctorRepository).findAll(pageable);
        verify(doctorRepository).findBySpecialtyIgnoreCase("Cardiology", filteredPageable);
        verifyNoMoreInteractions(doctorRepository);
    }

    @Test
    void getDoctorAvailabilityReturnsAllSixteenSlotsForFutureDay() {
        LocalDate futureDate = LocalDate.of(2027, 1, 6);
        when(doctorRepository.existsById(7L)).thenReturn(true);
        when(appointmentRepository.findAppointmentTimesByDoctorAndStatusInRange(
                7L, AppointmentStatus.BOOKED, futureDate.atTime(9, 0), futureDate.atTime(17, 0)
        )).thenReturn(List.of());

        List<LocalDateTime> slots = doctorService.getDoctorAvailability(7L, futureDate);

        assertThat(slots).hasSize(16);
        assertThat(slots.getFirst()).isEqualTo(LocalDateTime.of(2027, 1, 6, 9, 0));
        assertThat(slots.getLast()).isEqualTo(LocalDateTime.of(2027, 1, 6, 16, 30));
        assertThat(slots).isSorted();
        verify(appointmentRepository).findAppointmentTimesByDoctorAndStatusInRange(
                7L, AppointmentStatus.BOOKED, futureDate.atTime(9, 0), futureDate.atTime(17, 0)
        );
        verifyNoMoreInteractions(doctorRepository, appointmentRepository);
    }

    @Test
    void getDoctorAvailabilityExcludesPastCurrentAndBookedSlotsOnly() {
        // Clinic now is 2027-01-05T10:30:00 IST, so 10:30 is excluded and querying starts at 11:00.
        LocalDate today = LocalDate.of(2027, 1, 5);
        when(doctorRepository.existsById(7L)).thenReturn(true);
        when(appointmentRepository.findAppointmentTimesByDoctorAndStatusInRange(
                7L, AppointmentStatus.BOOKED, today.atTime(11, 0), today.atTime(17, 0)
        )).thenReturn(List.of(
                today.atTime(11, 30),
                today.atTime(12, 15),
                today.atTime(16, 30)
        ));

        List<LocalDateTime> slots = doctorService.getDoctorAvailability(7L, today);

        assertThat(slots).containsExactly(
                today.atTime(11, 0),
                today.atTime(12, 0),
                today.atTime(12, 30),
                today.atTime(13, 0),
                today.atTime(13, 30),
                today.atTime(14, 0),
                today.atTime(14, 30),
                today.atTime(15, 0),
                today.atTime(15, 30),
                today.atTime(16, 0)
        );
        verify(appointmentRepository).findAppointmentTimesByDoctorAndStatusInRange(
                7L, AppointmentStatus.BOOKED, today.atTime(11, 0), today.atTime(17, 0)
        );
        verifyNoMoreInteractions(doctorRepository, appointmentRepository);
    }

    @Test
    void getDoctorAvailabilityReturnsEmptyListForPastDayWithoutQueryingAppointments() {
        LocalDate pastDate = LocalDate.of(2027, 1, 4);
        when(doctorRepository.existsById(7L)).thenReturn(true);

        List<LocalDateTime> slots = doctorService.getDoctorAvailability(7L, pastDate);

        assertThat(slots).isEmpty();
        verify(doctorRepository).existsById(7L);
        verifyNoMoreInteractions(doctorRepository, appointmentRepository);
    }

    @Test
    void getDoctorAvailabilityThrowsWhenDoctorIsMissing() {
        when(doctorRepository.existsById(99L)).thenReturn(false);

        assertThatThrownBy(() -> doctorService.getDoctorAvailability(99L, LocalDate.of(2027, 1, 6)))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Doctor not found with id: 99");
        verify(doctorRepository).existsById(99L);
        verifyNoMoreInteractions(doctorRepository, appointmentRepository);
    }

    private static Doctor doctorWithId(Long id, String name, String specialty, String fee, int experienceYears) {
        Doctor doctor = new Doctor(name, specialty, new BigDecimal(fee), experienceYears);
        ReflectionTestUtils.setField(doctor, "id", id);
        return doctor;
    }
}
