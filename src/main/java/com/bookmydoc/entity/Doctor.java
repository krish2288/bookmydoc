package com.bookmydoc.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;

@Entity
@Table(name = "doctors")
public class Doctor {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "specialty", nullable = false, length = 100)
    private String specialty;

    @Column(name = "consultation_fee", nullable = false, precision = 10, scale = 2)
    private BigDecimal consultationFee;

    @Column(name = "experience_years", nullable = false)
    private Integer experienceYears;

    protected Doctor() {
    }

    public Doctor(String name, String specialty, BigDecimal consultationFee, Integer experienceYears) {
        this.name = name;
        this.specialty = specialty;
        this.consultationFee = consultationFee;
        this.experienceYears = experienceYears;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getSpecialty() {
        return specialty;
    }

    public BigDecimal getConsultationFee() {
        return consultationFee;
    }

    public Integer getExperienceYears() {
        return experienceYears;
    }
}
