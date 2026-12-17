package com.loglens.aggregator.service;

import com.loglens.common.enums.LogLevel;
import com.loglens.common.model.LogEntry;
import com.loglens.aggregator.entity.AlertEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ThresholdAlertEngineTest {

    private ThresholdAlertEngine engine;

    @BeforeEach
    void setUp() {
        engine = new ThresholdAlertEngine();
    }

    private LogEntry buildEntry(String service, LogLevel level) {
        return new LogEntry(UUID.randomUUID().toString(), service, level, "Test message", Instant.now(), UUID.randomUUID().toString());
    }

    @Test
    void shouldNotAlertBelowThreshold() {
        for (int i = 0; i < 5; i++) {
            Optional<AlertEntity> alert = engine.evaluate(buildEntry("order-service", LogLevel.ERROR));
            assertThat(alert).isEmpty();
        }
    }

    @Test
    void shouldFireWarnAlertOnTenErrors() {
        Optional<AlertEntity> alert = Optional.empty();
        for (int i = 0; i < 11; i++) {
            alert = engine.evaluate(buildEntry("payment-service", LogLevel.ERROR));
        }
        assertThat(alert).isPresent();
        assertThat(alert.get().getSeverity()).isEqualTo("WARN");
    }

    @Test
    void shouldFireCriticalAlertOnFourFatals() {
        Optional<AlertEntity> alert = Optional.empty();
        for (int i = 0; i < 4; i++) {
            alert = engine.evaluate(buildEntry("user-service", LogLevel.FATAL));
        }
        assertThat(alert).isPresent();
        assertThat(alert.get().getSeverity()).isEqualTo("CRITICAL");
    }

    @Test
    void shouldPruneExpiredSubThresholdEventsAndStaleKeys() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        ThresholdAlertEngine timedEngine = new ThresholdAlertEngine(clock);

        for (int i = 0; i < 6; i++) {
            assertThat(timedEngine.evaluate(buildEntry("inventory-service", LogLevel.ERROR))).isEmpty();
        }
        assertThat(timedEngine.getWindowSize("inventory-service", LogLevel.ERROR)).isEqualTo(6);

        clock.advance(Duration.ofSeconds(61));
        for (int i = 0; i < 6; i++) {
            assertThat(timedEngine.evaluate(buildEntry("inventory-service", LogLevel.ERROR))).isEmpty();
        }
        // Only the 6 events inside the current 60s window should remain
        assertThat(timedEngine.getWindowSize("inventory-service", LogLevel.ERROR)).isEqualTo(6);

        clock.advance(Duration.ofSeconds(61));
        timedEngine.evictStaleWindows();
        assertThat(timedEngine.getTrackedKeyCount()).isZero();
    }

    private static final class MutableClock extends Clock {
        private Instant current;

        private MutableClock(Instant initial) {
            this.current = initial;
        }

        void advance(Duration duration) {
            this.current = this.current.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
