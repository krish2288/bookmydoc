package com.bookmydoc.controller;

import com.bookmydoc.dto.DoctorResponse;
import com.bookmydoc.service.DoctorService;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/doctors")
public class DoctorController {

    private static final int DEFAULT_PAGE = 0;
    private static final int DEFAULT_SIZE = 10;
    private static final int MAX_SIZE = 100;
    private static final Set<String> ALLOWED_SORT_FIELDS =
            Set.of("id", "name", "specialty", "consultationFee", "experienceYears");

    private final DoctorService doctorService;

    public DoctorController(DoctorService doctorService) {
        this.doctorService = doctorService;
    }

    @GetMapping
    public ResponseEntity<List<DoctorResponse>> getDoctors(
            @RequestParam(name = "specialty", required = false) String specialty,
            @RequestParam(name = "page", required = false) String page,
            @RequestParam(name = "size", required = false) String size,
            @RequestParam(name = "sort", required = false) String sort
    ) {
        if (page == null && size == null) {
            List<DoctorResponse> doctors = (sort == null)
                    ? doctorService.getDoctors(specialty)
                    : doctorService.getDoctors(specialty, parseSort(sort));
            return ResponseEntity.ok(doctors);
        }

        int resolvedPage = (page != null) ? parseIntParam(page, "page") : DEFAULT_PAGE;
        int resolvedSize = (size != null) ? parseIntParam(size, "size") : DEFAULT_SIZE;
        if (resolvedPage < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Page index must not be negative.");
        }
        if (resolvedSize < 1 || resolvedSize > MAX_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Page size must be between 1 and 100.");
        }
        // Spring Data JPA rejects offsets above Integer.MAX_VALUE in PageableUtils.getOffsetAsInteger.
        if ((long) resolvedPage * resolvedSize > Integer.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Page offset exceeds maximum supported value.");
        }

        Sort effectiveSort = withIdTieBreaker(sort == null ? Sort.unsorted() : parseSort(sort));
        Pageable pageable = PageRequest.of(resolvedPage, resolvedSize, effectiveSort);
        Page<DoctorResponse> result = doctorService.getDoctors(specialty, pageable);
        return ResponseEntity.ok()
                .header("X-Total-Count", String.valueOf(result.getTotalElements()))
                .header("X-Total-Pages", String.valueOf(result.getTotalPages()))
                .header("X-Page", String.valueOf(result.getNumber()))
                .header("X-Page-Size", String.valueOf(result.getSize()))
                .body(result.getContent());
    }

    @GetMapping("/{id}")
    public DoctorResponse getDoctorById(@PathVariable Long id) {
        return doctorService.getDoctorById(id);
    }

    @GetMapping("/{id}/availability")
    public List<LocalDateTime> getDoctorAvailability(
            @PathVariable Long id,
            @RequestParam("date") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date
    ) {
        return doctorService.getDoctorAvailability(id, date);
    }

    private static int parseIntParam(String value, String name) {
        // Bind page/size as String so explicit empty values (e.g. ?page=) are not coerced to null by Spring.
        if (value.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid value for parameter '" + name + "'.");
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid value for parameter '" + name + "'.");
        }
    }

    private static Sort parseSort(String sortParam) {
        if (sortParam.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid sort parameter.");
        }
        // Keep empty segments so trailing commas like "name," are rejected instead of ignored.
        String[] parts = sortParam.split(",", -1);
        if (parts.length > 2) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid sort parameter.");
        }
        String field = parts[0].trim();
        if (!ALLOWED_SORT_FIELDS.contains(field)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid sort field.");
        }
        Sort.Direction direction = Sort.Direction.ASC;
        if (parts.length == 2) {
            String dir = parts[1].trim();
            if ("asc".equalsIgnoreCase(dir)) {
                direction = Sort.Direction.ASC;
            } else if ("desc".equalsIgnoreCase(dir)) {
                direction = Sort.Direction.DESC;
            } else {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid sort direction.");
            }
        }
        return Sort.by(direction, field);
    }

    private static Sort withIdTieBreaker(Sort sort) {
        // Ensure deterministic PostgreSQL pagination order when the primary sort column has ties.
        return (sort.getOrderFor("id") != null)
                ? sort
                : sort.and(Sort.by(Sort.Order.asc("id")));
    }
}
