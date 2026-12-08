package com.loglens.producer.service;

import com.loglens.common.model.LogEntry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class LogSimulatorServiceTest {

    @Mock
    private KafkaTemplate<String, LogEntry> kafkaTemplate;

    @Test
    void shouldEmitProperlyFormattedLogMessagesWhenRunning() {
        SimulationState state = new SimulationState();
        state.start();
        LogSimulatorService service = new LogSimulatorService(kafkaTemplate, state);

        for (int i = 0; i < 30; i++) {
            service.emitSimulatedLog();
        }

        ArgumentCaptor<LogEntry> captor = ArgumentCaptor.forClass(LogEntry.class);
        verify(kafkaTemplate, atLeastOnce()).send(eq("logs.raw"), org.mockito.ArgumentMatchers.anyString(), captor.capture());

        for (LogEntry entry : captor.getAllValues()) {
            assertThat(entry.message()).isNotBlank();
            assertThat(entry.message()).doesNotContain("%d", "%.2f", "%07d");
        }
    }
}
