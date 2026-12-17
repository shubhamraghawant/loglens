package com.loglens.query.controller;

import com.loglens.query.dto.ServiceStats;
import com.loglens.query.entity.LogEntryEntity;
import com.loglens.query.repository.LogEntryRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@RestController
@RequestMapping("/api/v1/logs")
@RequiredArgsConstructor
@Tag(name = "Log Query", description = "Query and search log entries")
public class LogQueryController {

    private static final int MAX_PAGE_SIZE = 100;

    private final LogEntryRepository logEntryRepository;

    @GetMapping
    @Operation(summary = "Query logs with optional filters")
    public ResponseEntity<Page<LogEntryEntity>> getLogs(
            @RequestParam(required = false) String serviceName,
            @RequestParam(required = false) String level,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        if (from != null && to != null && from.isAfter(to)) {
            throw new IllegalArgumentException("'from' timestamp must not be after 'to' timestamp");
        }

        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), MAX_PAGE_SIZE);
        PageRequest pageable = PageRequest.of(safePage, safeSize, Sort.by("timestamp").descending());
        String normalizedService = StringUtils.hasText(serviceName) ? serviceName.trim() : null;
        String normalizedLevel = StringUtils.hasText(level) ? level.trim().toUpperCase(Locale.ROOT) : null;

        if (from != null || to != null) {
            Specification<LogEntryEntity> spec = (root, query, cb) -> {
                List<Predicate> predicates = new ArrayList<>();
                if (normalizedService != null) {
                    predicates.add(cb.equal(root.get("serviceName"), normalizedService));
                }
                if (normalizedLevel != null) {
                    predicates.add(cb.equal(root.get("level"), normalizedLevel));
                }
                if (from != null) {
                    predicates.add(cb.greaterThanOrEqualTo(root.get("timestamp"), from));
                }
                if (to != null) {
                    predicates.add(cb.lessThanOrEqualTo(root.get("timestamp"), to));
                }
                return cb.and(predicates.toArray(new Predicate[0]));
            };
            return ResponseEntity.ok(logEntryRepository.findAll(spec, pageable));
        }

        if (normalizedService != null && normalizedLevel != null) {
            return ResponseEntity.ok(logEntryRepository.findByServiceNameAndLevel(normalizedService, normalizedLevel, pageable));
        } else if (normalizedService != null) {
            return ResponseEntity.ok(logEntryRepository.findByServiceName(normalizedService, pageable));
        } else if (normalizedLevel != null) {
            return ResponseEntity.ok(logEntryRepository.findByLevel(normalizedLevel, pageable));
        }
        return ResponseEntity.ok(logEntryRepository.findAll(pageable));
    }

    @GetMapping("/services")
    @Operation(summary = "Get list of distinct service names")
    public ResponseEntity<List<String>> getServices() {
        return ResponseEntity.ok(logEntryRepository.findDistinctServiceNames());
    }

    @GetMapping("/stats")
    @Operation(summary = "Get log counts by service and level for last 24 hours")
    public ResponseEntity<List<ServiceStats>> getStats() {
        Instant since = Instant.now().minus(24, ChronoUnit.HOURS);
        List<Object[]> raw = logEntryRepository.countByServiceAndLevelSince(since);

        Map<String, ServiceStats> statsMap = new TreeMap<>();
        for (Object[] row : raw) {
            String svc = (String) row[0];
            String lvl = (String) row[1];
            long cnt = ((Number) row[2]).longValue();
            ServiceStats s = statsMap.computeIfAbsent(svc, k -> new ServiceStats(k, 0, 0, 0, 0));
            if (lvl != null) {
                switch (lvl) {
                    case "INFO" -> s.setInfoCount(cnt);
                    case "WARN" -> s.setWarnCount(cnt);
                    case "ERROR" -> s.setErrorCount(cnt);
                    case "FATAL" -> s.setFatalCount(cnt);
                }
            }
        }
        return ResponseEntity.ok(new ArrayList<>(statsMap.values()));
    }
}
