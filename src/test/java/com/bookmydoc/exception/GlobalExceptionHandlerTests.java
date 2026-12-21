package com.bookmydoc.exception;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookmydoc.dto.BookAppointmentRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import java.sql.SQLException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

class GlobalExceptionHandlerTests {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new TestFixtureController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void invalidAppointmentTimeReturnsBadRequestProblemDetail() throws Exception {
        mockMvc.perform(get("/test/invalid-time"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("about:blank"))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Appointment time must be in the future."))
                .andExpect(jsonPath("$.instance").value("/test/invalid-time"));
    }

    @Test
    void resourceNotFoundReturnsNotFoundProblemDetail() throws Exception {
        mockMvc.perform(get("/test/not-found"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.detail").value("Doctor not found with id: 42"));
    }

    @Test
    void bookingConflictReturnsConflictWithoutLeakingCauseOrConstraint() throws Exception {
        mockMvc.perform(get("/test/conflict"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.detail").value("Selected doctor slot is already booked."))
                .andExpect(content().string(not(containsString("uq_doctor_booked_slot"))))
                .andExpect(content().string(not(containsString("SELECT"))))
                .andExpect(content().string(not(containsString("SQLException"))));
    }

    @Test
    void unexpectedExceptionReturnsGenericInternalServerErrorWithoutInternals() throws Exception {
        mockMvc.perform(get("/test/unexpected"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.title").value("Internal Server Error"))
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred."))
                .andExpect(content().string(not(containsString("secret-password"))))
                .andExpect(content().string(not(containsString("RuntimeException"))))
                .andExpect(content().string(not(containsString("SELECT"))));
    }

    @Test
    void beanValidationReturnsBadRequestWithoutRejectedValues() throws Exception {
        mockMvc.perform(post("/test/book")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"doctorId": -987654, "patientId": 1}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Request validation failed."))
                .andExpect(jsonPath("$.errors.doctorId").exists())
                .andExpect(jsonPath("$.errors.appointmentTime").exists())
                .andExpect(content().string(not(containsString("-987654"))));
    }

    @Test
    void malformedJsonReturnsBadRequestWithoutJacksonInternals() throws Exception {
        mockMvc.perform(post("/test/book")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"doctorId\": not-json"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Failed to read request"))
                .andExpect(content().string(not(containsString("jackson"))));
    }

    @Test
    void missingRequestParameterAndTypeMismatchReturnSafeBadRequest() throws Exception {
        mockMvc.perform(get("/test/search"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value(containsString("specialty")));

        mockMvc.perform(get("/test/items/not-a-number"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Invalid value for parameter 'id'."))
                .andExpect(jsonPath("$.detail", not(containsString("not-a-number"))))
                .andExpect(jsonPath("$.detail", not(containsString("java.lang.Long"))));

        mockMvc.perform(get("/test/validated").param("id", "sensitive-query-value"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Invalid value for parameter 'id'."))
                .andExpect(content().string(not(containsString("sensitive-query-value"))))
                .andExpect(content().string(not(containsString("java.lang.Long"))));
    }

    @Test
    void handlerMethodValidationReturnsBadRequestWithoutRejectedValues() throws Exception {
        mockMvc.perform(get("/test/validated").param("id", "-55555"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Request validation failed."))
                .andExpect(jsonPath("$.errors.id").exists())
                .andExpect(content().string(not(containsString("-55555"))));
    }

    @Test
    void frameworkClientErrorsPreserveStatusesAndHeaders() throws Exception {
        mockMvc.perform(get("/test/does-not-exist"))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/test/book"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string(HttpHeaders.ALLOW, containsString("POST")));

        mockMvc.perform(post("/test/book")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("plain text"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(header().string(HttpHeaders.ACCEPT, containsString("application/json")));

        mockMvc.perform(get("/test/error-response"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    void responseStatusException500ReturnsSafeGenericProblemDetail() throws Exception {
        mockMvc.perform(get("/test/server-error-response"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.title").value("Internal Server Error"))
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred."))
                .andExpect(jsonPath("$.errors").doesNotExist())
                .andExpect(content().string(not(containsString("internal-db-secret"))))
                .andExpect(content().string(not(containsString("ResponseStatusException"))));
    }

    @Test
    void returnValueValidationFailureReturnsSafeInternalServerError() throws Exception {
        mockMvc.perform(get("/test/invalid-return"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.title").value("Internal Server Error"))
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred."))
                .andExpect(jsonPath("$.errors").doesNotExist())
                .andExpect(content().string(not(containsString("-77777"))))
                .andExpect(content().string(not(containsString("must be greater than 0"))));
    }

    @RestController
    private static class TestFixtureController {

        @GetMapping("/test/invalid-time")
        void invalidTime() {
            throw new InvalidAppointmentTimeException("Appointment time must be in the future.");
        }

        @GetMapping("/test/not-found")
        void notFound() {
            throw new ResourceNotFoundException("Doctor not found with id: 42");
        }

        @GetMapping("/test/conflict")
        void conflict() {
            SQLException cause = new SQLException("SELECT * FROM appointments uq_doctor_booked_slot", "23505");
            throw new BookingConflictException("Selected doctor slot is already booked.", cause);
        }

        @GetMapping("/test/unexpected")
        void unexpected() {
            throw new RuntimeException("SELECT secret-password FROM credentials");
        }

        @PostMapping(value = "/test/book", consumes = MediaType.APPLICATION_JSON_VALUE)
        void book(@Valid @RequestBody BookAppointmentRequest request) {
        }

        @GetMapping("/test/search")
        void search(@RequestParam("specialty") String specialty) {
        }

        @GetMapping("/test/items/{id}")
        void item(@PathVariable("id") Long id) {
        }

        @GetMapping("/test/validated")
        void validated(@RequestParam("id") @Positive Long id) {
        }

        @GetMapping("/test/error-response")
        void errorResponse() {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied.");
        }

        @GetMapping("/test/server-error-response")
        void serverErrorResponse() {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "internal-db-secret");
        }

        @GetMapping("/test/invalid-return")
        @Positive
        Long invalidReturn() {
            return -77777L;
        }
    }
}
