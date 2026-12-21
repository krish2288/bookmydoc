package com.bookmydoc.repository;

import com.bookmydoc.entity.Doctor;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DoctorRepository extends JpaRepository<Doctor, Long> {

    List<Doctor> findBySpecialtyIgnoreCase(String specialty);

    List<Doctor> findBySpecialtyIgnoreCase(String specialty, Sort sort);

    Page<Doctor> findBySpecialtyIgnoreCase(String specialty, Pageable pageable);
}
