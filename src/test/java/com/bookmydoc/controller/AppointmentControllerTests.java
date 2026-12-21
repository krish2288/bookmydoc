package com.bookmydoc.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookmydoc.dto.AppointmentResponse;
import com.bookmydoc.dto.BookAppointmentRequest;
import com.bookmydoc.entity.AppointmentStatus;
import com.bookmydoc.exception.BookingConflictException;
import com.bookmydoc.exception.InvalidAppointmentTimeException;
import com.bookmydoc.exception.ResourceNotFoundException;
import com.bookmydoc.service.AppointmentService;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(AppointmentController.class)
class AppointmentControllerTests {

    private static final LocalDateTime FUTURE_SLOT = LocalDateTime.of(2027, 2, 15, 10, 30);
    private static final Instant CREATED_AT = Instant.parse("2026-12-21T16:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AppointmentService appointmentService;

    @Test
    void bookAppointmentReturnsCreatedAppointment() throws Exception {
        BookAppointmentRequest request = new BookAppointmentRequest(7L, 3L, FUTURE_SLOT);
        when(appointmentService.bookAppointment(request)).thenReturn(
                new AppointmentResponse(10L, 7L, 3L, FUTURE_SLOT, AppointmentStatus.BOOKED, CREATED_AT)
        );

        mockMvc.perform(post("/appointments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"doctorId": 7, "patientId": 3, "appointmentTime": "2027-02-15T10:30:00"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(10))
                .andExpect(jsonPath("$.doctorId").value(7))
                .andExpect(jsonPath("$.patientId").value(3))
                .andExpect(jsonPath("$.appointmentTime").value("2027-02-15T10:30:00"))
                .andExpect(jsonPath("$.status").value("BOOKED"))
                .andExpect(jsonPath("$.createdAt").value("2026-12-21T16:00:00Z"));
        verify(appointmentService).bookAppointment(request);
    }

    @Test
    void bookAppointmentReturnsBadRequestForInvalidPayload() throws Exception {
        mockMvc.perform(post("/appointments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"doctorId": -12345, "patientId": 3}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Request validation failed."))
                .andExpect(jsonPath("$.errors.doctorId").exists())
                .andExpect(jsonPath("$.errors.appointmentTime").exists())
                .andExpect(content().string(not(containsString("-12345"))));
        verifyNoInteractions(appointmentService);
    }

    @Test
    void bookAppointmentReturnsBadRequestForInvalidAppointmentTime() throws Exception {
        BookAppointmentRequest request = new BookAppointmentRequest(7L, 3L, FUTURE_SLOT);
        when(appointmentService.bookAppointment(request))
                .thenThrow(new InvalidAppointmentTimeException("Appointment time must be in the future."));

        mockMvc.perform(post("/appointments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"doctorId": 7, "patientId": 3, "appointmentTime": "2027-02-15T10:30:00"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Appointment time must be in the future."));
        verify(appointmentService).bookAppointment(request);
    }

    @Test
    void bookAppointmentReturnsNotFoundWhenDoctorOrPatientIsMissing() throws Exception {
        BookAppointmentRequest missingDoctor = new BookAppointmentRequest(99L, 3L, FUTURE_SLOT);
        when(appointmentService.bookAppointment(missingDoctor))
                .thenThrow(new ResourceNotFoundException("Doctor not found with id: 99"));

        mockMvc.perform(post("/appointments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"doctorId": 99, "patientId": 3, "appointmentTime": "2027-02-15T10:30:00"}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Doctor not found with id: 99"));

        BookAppointmentRequest missingPatient = new BookAppointmentRequest(7L, 99L, FUTURE_SLOT);
        when(appointmentService.bookAppointment(missingPatient))
                .thenThrow(new ResourceNotFoundException("Patient not found with id: 99"));

        mockMvc.perform(post("/appointments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"doctorId": 7, "patientId": 99, "appointmentTime": "2027-02-15T10:30:00"}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Patient not found with id: 99"));
    }

    @Test
    void bookAppointmentReturnsConflictForDuplicateSlot() throws Exception {
        BookAppointmentRequest request = new BookAppointmentRequest(7L, 3L, FUTURE_SLOT);
        when(appointmentService.bookAppointment(request))
                .thenThrow(new BookingConflictException(
                        "Selected doctor slot is already booked.",
                        new SQLException("uq_doctor_booked_slot", "23505")
                ));

        mockMvc.perform(post("/appointments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"doctorId": 7, "patientId": 3, "appointmentTime": "2027-02-15T10:30:00"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.detail").value("Selected doctor slot is already booked."))
                .andExpect(content().string(not(containsString("uq_doctor_booked_slot"))));
        verify(appointmentService).bookAppointment(request);
    }

    @Test
    void getPatientAppointmentsReturnsSortedHistoryWithBothStatuses() throws Exception {
        LocalDateTime later = LocalDateTime.of(2027, 2, 16, 11, 0);
        when(appointmentService.getPatientAppointments(3L)).thenReturn(List.of(
                new AppointmentResponse(11L, 7L, 3L, later, AppointmentStatus.BOOKED, CREATED_AT),
                new AppointmentResponse(10L, 7L, 3L, FUTURE_SLOT, AppointmentStatus.CANCELLED, CREATED_AT)
        ));

        mockMvc.perform(get("/appointments").param("patientId", "3"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(11))
                .andExpect(jsonPath("$[0].status").value("BOOKED"))
                .andExpect(jsonPath("$[1].id").value(10))
                .andExpect(jsonPath("$[1].status").value("CANCELLED"));
        verify(appointmentService).getPatientAppointments(3L);
    }

    @Test
    void getPatientAppointmentsReturnsEmptyListWhenNoHistoryExists() throws Exception {
        when(appointmentService.getPatientAppointments(99L)).thenReturn(List.of());

        mockMvc.perform(get("/appointments").param("patientId", "99"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.length()").value(0));
        verify(appointmentService).getPatientAppointments(99L);
    }

    @Test
    void getPatientAppointmentsReturnsBadRequestWhenPatientIdIsMissingOrMalformed() throws Exception {
        mockMvc.perform(get("/appointments"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value(containsString("patientId")));

        mockMvc.perform(get("/appointments").param("patientId", "bad-patient-id"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Invalid value for parameter 'patientId'."))
                .andExpect(content().string(not(containsString("bad-patient-id"))));
        verifyNoInteractions(appointmentService);
    }

    @Test
    void cancelAppointmentReturnsOkWithCancelledResponse() throws Exception {
        when(appointmentService.cancelAppointment(10L)).thenReturn(
                new AppointmentResponse(10L, 7L, 3L, FUTURE_SLOT, AppointmentStatus.CANCELLED, CREATED_AT)
        );

        mockMvc.perform(delete("/appointments/10"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(10))
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        verify(appointmentService).cancelAppointment(10L);
    }

    @Test
    void cancelAppointmentReturnsNotFoundWhenMissing() throws Exception {
        when(appointmentService.cancelAppointment(99L))
                .thenThrow(new ResourceNotFoundException("Appointment not found with id: 99"));

        mockMvc.perform(delete("/appointments/99"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Appointment not found with id: 99"));
        verify(appointmentService).cancelAppointment(99L);
    }

    @Test
    void cancelAppointmentReturnsBadRequestForMalformedId() throws Exception {
        mockMvc.perform(delete("/appointments/bad-id"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Invalid value for parameter 'id'."))
                .andExpect(jsonPath("$.detail", not(containsString("bad-id"))));
        verifyNoInteractions(appointmentService);
    }
}
