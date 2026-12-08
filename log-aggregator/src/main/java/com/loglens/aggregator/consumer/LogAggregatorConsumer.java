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
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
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
    @Transactional
    public void consumeBatch(List<LogEntry> entries) {
        if (entries == null || entries.isEmpty()) {
            return;
        }

        Instant now = Instant.now();
        List<LogEntryEntity> logEntities = new ArrayList<>(entries.size());
        List<AlertEntity> pendingAlerts = new ArrayList<>();
        List<AlertEvent> pendingEvents = new ArrayList<>();

        for (LogEntry logEntry : entries) {
            if (logEntry == null || logEntry.level() == null) {
                continue;
            }
            logEntities.add(LogEntryEntity.builder()
                    .id(logEntry.id())
                    .serviceName(logEntry.serviceName())
                    .level(logEntry.level().name())
                    .message(logEntry.message())
                    .timestamp(logEntry.timestamp())
                    .traceId(logEntry.traceId())
                    .createdAt(now)
                    .build());

            Optional<AlertEntity> maybeAlert = alertEngine.evaluate(logEntry);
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
            logEntryRepository.saveAll(logEntities);
            logsProcessed.addAndGet(logEntities.size());
            log.debug("Batch saved {} log entries", logEntities.size());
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
