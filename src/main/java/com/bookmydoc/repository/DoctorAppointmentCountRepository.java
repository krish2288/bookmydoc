package com.bookmydoc.repository;

import com.bookmydoc.dto.DoctorAppointmentCountResponse;
import com.bookmydoc.entity.AppointmentStatus;
import com.bookmydoc.entity.Doctor;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface DoctorAppointmentCountRepository extends Repository<Doctor, Long> {

    // Keep the status filter in the LEFT JOIN ON clause so doctors with no BOOKED rows still return 0.
    @Query("""
            SELECT new com.bookmydoc.dto.DoctorAppointmentCountResponse(
                d.id,
                d.name,
                COUNT(a.id)
            )
            FROM Doctor d
            LEFT JOIN Appointment a ON a.doctor = d AND a.status = :status
            GROUP BY d.id, d.name
            ORDER BY COUNT(a.id) DESC, d.id ASC
            """)
    List<DoctorAppointmentCountResponse> findDoctorAppointmentCounts(@Param("status") AppointmentStatus status);
}
