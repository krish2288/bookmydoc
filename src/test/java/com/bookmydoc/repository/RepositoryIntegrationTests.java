package com.bookmydoc.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bookmydoc.TestcontainersConfiguration;
import com.bookmydoc.dto.DoctorAppointmentCountResponse;
import com.bookmydoc.entity.Appointment;
import com.bookmydoc.entity.AppointmentStatus;
import com.bookmydoc.entity.Doctor;
import com.bookmydoc.entity.Patient;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;

@Import(TestcontainersConfiguration.class)
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class RepositoryIntegrationTests {

    @Autowired
    private DoctorRepository doctorRepository;

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private AppointmentRepository appointmentRepository;

    @Autowired
    private DoctorAppointmentCountRepository doctorAppointmentCountRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void findBySpecialtyIgnoreCaseFiltersSeededDoctors() {
        List<Doctor> lower = doctorRepository.findBySpecialtyIgnoreCase("cardiology");
        List<Doctor> upper = doctorRepository.findBySpecialtyIgnoreCase("CARDIOLOGY");
        List<Doctor> single = doctorRepository.findBySpecialtyIgnoreCase("dermatology");
        List<Doctor> none = doctorRepository.findBySpecialtyIgnoreCase("Neurology");

        assertThat(lower).hasSize(2)
                .extracting(Doctor::getSpecialty)
                .containsOnly("Cardiology");
        assertThat(upper).extracting(Doctor::getId)
                .containsExactlyInAnyOrderElementsOf(lower.stream().map(Doctor::getId).toList());
        assertThat(single).hasSize(1)
                .extracting(Doctor::getSpecialty)
                .containsExactly("Dermatology");
        assertThat(none).isEmpty();
    }

    @Test
    void saveAndReloadAppointmentPopulatesGeneratedFieldsAndAssociations() {
        Doctor doctor = doctorRepository.findAll().getFirst();
        Patient patient = patientRepository.findAll().getFirst();
        assertThat(patientRepository.findById(patient.getId())).isPresent();

        LocalDateTime slot = LocalDateTime.of(2027, 1, 15, 10, 0);
        Appointment saved = appointmentRepository.saveAndFlush(
                new Appointment(doctor, patient, slot, AppointmentStatus.BOOKED)
        );

        Long appointmentId = saved.getId();
        Instant createdAt = saved.getCreatedAt();
        assertThat(appointmentId).isNotNull();
        assertThat(createdAt).isNotNull();

        // Clear the persistence context so assertions read back from PostgreSQL.
        entityManager.clear();

        Appointment reloaded = appointmentRepository.findById(appointmentId).orElseThrow();
        assertThat(reloaded.getId()).isEqualTo(appointmentId);
        assertThat(reloaded.getCreatedAt()).isNotNull();
        assertThat(reloaded.getAppointmentTime()).isEqualTo(slot);
        assertThat(reloaded.getStatus()).isEqualTo(AppointmentStatus.BOOKED);
        assertThat(reloaded.getDoctor().getId()).isEqualTo(doctor.getId());
        assertThat(reloaded.getDoctor().getName()).isEqualTo(doctor.getName());
        assertThat(reloaded.getPatient().getId()).isEqualTo(patient.getId());
        assertThat(reloaded.getPatient().getName()).isEqualTo(patient.getName());
    }

    @Test
    void findByPatientIdOrdersHistoryDescendingAndExcludesOtherPatients() {
        List<Doctor> doctors = doctorRepository.findAll();
        List<Patient> patients = patientRepository.findAll();
        Doctor doctor = doctors.getFirst();
        Patient targetPatient = patients.get(0);
        Patient otherPatient = patients.get(1);

        LocalDateTime earlier = LocalDateTime.of(2027, 2, 1, 9, 0);
        LocalDateTime later = LocalDateTime.of(2027, 2, 2, 11, 30);

        Appointment first = appointmentRepository.saveAndFlush(
                new Appointment(doctor, targetPatient, earlier, AppointmentStatus.BOOKED)
        );
        Appointment second = appointmentRepository.saveAndFlush(
                new Appointment(doctor, targetPatient, later, AppointmentStatus.CANCELLED)
        );
        appointmentRepository.saveAndFlush(
                new Appointment(doctors.get(1), otherPatient, later, AppointmentStatus.BOOKED)
        );

        entityManager.clear();

        List<Appointment> history = appointmentRepository.findByPatientIdOrderByAppointmentTimeDesc(
                targetPatient.getId()
        );
        assertThat(history).extracting(Appointment::getId)
                .containsExactly(second.getId(), first.getId());
    }

    @Test
    void duplicateBookedSlotIsRejectedByPartialUniqueIndex() {
        Doctor doctor = doctorRepository.findAll().getFirst();
        List<Patient> patients = patientRepository.findAll();
        LocalDateTime slot = LocalDateTime.of(2027, 3, 10, 14, 0);

        appointmentRepository.saveAndFlush(
                new Appointment(doctor, patients.get(0), slot, AppointmentStatus.BOOKED)
        );

        Appointment duplicate = new Appointment(doctor, patients.get(1), slot, AppointmentStatus.BOOKED);
        assertThatThrownBy(() -> appointmentRepository.saveAndFlush(duplicate))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasCauseInstanceOf(ConstraintViolationException.class)
                .satisfies(ex -> {
                    ConstraintViolationException cve = (ConstraintViolationException) ex.getCause();
                    assertThat(cve.getConstraintName()).isEqualTo("uq_doctor_booked_slot");
                });
    }

    @Test
    void findAppointmentTimesFiltersByDoctorStatusAndHalfOpenRange() {
        List<Doctor> doctors = doctorRepository.findAll();
        List<Patient> patients = patientRepository.findAll();
        Doctor target = doctors.get(0);
        Doctor other = doctors.get(1);
        Patient patient = patients.getFirst();

        LocalDateTime rangeStart = LocalDateTime.of(2027, 4, 10, 9, 0);
        LocalDateTime rangeEnd = LocalDateTime.of(2027, 4, 10, 17, 0);

        appointmentRepository.saveAndFlush(
                new Appointment(target, patient, rangeStart, AppointmentStatus.BOOKED)
        );
        appointmentRepository.saveAndFlush(
                new Appointment(target, patient, LocalDateTime.of(2027, 4, 10, 10, 0), AppointmentStatus.CANCELLED)
        );
        appointmentRepository.saveAndFlush(
                new Appointment(other, patient, LocalDateTime.of(2027, 4, 10, 11, 0), AppointmentStatus.BOOKED)
        );
        appointmentRepository.saveAndFlush(
                new Appointment(target, patient, rangeEnd, AppointmentStatus.BOOKED)
        );
        appointmentRepository.saveAndFlush(
                new Appointment(target, patient, LocalDateTime.of(2027, 4, 10, 16, 30), AppointmentStatus.BOOKED)
        );

        entityManager.clear();

        List<LocalDateTime> booked = appointmentRepository.findAppointmentTimesByDoctorAndStatusInRange(
                target.getId(),
                AppointmentStatus.BOOKED,
                rangeStart,
                rangeEnd
        );
        assertThat(booked).containsExactlyInAnyOrder(
                rangeStart,
                LocalDateTime.of(2027, 4, 10, 16, 30)
        );
    }

    @Test
    void findDoctorAppointmentCountsExcludesCancelledAndOrdersDeterministically() {
        List<Doctor> doctors = doctorRepository.findAll().stream()
                .sorted(Comparator.comparing(Doctor::getId))
                .toList();
        assertThat(doctors).hasSize(5);
        Patient patient = patientRepository.findAll().getFirst();

        appointmentRepository.saveAndFlush(
                new Appointment(doctors.get(0), patient, LocalDateTime.of(2027, 5, 1, 9, 0), AppointmentStatus.BOOKED)
        );
        appointmentRepository.saveAndFlush(
                new Appointment(doctors.get(0), patient, LocalDateTime.of(2027, 5, 1, 10, 0), AppointmentStatus.CANCELLED)
        );
        appointmentRepository.saveAndFlush(
                new Appointment(doctors.get(1), patient, LocalDateTime.of(2027, 5, 1, 9, 0), AppointmentStatus.BOOKED)
        );
        appointmentRepository.saveAndFlush(
                new Appointment(doctors.get(1), patient, LocalDateTime.of(2027, 5, 1, 10, 0), AppointmentStatus.BOOKED)
        );
        appointmentRepository.saveAndFlush(
                new Appointment(doctors.get(2), patient, LocalDateTime.of(2027, 5, 1, 9, 0), AppointmentStatus.BOOKED)
        );
        appointmentRepository.saveAndFlush(
                new Appointment(doctors.get(3), patient, LocalDateTime.of(2027, 5, 1, 9, 0), AppointmentStatus.CANCELLED)
        );

        entityManager.clear();

        List<DoctorAppointmentCountResponse> counts =
                doctorAppointmentCountRepository.findDoctorAppointmentCounts(AppointmentStatus.BOOKED);

        assertThat(counts).containsExactly(
                new DoctorAppointmentCountResponse(doctors.get(1).getId(), doctors.get(1).getName(), 2L),
                new DoctorAppointmentCountResponse(doctors.get(0).getId(), doctors.get(0).getName(), 1L),
                new DoctorAppointmentCountResponse(doctors.get(2).getId(), doctors.get(2).getName(), 1L),
                new DoctorAppointmentCountResponse(doctors.get(3).getId(), doctors.get(3).getName(), 0L),
                new DoctorAppointmentCountResponse(doctors.get(4).getId(), doctors.get(4).getName(), 0L)
        );
    }
}
