package com.bookmydoc.repository;

import com.bookmydoc.entity.Appointment;
import com.bookmydoc.entity.AppointmentStatus;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AppointmentRepository extends JpaRepository<Appointment, Long> {

    List<Appointment> findByPatientIdOrderByAppointmentTimeDesc(Long patientId);

    @Query("""
            SELECT a.appointmentTime
            FROM Appointment a
            WHERE a.doctor.id = :doctorId
              AND a.status = :status
              AND a.appointmentTime >= :rangeStart
              AND a.appointmentTime < :rangeEnd
            """)
    List<LocalDateTime> findAppointmentTimesByDoctorAndStatusInRange(
            @Param("doctorId") Long doctorId,
            @Param("status") AppointmentStatus status,
            @Param("rangeStart") LocalDateTime rangeStart,
            @Param("rangeEnd") LocalDateTime rangeEnd
    );
}
