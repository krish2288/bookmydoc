package com.bookmydoc.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.bookmydoc.TestcontainersConfiguration;
import com.bookmydoc.dto.AppointmentResponse;
import com.bookmydoc.dto.BookAppointmentRequest;
import com.bookmydoc.entity.AppointmentStatus;
import com.bookmydoc.entity.Doctor;
import com.bookmydoc.entity.Patient;
import com.bookmydoc.exception.BookingConflictException;
import com.bookmydoc.repository.DoctorRepository;
import com.bookmydoc.repository.PatientRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class AppointmentConcurrencyIntegrationTests {

    @Autowired
    private AppointmentService appointmentService;

    @Autowired
    private DoctorRepository doctorRepository;

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private Clock clinicClock;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void concurrentBookingsForSameDoctorSlotAllowOnlyOneBooking() throws Exception {
        Doctor doctor = doctorRepository.findAll().getFirst();
        List<Patient> patients = patientRepository.findAll();
        assertThat(patients).hasSizeGreaterThanOrEqualTo(2);
        Long patientOneId = patients.get(0).getId();
        Long patientTwoId = patients.get(1).getId();
        LocalDateTime slot = LocalDateTime.now(clinicClock)
                .plusDays(30)
                .withHour(10)
                .withMinute(0)
                .withSecond(0)
                .withNano(0);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ConcurrentLinkedQueue<Long> createdIds = new ConcurrentLinkedQueue<>();
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<Outcome> firstFuture = executor.submit(
                    bookingTask(new BookAppointmentRequest(doctor.getId(), patientOneId, slot), ready, start, createdIds)
            );
            Future<Outcome> secondFuture = executor.submit(
                    bookingTask(new BookAppointmentRequest(doctor.getId(), patientTwoId, slot), ready, start, createdIds)
            );

            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<Outcome> outcomes = List.of(
                    firstFuture.get(15, TimeUnit.SECONDS),
                    secondFuture.get(15, TimeUnit.SECONDS)
            );

            List<AppointmentResponse> successes = outcomes.stream()
                    .filter(o -> o.response() != null)
                    .map(Outcome::response)
                    .toList();
            List<Throwable> failures = outcomes.stream()
                    .filter(o -> o.error() != null)
                    .map(Outcome::error)
                    .toList();

            assertThat(successes).hasSize(1);
            assertThat(successes.getFirst().id()).isNotNull();
            assertThat(successes.getFirst().createdAt()).isNotNull();
            assertThat(successes.getFirst().status()).isEqualTo(AppointmentStatus.BOOKED);

            assertThat(failures).hasSize(1);
            assertThat(failures.getFirst()).isInstanceOf(BookingConflictException.class);

            Integer activeCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM appointments WHERE doctor_id = ? AND appointment_time = ? AND status = 'BOOKED'",
                    Integer.class,
                    doctor.getId(),
                    slot
            );
            assertThat(activeCount).isEqualTo(1);
        } finally {
            executor.shutdownNow();
            boolean terminated = executor.awaitTermination(5, TimeUnit.SECONDS);
            // Delete only exact appointment IDs created by this test so pre-existing rows are untouched.
            for (Long id : createdIds) {
                jdbcTemplate.update("DELETE FROM appointments WHERE id = ?", id);
            }
            assertThat(terminated).isTrue();
        }
    }

    private Callable<Outcome> bookingTask(
            BookAppointmentRequest request,
            CountDownLatch ready,
            CountDownLatch start,
            ConcurrentLinkedQueue<Long> createdIds
    ) {
        return () -> {
            ready.countDown();
            if (!start.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting for concurrent start signal.");
            }
            try {
                AppointmentResponse response = appointmentService.bookAppointment(request);
                createdIds.add(response.id());
                return new Outcome(response, null);
            } catch (Throwable ex) {
                return new Outcome(null, ex);
            }
        };
    }

    private record Outcome(AppointmentResponse response, Throwable error) {
    }
}
