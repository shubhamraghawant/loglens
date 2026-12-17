package com.loglens.aggregator.consumer;

import com.loglens.aggregator.entity.AlertEntity;
import com.loglens.aggregator.entity.LogEntryEntity;
import com.loglens.aggregator.repository.AlertRepository;
import com.loglens.aggregator.repository.LogEntryRepository;
import com.loglens.aggregator.service.ThresholdAlertEngine;
import com.loglens.common.model.AlertEvent;
import com.loglens.common.model.LogEntry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;

@Slf4j
@Component
@RequiredArgsConstructor
public class LogAggregatorConsumer {

    private final LogEntryRepository logEntryRepository;
    private final AlertRepository alertRepository;
    private final ThresholdAlertEngine alertEngine;
    private final KafkaTemplate<String, AlertEvent> alertKafkaTemplate;

    private final AtomicLong logsProcessed = new AtomicLong(0);
    private final AtomicLong alertsFired = new AtomicLong(0);

    @KafkaListener(topics = "logs.raw", groupId = "loglens-aggregator",
                   containerFactory = "kafkaListenerContainerFactory")
    public void consumeBatch(List<LogEntry> entries) {
        if (entries == null || entries.isEmpty()) {
            return;
        }

        Instant now = Instant.now();
        List<LogEntryEntity> logEntities = new ArrayList<>(entries.size());
        Set<String> seenIds = new HashSet<>(entries.size());
        List<AlertEntity> pendingAlerts = new ArrayList<>();
        List<AlertEvent> pendingEvents = new ArrayList<>();

        for (LogEntry logEntry : entries) {
            if (logEntry == null || logEntry.level() == null) {
                continue;
            }
            String entryId = (logEntry.id() != null && !logEntry.id().isBlank())
                    ? logEntry.id()
                    : UUID.randomUUID().toString();
            if (!seenIds.add(entryId)) {
                continue;
            }
            String serviceName = (logEntry.serviceName() != null && !logEntry.serviceName().isBlank())
                    ? logEntry.serviceName()
                    : "unknown";
            Instant entryTimestamp = logEntry.timestamp() != null ? logEntry.timestamp() : now;

            logEntities.add(LogEntryEntity.builder()
                    .id(entryId)
                    .serviceName(serviceName)
                    .level(logEntry.level().name())
                    .message(logEntry.message())
                    .timestamp(entryTimestamp)
                    .traceId(logEntry.traceId())
                    .createdAt(now)
                    .build());

            LogEntry normalizedEntry = new LogEntry(
                    entryId,
                    serviceName,
                    logEntry.level(),
                    logEntry.message(),
                    entryTimestamp,
                    logEntry.traceId()
            );

            Optional<AlertEntity> maybeAlert = alertEngine.evaluate(normalizedEntry);
            maybeAlert.ifPresent(alert -> {
                pendingAlerts.add(alert);
                pendingEvents.add(new AlertEvent(
                        alert.getId(),
                        alert.getServiceName(),
                        logEntry.level(),
                        alert.getCount(),
                        alert.getThreshold(),
                        60,
                        alert.getCreatedAt(),
                        alert.getSeverity()
                ));
            });
        }

        if (!logEntities.isEmpty()) {
            int persisted = persistLogsSafely(logEntities);
            logsProcessed.addAndGet(persisted);
            log.debug("Batch saved {} log entries", persisted);
        }

        if (!pendingAlerts.isEmpty()) {
            alertRepository.saveAll(pendingAlerts);
            alertsFired.addAndGet(pendingAlerts.size());

            for (AlertEvent event : pendingEvents) {
                CompletableFuture<SendResult<String, AlertEvent>> future =
                        alertKafkaTemplate.send("logs.alerts", event.id(), event);
                if (future != null) {
                    future.whenComplete((res, ex) -> {
                        if (ex != null) {
                            log.error("Failed to publish alert {}: {}", event.id(), ex.getMessage(), ex);
                        } else {
                            log.warn("Alert fired and published: [{}] {} - {} events",
                                    event.severity(), event.serviceName(), event.count());
                        }
                    });
                }
            }
        }
    }

    private int persistLogsSafely(List<LogEntryEntity> logEntities) {
        try {
            logEntryRepository.saveAll(logEntities);
            return logEntities.size();
        } catch (DataIntegrityViolationException ex) {
            log.warn("Batch insert hit duplicate/constraint violation, falling back to per-entry idempotent save");
            int savedCount = 0;
            for (LogEntryEntity entity : logEntities) {
                if (!logEntryRepository.existsById(entity.getId())) {
                    try {
                        logEntryRepository.save(entity);
                        savedCount++;
                    } catch (DataIntegrityViolationException itemEx) {
                        log.warn("Skipping log entry {} due to constraint violation: {}",
                                entity.getId(), itemEx.getMessage());
                    }
                }
            }
            return savedCount;
        }
    }

    public void consume(LogEntry logEntry) {
        if (logEntry != null) {
            consumeBatch(List.of(logEntry));
        }
    }

    public long getLogsProcessed() {
        return logsProcessed.get();
    }

    public long getAlertsFired() {
        return alertsFired.get();
    }
}
