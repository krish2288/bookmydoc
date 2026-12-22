package com.bookmydoc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.bookmydoc.dto.AppointmentResponse;
import com.bookmydoc.dto.BookAppointmentRequest;
import com.bookmydoc.dto.DoctorAppointmentCountResponse;
import com.bookmydoc.dto.DoctorResponse;
import com.bookmydoc.entity.AppointmentStatus;
import com.bookmydoc.entity.Doctor;
import com.bookmydoc.entity.Patient;
import com.bookmydoc.repository.DoctorRepository;
import com.bookmydoc.repository.PatientRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.web.client.RestTemplateBuilderConfigurer;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BookMyDocApiIntegrationTests {

    private static final Duration HTTP_CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration HTTP_READ_TIMEOUT = Duration.ofSeconds(10);
    private static final long START_TIMEOUT_SECONDS = 5;
    // Exceeds connect + read timeout (15s) to leave scheduling margin before failing on a stuck request.
    private static final long REQUEST_FUTURE_TIMEOUT_SECONDS = 20;
    private static final long SHUTDOWN_TIMEOUT_SECONDS = HTTP_CONNECT_TIMEOUT.plus(HTTP_READ_TIMEOUT).toSeconds();

    private static final ParameterizedTypeReference<List<DoctorResponse>> DOCTOR_LIST =
            new ParameterizedTypeReference<>() {};
    private static final ParameterizedTypeReference<List<AppointmentResponse>> APPOINTMENT_LIST =
            new ParameterizedTypeReference<>() {};
    private static final ParameterizedTypeReference<List<LocalDateTime>> SLOT_LIST =
            new ParameterizedTypeReference<>() {};
    private static final ParameterizedTypeReference<List<DoctorAppointmentCountResponse>> APPOINTMENT_COUNT_LIST =
            new ParameterizedTypeReference<>() {};

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private DoctorRepository doctorRepository;

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private Clock clinicClock;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void doctorEndpointsListFilterRetrieveAndReturnNotFound() {
        ResponseEntity<List<DoctorResponse>> allResponse =
                restTemplate.exchange("/doctors", HttpMethod.GET, null, DOCTOR_LIST);
        assertThat(allResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(allResponse.getHeaders().getContentType()).isNotNull();
        assertThat(allResponse.getHeaders().getContentType().isCompatibleWith(MediaType.APPLICATION_JSON)).isTrue();
        assertThat(allResponse.getBody()).hasSize(5);

        ResponseEntity<List<DoctorResponse>> filteredResponse = restTemplate.exchange(
                "/doctors?specialty={specialty}",
                HttpMethod.GET,
                null,
                DOCTOR_LIST,
                "  cardiology  "
        );
        assertThat(filteredResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(filteredResponse.getBody()).hasSize(2)
                .extracting(DoctorResponse::specialty)
                .containsOnly("Cardiology");

        DoctorResponse seededDoctor = filteredResponse.getBody().getFirst();
        ResponseEntity<DoctorResponse> byIdResponse =
                restTemplate.getForEntity("/doctors/{id}", DoctorResponse.class, seededDoctor.id());
        assertThat(byIdResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(byIdResponse.getBody()).isNotNull();
        assertThat(byIdResponse.getBody().id()).isEqualTo(seededDoctor.id());
        assertThat(byIdResponse.getBody().name()).isEqualTo(seededDoctor.name());
        assertThat(byIdResponse.getBody().specialty()).isEqualTo(seededDoctor.specialty());
        assertThat(byIdResponse.getBody().consultationFee()).isEqualByComparingTo(seededDoctor.consultationFee());
        assertThat(byIdResponse.getBody().experienceYears()).isEqualTo(seededDoctor.experienceYears());

        long missingDoctorId = Long.MAX_VALUE;
        ResponseEntity<ProblemDetail> missingResponse =
                restTemplate.getForEntity("/doctors/{id}", ProblemDetail.class, missingDoctorId);
        assertThat(missingResponse.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(missingResponse.getHeaders().getContentType()).isNotNull();
        assertThat(missingResponse.getHeaders().getContentType().isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .isTrue();
        assertThat(missingResponse.getBody()).isNotNull();
        assertThat(missingResponse.getBody().getStatus()).isEqualTo(404);
        assertThat(missingResponse.getBody().getDetail()).isEqualTo("Doctor not found with id: " + missingDoctorId);
    }

    @Test
    void doctorEndpointsSupportPaginationSortingFilteringAndOutOfRangePage() {
        ResponseEntity<List<DoctorResponse>> unpaged =
                restTemplate.exchange("/doctors", HttpMethod.GET, null, DOCTOR_LIST);
        assertThat(unpaged.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(unpaged.getBody()).hasSize(5);
        assertThat(unpaged.getHeaders().containsKey("X-Total-Count")).isFalse();

        ResponseEntity<List<DoctorResponse>> page0 =
                restTemplate.exchange("/doctors?page=0&size=2", HttpMethod.GET, null, DOCTOR_LIST);
        assertThat(page0.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(page0.getHeaders().getFirst("X-Total-Count")).isEqualTo("5");
        assertThat(page0.getHeaders().getFirst("X-Total-Pages")).isEqualTo("3");
        assertThat(page0.getHeaders().getFirst("X-Page")).isEqualTo("0");
        assertThat(page0.getHeaders().getFirst("X-Page-Size")).isEqualTo("2");
        assertThat(page0.getBody()).hasSize(2);

        ResponseEntity<List<DoctorResponse>> page2 =
                restTemplate.exchange("/doctors?page=2&size=2", HttpMethod.GET, null, DOCTOR_LIST);
        assertThat(page2.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(page2.getHeaders().getFirst("X-Page")).isEqualTo("2");
        assertThat(page2.getBody()).hasSize(1);
        assertThat(page2.getBody().getFirst().id())
                .isNotIn(page0.getBody().stream().map(DoctorResponse::id).toList());

        ResponseEntity<List<DoctorResponse>> sortedAsc =
                restTemplate.exchange("/doctors?sort=consultationFee,asc", HttpMethod.GET, null, DOCTOR_LIST);
        assertThat(sortedAsc.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(sortedAsc.getHeaders().containsKey("X-Total-Count")).isFalse();
        assertThat(sortedAsc.getBody())
                .extracting(d -> d.consultationFee().intValueExact())
                .containsExactly(700, 800, 1000, 1100, 1200);

        ResponseEntity<List<DoctorResponse>> combined = restTemplate.exchange(
                "/doctors?specialty={specialty}&page=0&size=2&sort=experienceYears,desc",
                HttpMethod.GET,
                null,
                DOCTOR_LIST,
                "  Cardiology  "
        );
        assertThat(combined.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(combined.getHeaders().getFirst("X-Total-Count")).isEqualTo("2");
        assertThat(combined.getHeaders().getFirst("X-Total-Pages")).isEqualTo("1");
        assertThat(combined.getHeaders().getFirst("X-Page")).isEqualTo("0");
        assertThat(combined.getHeaders().getFirst("X-Page-Size")).isEqualTo("2");
        assertThat(combined.getBody())
                .extracting(DoctorResponse::experienceYears)
                .containsExactly(12, 8);
        assertThat(combined.getBody())
                .extracting(DoctorResponse::specialty)
                .containsOnly("Cardiology");

        ResponseEntity<List<DoctorResponse>> outOfRange =
                restTemplate.exchange("/doctors?page=99&size=2", HttpMethod.GET, null, DOCTOR_LIST);
        assertThat(outOfRange.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(outOfRange.getHeaders().getFirst("X-Total-Count")).isEqualTo("5");
        assertThat(outOfRange.getHeaders().getFirst("X-Total-Pages")).isEqualTo("3");
        assertThat(outOfRange.getHeaders().getFirst("X-Page")).isEqualTo("99");
        assertThat(outOfRange.getHeaders().getFirst("X-Page-Size")).isEqualTo("2");
        assertThat(outOfRange.getBody()).isEmpty();

        ResponseEntity<ProblemDetail> badSort =
                restTemplate.getForEntity("/doctors?sort=unknownField,asc", ProblemDetail.class);
        assertThat(badSort.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(badSort.getBody()).isNotNull();
        assertThat(badSort.getBody().getStatus()).isEqualTo(400);

        ResponseEntity<ProblemDetail> badSize =
                restTemplate.getForEntity("/doctors?size=101", ProblemDetail.class);
        assertThat(badSize.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(badSize.getBody()).isNotNull();
        assertThat(badSize.getBody().getStatus()).isEqualTo(400);

        ResponseEntity<ProblemDetail> overflowOffset =
                restTemplate.getForEntity("/doctors?page=2147483647&size=2", ProblemDetail.class);
        assertThat(overflowOffset.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(overflowOffset.getBody()).isNotNull();
        assertThat(overflowOffset.getBody().getStatus()).isEqualTo(400);

        for (String query : List.of("page=", "size=", "page=&size=2")) {
            ResponseEntity<ProblemDetail> emptyParam =
                    restTemplate.getForEntity("/doctors?" + query, ProblemDetail.class);
            assertThat(emptyParam.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(emptyParam.getBody()).isNotNull();
            assertThat(emptyParam.getBody().getStatus()).isEqualTo(400);
        }
    }

    @Test
    void doctorAvailabilityReflectsBookingDoctorIsolationAndCancellation() {
        List<Doctor> doctors = doctorRepository.findAll();
        assertThat(doctors).hasSizeGreaterThanOrEqualTo(2);
        Doctor target = doctors.get(0);
        Doctor other = doctors.get(1);
        Patient patient = patientRepository.findAll().getFirst();
        LocalDateTime targetSlot = futureSlot(80, 10);
        LocalDateTime otherDoctorSlot = targetSlot.plusMinutes(30);
        String dateParam = targetSlot.toLocalDate().toString();
        List<Long> createdIds = new ArrayList<>();

        try {
            ResponseEntity<List<LocalDateTime>> initial = restTemplate.exchange(
                    "/doctors/{id}/availability?date={date}",
                    HttpMethod.GET,
                    null,
                    SLOT_LIST,
                    target.getId(),
                    dateParam
            );
            assertThat(initial.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(initial.getBody()).hasSize(16);
            assertThat(initial.getBody()).contains(targetSlot, otherDoctorSlot);

            ResponseEntity<AppointmentResponse> booked = restTemplate.postForEntity(
                    "/appointments",
                    new BookAppointmentRequest(target.getId(), patient.getId(), targetSlot),
                    AppointmentResponse.class
            );
            assertThat(booked.getStatusCode()).isEqualTo(HttpStatus.CREATED);
            createdIds.add(booked.getBody().id());

            ResponseEntity<AppointmentResponse> otherBooked = restTemplate.postForEntity(
                    "/appointments",
                    new BookAppointmentRequest(other.getId(), patient.getId(), otherDoctorSlot),
                    AppointmentResponse.class
            );
            assertThat(otherBooked.getStatusCode()).isEqualTo(HttpStatus.CREATED);
            createdIds.add(otherBooked.getBody().id());

            ResponseEntity<List<LocalDateTime>> afterBooking = restTemplate.exchange(
                    "/doctors/{id}/availability?date={date}",
                    HttpMethod.GET,
                    null,
                    SLOT_LIST,
                    target.getId(),
                    dateParam
            );
            assertThat(afterBooking.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(afterBooking.getBody()).hasSize(15)
                    .doesNotContain(targetSlot)
                    .contains(otherDoctorSlot);

            ResponseEntity<AppointmentResponse> cancelled = restTemplate.exchange(
                    "/appointments/{id}",
                    HttpMethod.DELETE,
                    HttpEntity.EMPTY,
                    AppointmentResponse.class,
                    booked.getBody().id()
            );
            assertThat(cancelled.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(cancelled.getBody().status()).isEqualTo(AppointmentStatus.CANCELLED);

            ResponseEntity<List<LocalDateTime>> afterCancel = restTemplate.exchange(
                    "/doctors/{id}/availability?date={date}",
                    HttpMethod.GET,
                    null,
                    SLOT_LIST,
                    target.getId(),
                    dateParam
            );
            assertThat(afterCancel.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(afterCancel.getBody()).hasSize(16).contains(targetSlot, otherDoctorSlot);

            ResponseEntity<ProblemDetail> missingDoctor = restTemplate.getForEntity(
                    "/doctors/{id}/availability?date={date}",
                    ProblemDetail.class,
                    Long.MAX_VALUE,
                    dateParam
            );
            assertThat(missingDoctor.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

            ResponseEntity<ProblemDetail> invalidDate = restTemplate.getForEntity(
                    "/doctors/{id}/availability?date=2027-02-29",
                    ProblemDetail.class,
                    target.getId()
            );
            assertThat(invalidDate.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        } finally {
            deleteAppointments(createdIds);
        }
    }

    @Test
    void doctorAppointmentCountsEndpointReportsBookedCountsOrderedHighestFirst() {
        List<Doctor> doctors = doctorRepository.findAll().stream()
                .sorted(Comparator.comparing(Doctor::getId))
                .toList();
        assertThat(doctors).hasSize(5);
        Patient patient = patientRepository.findAll().getFirst();
        List<Long> createdIds = new ArrayList<>();

        try {
            createdIds.add(bookViaHttp(doctors.get(1).getId(), patient.getId(), futureSlot(100, 9)));
            createdIds.add(bookViaHttp(doctors.get(1).getId(), patient.getId(), futureSlot(100, 10)));
            createdIds.add(bookViaHttp(doctors.get(0).getId(), patient.getId(), futureSlot(101, 9)));
            createdIds.add(bookViaHttp(doctors.get(2).getId(), patient.getId(), futureSlot(102, 9)));
            Long cancelledId = bookViaHttp(doctors.get(3).getId(), patient.getId(), futureSlot(103, 9));
            createdIds.add(cancelledId);

            ResponseEntity<AppointmentResponse> cancelled = restTemplate.exchange(
                    "/appointments/{id}",
                    HttpMethod.DELETE,
                    HttpEntity.EMPTY,
                    AppointmentResponse.class,
                    cancelledId
            );
            assertThat(cancelled.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(cancelled.getBody().status()).isEqualTo(AppointmentStatus.CANCELLED);

            ResponseEntity<List<DoctorAppointmentCountResponse>> countsResponse = restTemplate.exchange(
                    "/doctors/appointment-counts",
                    HttpMethod.GET,
                    null,
                    APPOINTMENT_COUNT_LIST
            );
            assertThat(countsResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(countsResponse.getHeaders().getContentType()).isNotNull();
            assertThat(countsResponse.getHeaders().getContentType().isCompatibleWith(MediaType.APPLICATION_JSON))
                    .isTrue();
            assertThat(countsResponse.getBody()).containsExactly(
                    new DoctorAppointmentCountResponse(doctors.get(1).getId(), doctors.get(1).getName(), 2L),
                    new DoctorAppointmentCountResponse(doctors.get(0).getId(), doctors.get(0).getName(), 1L),
                    new DoctorAppointmentCountResponse(doctors.get(2).getId(), doctors.get(2).getName(), 1L),
                    new DoctorAppointmentCountResponse(doctors.get(3).getId(), doctors.get(3).getName(), 0L),
                    new DoctorAppointmentCountResponse(doctors.get(4).getId(), doctors.get(4).getName(), 0L)
            );
        } finally {
            deleteAppointments(createdIds);
        }
    }

    private Long bookViaHttp(Long doctorId, Long patientId, LocalDateTime slot) {
        ResponseEntity<AppointmentResponse> response = restTemplate.postForEntity(
                "/appointments",
                new BookAppointmentRequest(doctorId, patientId, slot),
                AppointmentResponse.class
        );
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody()).isNotNull();
        return response.getBody().id();
    }

    @Test
    void appointmentLifecycleSupportsBookingConflictHistoryCancelAndRebook() {
        Doctor doctor = doctorRepository.findAll().getFirst();
        Patient patient = patientRepository.findAll().getFirst();
        LocalDateTime slot = futureSlot(60, 12);
        BookAppointmentRequest request = new BookAppointmentRequest(doctor.getId(), patient.getId(), slot);
        List<Long> createdIds = new ArrayList<>();

        try {
            ResponseEntity<AppointmentResponse> bookedResponse =
                    restTemplate.postForEntity("/appointments", request, AppointmentResponse.class);
            assertThat(bookedResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);
            AppointmentResponse firstBooking = bookedResponse.getBody();
            assertThat(firstBooking).isNotNull();
            createdIds.add(firstBooking.id());
            assertThat(firstBooking.id()).isNotNull();
            assertThat(firstBooking.doctorId()).isEqualTo(doctor.getId());
            assertThat(firstBooking.patientId()).isEqualTo(patient.getId());
            assertThat(firstBooking.appointmentTime()).isEqualTo(slot);
            assertThat(firstBooking.status()).isEqualTo(AppointmentStatus.BOOKED);
            assertThat(firstBooking.createdAt()).isNotNull();

            ResponseEntity<ProblemDetail> duplicateResponse =
                    restTemplate.postForEntity("/appointments", request, ProblemDetail.class);
            assertThat(duplicateResponse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(duplicateResponse.getHeaders().getContentType()).isNotNull();
            assertThat(duplicateResponse.getHeaders().getContentType().isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .isTrue();
            assertThat(duplicateResponse.getBody()).isNotNull();
            assertThat(duplicateResponse.getBody().getStatus()).isEqualTo(409);
            assertThat(duplicateResponse.getBody().getDetail()).isEqualTo("Selected doctor slot is already booked.");

            ResponseEntity<List<AppointmentResponse>> historyBeforeCancel = restTemplate.exchange(
                    "/appointments?patientId={patientId}",
                    HttpMethod.GET,
                    null,
                    APPOINTMENT_LIST,
                    patient.getId()
            );
            assertThat(historyBeforeCancel.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(historyBeforeCancel.getBody()).extracting(AppointmentResponse::id)
                    .contains(firstBooking.id());

            ResponseEntity<AppointmentResponse> cancelResponse = restTemplate.exchange(
                    "/appointments/{id}",
                    HttpMethod.DELETE,
                    HttpEntity.EMPTY,
                    AppointmentResponse.class,
                    firstBooking.id()
            );
            assertThat(cancelResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(cancelResponse.getBody()).isNotNull();
            assertThat(cancelResponse.getBody().id()).isEqualTo(firstBooking.id());
            assertThat(cancelResponse.getBody().status()).isEqualTo(AppointmentStatus.CANCELLED);

            ResponseEntity<AppointmentResponse> rebookedResponse =
                    restTemplate.postForEntity("/appointments", request, AppointmentResponse.class);
            assertThat(rebookedResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);
            AppointmentResponse rebooked = rebookedResponse.getBody();
            assertThat(rebooked).isNotNull();
            createdIds.add(rebooked.id());
            assertThat(rebooked.id()).isNotEqualTo(firstBooking.id());
            assertThat(rebooked.status()).isEqualTo(AppointmentStatus.BOOKED);

            ResponseEntity<List<AppointmentResponse>> historyAfterRebook = restTemplate.exchange(
                    "/appointments?patientId={patientId}",
                    HttpMethod.GET,
                    null,
                    APPOINTMENT_LIST,
                    patient.getId()
            );
            assertThat(historyAfterRebook.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(historyAfterRebook.getBody())
                    .filteredOn(a -> a.id().equals(firstBooking.id()))
                    .extracting(AppointmentResponse::status)
                    .containsExactly(AppointmentStatus.CANCELLED);
            assertThat(historyAfterRebook.getBody())
                    .filteredOn(a -> a.id().equals(rebooked.id()))
                    .extracting(AppointmentResponse::status)
                    .containsExactly(AppointmentStatus.BOOKED);

            List<Map<String, Object>> persistedRows = jdbcTemplate.queryForList(
                    "SELECT id, status FROM appointments WHERE id IN (?, ?) ORDER BY id",
                    firstBooking.id(),
                    rebooked.id()
            );
            assertThat(persistedRows).hasSize(2);
            assertThat(persistedRows)
                    .extracting(row -> row.get("id"), row -> row.get("status"))
                    .containsExactlyInAnyOrder(
                            tuple(firstBooking.id(), "CANCELLED"),
                            tuple(rebooked.id(), "BOOKED")
                    );
            Integer activeCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM appointments WHERE doctor_id = ? AND appointment_time = ? AND status = 'BOOKED'",
                    Integer.class,
                    doctor.getId(),
                    slot
            );
            assertThat(activeCount).isEqualTo(1);
        } finally {
            deleteAppointments(createdIds);
        }
    }

    @Test
    void concurrentHttpBookingsAllowExactlyOneCreatedAndOneConflict() throws Exception {
        Doctor doctor = doctorRepository.findAll().getFirst();
        List<Patient> patients = patientRepository.findAll();
        assertThat(patients).hasSizeGreaterThanOrEqualTo(2);
        LocalDateTime slot = futureSlot(75, 14);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ConcurrentLinkedQueue<Long> createdIds = new ConcurrentLinkedQueue<>();
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<ResponseEntity<String>> firstFuture = executor.submit(
                    bookingTask(new BookAppointmentRequest(doctor.getId(), patients.get(0).getId(), slot), ready, start, createdIds)
            );
            Future<ResponseEntity<String>> secondFuture = executor.submit(
                    bookingTask(new BookAppointmentRequest(doctor.getId(), patients.get(1).getId(), slot), ready, start, createdIds)
            );

            assertThat(ready.await(START_TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<ResponseEntity<String>> responses = List.of(
                    firstFuture.get(REQUEST_FUTURE_TIMEOUT_SECONDS, TimeUnit.SECONDS),
                    secondFuture.get(REQUEST_FUTURE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            );

            List<ResponseEntity<String>> createdResponses = responses.stream()
                    .filter(r -> r.getStatusCode().equals(HttpStatus.CREATED))
                    .toList();
            List<ResponseEntity<String>> conflictResponses = responses.stream()
                    .filter(r -> r.getStatusCode().equals(HttpStatus.CONFLICT))
                    .toList();

            assertThat(createdResponses).hasSize(1);
            AppointmentResponse created = objectMapper.readValue(
                    createdResponses.getFirst().getBody(),
                    AppointmentResponse.class
            );
            assertThat(created.id()).isNotNull();
            assertThat(created.createdAt()).isNotNull();
            assertThat(created.status()).isEqualTo(AppointmentStatus.BOOKED);

            assertThat(conflictResponses).hasSize(1);
            ResponseEntity<String> conflict = conflictResponses.getFirst();
            assertThat(conflict.getHeaders().getContentType()).isNotNull();
            assertThat(conflict.getHeaders().getContentType().isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .isTrue();
            assertThat(conflict.getBody()).doesNotContain("uq_doctor_booked_slot");
            ProblemDetail problem = objectMapper.readValue(conflict.getBody(), ProblemDetail.class);
            assertThat(problem.getStatus()).isEqualTo(409);
            assertThat(problem.getDetail()).isEqualTo("Selected doctor slot is already booked.");

            Integer activeCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM appointments WHERE doctor_id = ? AND appointment_time = ? AND status = 'BOOKED'",
                    Integer.class,
                    doctor.getId(),
                    slot
            );
            assertThat(activeCount).isEqualTo(1);
        } finally {
            executor.shutdownNow();
            boolean terminated = executor.awaitTermination(SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            // Delete exact recorded IDs before asserting termination so completed requests do not leak rows.
            // A client timeout does not stop server-side commit work; an unreturned write cannot be cleaned by ID here.
            deleteAppointments(createdIds);
            assertThat(terminated).isTrue();
        }
    }

    private Callable<ResponseEntity<String>> bookingTask(
            BookAppointmentRequest request,
            CountDownLatch ready,
            CountDownLatch start,
            ConcurrentLinkedQueue<Long> createdIds
    ) {
        return () -> {
            ready.countDown();
            if (!start.await(START_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting for concurrent start signal.");
            }
            ResponseEntity<String> response = restTemplate.postForEntity("/appointments", request, String.class);
            if (response.getStatusCode().equals(HttpStatus.CREATED) && response.getBody() != null) {
                AppointmentResponse created = objectMapper.readValue(response.getBody(), AppointmentResponse.class);
                if (created.id() != null) {
                    createdIds.add(created.id());
                }
            }
            return response;
        };
    }

    private LocalDateTime futureSlot(int daysAhead, int hour) {
        return LocalDateTime.now(clinicClock)
                .plusDays(daysAhead)
                .withHour(hour)
                .withMinute(0)
                .withSecond(0)
                .withNano(0);
    }

    private void deleteAppointments(Collection<Long> ids) {
        for (Long id : ids) {
            jdbcTemplate.update("DELETE FROM appointments WHERE id = ?", id);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class HttpTimeoutConfiguration {

        @Bean
        RestTemplateBuilder restTemplateBuilder(RestTemplateBuilderConfigurer configurer) {
            return configurer.configure(new RestTemplateBuilder())
                    .connectTimeout(HTTP_CONNECT_TIMEOUT)
                    .readTimeout(HTTP_READ_TIMEOUT);
        }
    }
}
