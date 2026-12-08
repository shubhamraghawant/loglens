package com.loglens.aggregator.consumer;

import com.loglens.aggregator.repository.AlertRepository;
import com.loglens.aggregator.repository.LogEntryRepository;
import com.loglens.aggregator.service.ThresholdAlertEngine;
import com.loglens.common.enums.LogLevel;
import com.loglens.common.model.AlertEvent;
import com.loglens.common.model.LogEntry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class LogAggregatorConsumerTest {

    @Mock
    private LogEntryRepository logEntryRepository;

    @Mock
    private AlertRepository alertRepository;

    @Mock
    private KafkaTemplate<String, AlertEvent> alertKafkaTemplate;

    @Test
    void shouldBatchPersistLogsAndPublishTriggeredAlerts() {
        ThresholdAlertEngine alertEngine = new ThresholdAlertEngine();
        LogAggregatorConsumer consumer = new LogAggregatorConsumer(
                logEntryRepository, alertRepository, alertEngine, alertKafkaTemplate);

        List<LogEntry> batch = List.of(
                new LogEntry(UUID.randomUUID().toString(), "payment-service", LogLevel.FATAL, "Fatal 1", Instant.now(), "t1"),
                new LogEntry(UUID.randomUUID().toString(), "payment-service", LogLevel.FATAL, "Fatal 2", Instant.now(), "t2"),
                new LogEntry(UUID.randomUUID().toString(), "payment-service", LogLevel.FATAL, "Fatal 3", Instant.now(), "t3")
        );

        consumer.consumeBatch(batch);

        verify(logEntryRepository, times(1)).saveAll(anyList());
        verify(alertRepository, times(1)).saveAll(anyList());
        verify(alertKafkaTemplate, times(1)).send(eq("logs.alerts"), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any(AlertEvent.class));
        assertThat(consumer.getLogsProcessed()).isEqualTo(3);
        assertThat(consumer.getAlertsFired()).isEqualTo(1);
    }
}
