package com.bookmydoc.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.bookmydoc.TestcontainersConfiguration;
import com.bookmydoc.dto.AppointmentResponse;
import com.bookmydoc.dto.BookAppointmentRequest;
import com.bookmydoc.entity.AppointmentStatus;
import com.bookmydoc.entity.Doctor;
import com.bookmydoc.entity.Patient;
import com.bookmydoc.repository.DoctorRepository;
import com.bookmydoc.repository.PatientRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class AppointmentLifecycleIntegrationTests {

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
    void cancelledAppointmentRetainsHistoryAndAllowsRebookingSameSlot() {
        Doctor doctor = doctorRepository.findAll().getFirst();
        Patient patient = patientRepository.findAll().getFirst();
        LocalDateTime slot = LocalDateTime.now(clinicClock)
                .plusDays(45)
                .withHour(11)
                .withMinute(0)
                .withSecond(0)
                .withNano(0);
        List<Long> createdIds = new ArrayList<>();

        try {
            // Each service call runs in its own committed transaction (no test-level @Transactional).
            AppointmentResponse firstBooking = appointmentService.bookAppointment(
                    new BookAppointmentRequest(doctor.getId(), patient.getId(), slot)
            );
            createdIds.add(firstBooking.id());
            assertThat(firstBooking.status()).isEqualTo(AppointmentStatus.BOOKED);

            AppointmentResponse cancelled = appointmentService.cancelAppointment(firstBooking.id());
            assertThat(cancelled.id()).isEqualTo(firstBooking.id());
            assertThat(cancelled.status()).isEqualTo(AppointmentStatus.CANCELLED);

            String persistedStatus = jdbcTemplate.queryForObject(
                    "SELECT status FROM appointments WHERE id = ?",
                    String.class,
                    firstBooking.id()
            );
            assertThat(persistedStatus).isEqualTo("CANCELLED");

            AppointmentResponse rebooked = appointmentService.bookAppointment(
                    new BookAppointmentRequest(doctor.getId(), patient.getId(), slot)
            );
            createdIds.add(rebooked.id());
            assertThat(rebooked.id()).isNotEqualTo(firstBooking.id());
            assertThat(rebooked.status()).isEqualTo(AppointmentStatus.BOOKED);

            Integer activeCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM appointments WHERE doctor_id = ? AND appointment_time = ? AND status = 'BOOKED'",
                    Integer.class,
                    doctor.getId(),
                    slot
            );
            assertThat(activeCount).isEqualTo(1);

            List<AppointmentResponse> history = appointmentService.getPatientAppointments(patient.getId());
            assertThat(history).extracting(AppointmentResponse::id)
                    .contains(firstBooking.id(), rebooked.id());
            assertThat(history)
                    .filteredOn(a -> a.id().equals(firstBooking.id()))
                    .extracting(AppointmentResponse::status)
                    .containsExactly(AppointmentStatus.CANCELLED);
            assertThat(history)
                    .filteredOn(a -> a.id().equals(rebooked.id()))
                    .extracting(AppointmentResponse::status)
                    .containsExactly(AppointmentStatus.BOOKED);
        } finally {
            // Delete only exact appointment IDs created by this test so pre-existing rows are untouched.
            for (Long id : createdIds) {
                jdbcTemplate.update("DELETE FROM appointments WHERE id = ?", id);
            }
        }
    }
}
