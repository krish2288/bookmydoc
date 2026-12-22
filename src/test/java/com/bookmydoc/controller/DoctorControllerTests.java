package com.bookmydoc.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookmydoc.dto.DoctorResponse;
import com.bookmydoc.exception.ResourceNotFoundException;
import com.bookmydoc.service.DoctorService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(DoctorController.class)
class DoctorControllerTests {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DoctorService doctorService;

    @Test
    void getDoctorsReturnsAllDoctorsWhenSpecialtyIsAbsent() throws Exception {
        when(doctorService.getDoctors(null)).thenReturn(List.of(
                new DoctorResponse(7L, "Dr. Asha Nair", "Cardiology", new BigDecimal("1200.00"), 12),
                new DoctorResponse(9L, "Dr. Priya Kulkarni", "Dermatology", new BigDecimal("800.00"), 6)
        ));

        mockMvc.perform(get("/doctors"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(7))
                .andExpect(jsonPath("$[0].name").value("Dr. Asha Nair"))
                .andExpect(jsonPath("$[0].specialty").value("Cardiology"))
                .andExpect(jsonPath("$[0].consultationFee").value(1200.00))
                .andExpect(jsonPath("$[0].experienceYears").value(12))
                .andExpect(jsonPath("$[1].id").value(9));
        verify(doctorService).getDoctors(null);
    }

    @Test
    void getDoctorsPassesOptionalSpecialtyFilter() throws Exception {
        when(doctorService.getDoctors("cardiology")).thenReturn(List.of(
                new DoctorResponse(7L, "Dr. Asha Nair", "Cardiology", new BigDecimal("1200.00"), 12)
        ));

        mockMvc.perform(get("/doctors").param("specialty", "cardiology"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].specialty").value("Cardiology"));
        verify(doctorService).getDoctors("cardiology");
    }

    @Test
    void getDoctorByIdReturnsDoctor() throws Exception {
        when(doctorService.getDoctorById(7L)).thenReturn(
                new DoctorResponse(7L, "Dr. Asha Nair", "Cardiology", new BigDecimal("1200.00"), 12)
        );

        mockMvc.perform(get("/doctors/7"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.name").value("Dr. Asha Nair"))
                .andExpect(jsonPath("$.specialty").value("Cardiology"))
                .andExpect(jsonPath("$.consultationFee").value(1200.00))
                .andExpect(jsonPath("$.experienceYears").value(12));
        verify(doctorService).getDoctorById(7L);
    }

    @Test
    void getDoctorByIdReturnsNotFoundProblemDetailWhenMissing() throws Exception {
        when(doctorService.getDoctorById(99L))
                .thenThrow(new ResourceNotFoundException("Doctor not found with id: 99"));

        mockMvc.perform(get("/doctors/99"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.detail").value("Doctor not found with id: 99"));
        verify(doctorService).getDoctorById(99L);
    }

    @Test
    void getDoctorByIdReturnsBadRequestForMalformedId() throws Exception {
        mockMvc.perform(get("/doctors/not-a-number"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value("Invalid value for parameter 'id'."))
                .andExpect(jsonPath("$.detail", not(containsString("not-a-number"))));
        verifyNoInteractions(doctorService);
    }

    @Test
    void getDoctorsReturnsPaginatedArrayWithMetadataHeadersAndTieBreaker() throws Exception {
        Pageable expected = PageRequest.of(
                0,
                2,
                Sort.by(Sort.Order.desc("experienceYears"), Sort.Order.asc("id"))
        );
        when(doctorService.getDoctors("Cardiology", expected)).thenReturn(new PageImpl<>(
                List.of(new DoctorResponse(7L, "Dr. Asha Nair", "Cardiology", new BigDecimal("1200.00"), 12)),
                expected,
                5
        ));

        mockMvc.perform(get("/doctors")
                        .param("specialty", "Cardiology")
                        .param("page", "0")
                        .param("size", "2")
                        .param("sort", "experienceYears,desc"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string("X-Total-Count", "5"))
                .andExpect(header().string("X-Total-Pages", "3"))
                .andExpect(header().string("X-Page", "0"))
                .andExpect(header().string("X-Page-Size", "2"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(7));
        verify(doctorService).getDoctors("Cardiology", expected);
    }

    @Test
    void getDoctorsSupportsDefaultPaginationAndSortingWithoutPagination() throws Exception {
        Pageable defaultPage = PageRequest.of(0, 10, Sort.by(Sort.Order.asc("id")));
        when(doctorService.getDoctors(null, defaultPage)).thenReturn(new PageImpl<>(List.of(), defaultPage, 0));

        mockMvc.perform(get("/doctors").param("page", "0"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Page", "0"))
                .andExpect(header().string("X-Page-Size", "10"))
                .andExpect(header().string("X-Total-Count", "0"))
                .andExpect(header().string("X-Total-Pages", "0"))
                .andExpect(jsonPath("$.length()").value(0));

        Sort sortOnly = Sort.by(Sort.Order.asc("consultationFee"));
        when(doctorService.getDoctors(null, sortOnly)).thenReturn(List.of());

        mockMvc.perform(get("/doctors").param("sort", "consultationFee,asc"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("X-Total-Count"))
                .andExpect(header().doesNotExist("X-Page-Size"));
        verify(doctorService).getDoctors(null, sortOnly);

        Pageable idDescPage = PageRequest.of(0, 2, Sort.by(Sort.Order.desc("id")));
        when(doctorService.getDoctors(null, idDescPage)).thenReturn(new PageImpl<>(List.of(), idDescPage, 0));

        mockMvc.perform(get("/doctors").param("size", "2").param("sort", "id,desc"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Page", "0"))
                .andExpect(header().string("X-Page-Size", "2"));
        verify(doctorService).getDoctors(null, idDescPage);
    }

    @ParameterizedTest
    @CsvSource({
            "page, -1, -1",
            "page, abc, abc",
            "size, 0, 0",
            "size, 101, 101",
            "size, abc, abc",
            "sort, '', ''",
            "sort, 'unknownField,asc', unknownField",
            "sort, 'consultationFee,sideways', sideways",
            "sort, 'name,', 'name,'",
            "sort, 'name,asc,extra', extra"
    })
    void getDoctorsRejectsInvalidPaginationAndSortParameters(String param, String value, String forbiddenToken)
            throws Exception {
        var result = mockMvc.perform(get("/doctors").param(param, value))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400));
        if (!forbiddenToken.isEmpty() && !forbiddenToken.equals("0")) {
            result.andExpect(jsonPath("$.detail", not(containsString(forbiddenToken))));
        }
        verifyNoInteractions(doctorService);
    }

    @Test
    void getDoctorsRejectsPageOffsetExceedingIntegerMaxValue() throws Exception {
        mockMvc.perform(get("/doctors").param("page", "2147483647").param("size", "2"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Page offset exceeds maximum supported value."));
        verifyNoInteractions(doctorService);
    }

    @Test
    void getDoctorsRejectsExplicitEmptyPaginationParameters() throws Exception {
        mockMvc.perform(get("/doctors").param("page", ""))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Invalid value for parameter 'page'."));

        mockMvc.perform(get("/doctors").param("size", ""))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Invalid value for parameter 'size'."));

        mockMvc.perform(get("/doctors").param("page", "").param("size", "2"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Invalid value for parameter 'page'."));

        mockMvc.perform(get("/doctors").param("page", "   "))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Invalid value for parameter 'page'."));
        verifyNoInteractions(doctorService);
    }

    @Test
    void getDoctorAvailabilityReturnsAscendingTimestamps() throws Exception {
        LocalDate date = LocalDate.of(2027, 1, 5);
        when(doctorService.getDoctorAvailability(7L, date)).thenReturn(List.of(
                LocalDateTime.of(2027, 1, 5, 9, 0),
                LocalDateTime.of(2027, 1, 5, 9, 30),
                LocalDateTime.of(2027, 1, 5, 10, 0)
        ));

        mockMvc.perform(get("/doctors/7/availability").param("date", "2027-01-05"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0]").value("2027-01-05T09:00:00"))
                .andExpect(jsonPath("$[1]").value("2027-01-05T09:30:00"))
                .andExpect(jsonPath("$[2]").value("2027-01-05T10:00:00"));
        verify(doctorService).getDoctorAvailability(7L, date);
    }

    @Test
    void getDoctorAvailabilityReturnsNotFoundWhenDoctorIsMissing() throws Exception {
        LocalDate date = LocalDate.of(2027, 1, 5);
        when(doctorService.getDoctorAvailability(99L, date))
                .thenThrow(new ResourceNotFoundException("Doctor not found with id: 99"));

        mockMvc.perform(get("/doctors/99/availability").param("date", "2027-01-05"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Doctor not found with id: 99"));
        verify(doctorService).getDoctorAvailability(99L, date);
    }

    @ParameterizedTest
    @CsvSource({
            "''",
            "'   '",
            "not-a-date",
            "05-01-2027",
            "2027-02-29",
            "2027-01-5"
    })
    void getDoctorAvailabilityRejectsInvalidDate(String badDate) throws Exception {
        mockMvc.perform(get("/doctors/7/availability").param("date", badDate))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400));
        verifyNoInteractions(doctorService);
    }

    @Test
    void getDoctorAvailabilityRejectsMissingDateAndMalformedId() throws Exception {
        mockMvc.perform(get("/doctors/7/availability"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value(containsString("date")));

        mockMvc.perform(get("/doctors/bad-id/availability").param("date", "2027-01-05"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Invalid value for parameter 'id'."))
                .andExpect(jsonPath("$.detail", not(containsString("bad-id"))));
        verifyNoInteractions(doctorService);
    }
}
