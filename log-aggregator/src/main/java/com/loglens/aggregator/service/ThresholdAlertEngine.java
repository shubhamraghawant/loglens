package com.loglens.aggregator.service;

import com.loglens.aggregator.entity.AlertEntity;
import com.loglens.common.enums.LogLevel;
import com.loglens.common.model.LogEntry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
public class ThresholdAlertEngine {

    // Key format: serviceName::level
    private final ConcurrentHashMap<String, Deque<Instant>> eventWindows = new ConcurrentHashMap<>();
    private final Clock clock;

    record AlertRule(LogLevel level, int threshold, int windowSeconds, String severity) {}

    private static final int MAX_WINDOW_SECONDS = 60;

    private static final List<AlertRule> RULES = List.of(
            new AlertRule(LogLevel.ERROR, 25, 60, "CRITICAL"),
            new AlertRule(LogLevel.ERROR, 10, 60, "WARN"),
            new AlertRule(LogLevel.FATAL, 3, 60, "CRITICAL")
    );

    @Autowired
    public ThresholdAlertEngine() {
        this(Clock.systemUTC());
    }

    ThresholdAlertEngine(Clock clock) {
        this.clock = clock;
    }

    public Optional<AlertEntity> evaluate(LogEntry entry) {
        if (entry == null || entry.level() == null
                || entry.level() == LogLevel.INFO || entry.level() == LogLevel.WARN) {
            return Optional.empty();
        }

        String key = entry.serviceName() + "::" + entry.level().name();
        Instant now = clock.instant();
        Instant maxCutoff = now.minus(MAX_WINDOW_SECONDS, ChronoUnit.SECONDS);

        AlertRule[] bestMatchHolder = new AlertRule[1];
        int[] matchCountHolder = new int[1];

        eventWindows.compute(key, (k, deque) -> {
            if (deque == null) {
                deque = new ArrayDeque<>();
            }
            // Always prune expired timestamps first so inactive/sub-threshold bursts never leak memory
            while (!deque.isEmpty() && !deque.peekFirst().isAfter(maxCutoff)) {
                deque.pollFirst();
            }
            deque.addLast(now);

            AlertRule bestMatch = null;
            int matchCount = 0;

            for (AlertRule rule : RULES) {
                if (rule.level() != entry.level()) {
                    continue;
                }
                long count;
                if (rule.windowSeconds() == MAX_WINDOW_SECONDS) {
                    count = deque.size();
                } else {
                    Instant cutoff = now.minus(rule.windowSeconds(), ChronoUnit.SECONDS);
                    count = countSince(deque, cutoff);
                }

                if (count >= rule.threshold()) {
                    if (bestMatch == null || severityScore(rule.severity()) > severityScore(bestMatch.severity())) {
                        bestMatch = rule;
                        matchCount = (int) count;
                    }
                }
            }

            bestMatchHolder[0] = bestMatch;
            matchCountHolder[0] = matchCount;
            return deque;
        });

        AlertRule rule = bestMatchHolder[0];
        if (rule == null) {
            return Optional.empty();
        }

        int count = matchCountHolder[0];
        AlertEntity alert = AlertEntity.builder()
                .id(UUID.randomUUID().toString())
                .serviceName(entry.serviceName())
                .level(entry.level().name())
                .count(count)
                .threshold(rule.threshold())
                .message(String.format("[%s] %s: %d occurrences of %s in %ds (threshold: %d)",
                        rule.severity(), entry.serviceName(), count, entry.level().name(),
                        rule.windowSeconds(), rule.threshold()))
                .severity(rule.severity())
                .createdAt(now)
                .acknowledged(false)
                .build();

        log.warn("Alert triggered: {} - {} {} events in {}s", rule.severity(),
                entry.serviceName(), count, rule.windowSeconds());

        return Optional.of(alert);
    }

    /**
     * Periodically removes empty or fully expired windows so retired services don't retain heap entries.
     */
    @Scheduled(fixedDelay = 60_000)
    public void evictStaleWindows() {
        Instant maxCutoff = clock.instant().minus(MAX_WINDOW_SECONDS, ChronoUnit.SECONDS);
        for (String key : eventWindows.keySet()) {
            eventWindows.computeIfPresent(key, (k, deque) -> {
                while (!deque.isEmpty() && !deque.peekFirst().isAfter(maxCutoff)) {
                    deque.pollFirst();
                }
                return deque.isEmpty() ? null : deque;
            });
        }
    }

    public void reset() {
        eventWindows.clear();
    }

    public int getWindowSize(String serviceName, LogLevel level) {
        String key = serviceName + "::" + level.name();
        Instant maxCutoff = clock.instant().minus(MAX_WINDOW_SECONDS, ChronoUnit.SECONDS);
        Deque<Instant> updated = eventWindows.computeIfPresent(key, (k, deque) -> {
            while (!deque.isEmpty() && !deque.peekFirst().isAfter(maxCutoff)) {
                deque.pollFirst();
            }
            return deque.isEmpty() ? null : deque;
        });
        return updated == null ? 0 : updated.size();
    }

    int getTrackedKeyCount() {
        return eventWindows.size();
    }

    private long countSince(Deque<Instant> deque, Instant cutoff) {
        long count = 0;
        Iterator<Instant> it = deque.descendingIterator();
        while (it.hasNext() && it.next().isAfter(cutoff)) {
            count++;
        }
        return count;
    }

    private int severityScore(String severity) {
        return "CRITICAL".equals(severity) ? 2 : 1;
    }
}
