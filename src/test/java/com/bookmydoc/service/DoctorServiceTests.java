package com.bookmydoc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.bookmydoc.dto.DoctorResponse;
import com.bookmydoc.entity.Doctor;
import com.bookmydoc.exception.ResourceNotFoundException;
import com.bookmydoc.repository.DoctorRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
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

    @Mock
    private DoctorRepository doctorRepository;

    @InjectMocks
    private DoctorService doctorService;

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

    private static Doctor doctorWithId(Long id, String name, String specialty, String fee, int experienceYears) {
        Doctor doctor = new Doctor(name, specialty, new BigDecimal(fee), experienceYears);
        ReflectionTestUtils.setField(doctor, "id", id);
        return doctor;
    }
}
