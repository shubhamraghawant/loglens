package com.loglens.query.controller;

import com.loglens.query.entity.AlertEntity;
import com.loglens.query.repository.AlertRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/alerts")
@RequiredArgsConstructor
@Tag(name = "Alerts", description = "Alert management API")
public class AlertController {

    private final AlertRepository alertRepository;

    @GetMapping
    @Operation(summary = "Get all alerts")
    public ResponseEntity<List<AlertEntity>> getAlerts(
            @RequestParam(required = false) Boolean acknowledged,
            @RequestParam(required = false) String severity) {
        String normalizedSeverity = StringUtils.hasText(severity) ? severity.trim().toUpperCase(Locale.ROOT) : null;
        if (acknowledged != null && normalizedSeverity != null) {
            return ResponseEntity.ok(
                    alertRepository.findByAcknowledgedAndSeverityOrderByCreatedAtDesc(acknowledged, normalizedSeverity));
        }
        if (normalizedSeverity != null) {
            return ResponseEntity.ok(alertRepository.findBySeverityOrderByCreatedAtDesc(normalizedSeverity));
        }
        if (acknowledged != null) {
            if (!acknowledged) {
                return ResponseEntity.ok(alertRepository.findByAcknowledgedFalseOrderByCreatedAtDesc());
            }
            return ResponseEntity.ok(alertRepository.findByAcknowledgedOrderByCreatedAtDesc(true));
        }
        return ResponseEntity.ok(alertRepository.findAll(Sort.by(Sort.Direction.DESC, "createdAt")));
    }

    @GetMapping("/active")
    @Operation(summary = "Get active (unacknowledged) critical alerts")
    public ResponseEntity<List<AlertEntity>> getActiveAlerts() {
        return ResponseEntity.ok(alertRepository.findByAcknowledgedFalseAndSeverityOrderByCreatedAtDesc("CRITICAL"));
    }

    @PatchMapping("/{id}/acknowledge")
    @Operation(summary = "Acknowledge an alert")
    public ResponseEntity<AlertEntity> acknowledgeAlert(@PathVariable UUID id) {
        return alertRepository.findById(id.toString())
                .map(alert -> {
                    if (alert.isAcknowledged()) {
                        return ResponseEntity.ok(alert);
                    }
                    alert.setAcknowledged(true);
                    return ResponseEntity.ok(alertRepository.save(alert));
                })
                .orElse(ResponseEntity.notFound().build());
    }
}
