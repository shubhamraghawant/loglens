package com.loglens.producer.service;

import com.loglens.common.enums.LogLevel;
import com.loglens.common.model.LogEntry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class LogSimulatorService {

    private static final String TOPIC = "logs.raw";
    private static final Pattern FORMAT_SPECIFIER_PATTERN = Pattern.compile("%(?:\\d*\\.\\d+|\\d*)([dsf])");
    private final KafkaTemplate<String, LogEntry> kafkaTemplate;
    private final SimulationState simulationState;

    private record MessageTemplate(String template, List<Character> argTypes) {}

    private static final List<String> SERVICES = List.of(
            "order-service",
            "payment-service",
            "user-service",
            "inventory-service",
            "notification-service"
    );

    private static final Map<String, List<String>> SERVICE_MESSAGES = Map.of(
            "order-service", List.of(
                    "Processing order #%d for customer %d",
                    "Order #%d created successfully",
                    "Order #%d payment confirmed",
                    "Failed to process order #%d: insufficient stock",
                    "Order #%d dispatched to warehouse",
                    "Order cancellation requested for order #%d",
                    "Order #%d delivery scheduled"
            ),
            "payment-service", List.of(
                    "Payment gateway timeout for transaction %d",
                    "Payment of $%.2f processed successfully for order #%d",
                    "Refund initiated for order #%d",
                    "Payment declined: insufficient funds for customer %d",
                    "Fraud detection triggered for transaction %d",
                    "Payment method validation failed for customer %d",
                    "Stripe webhook received for charge %d"
            ),
            "user-service", List.of(
                    "User login successful for userId=%d",
                    "User registration completed for email user%d@example.com",
                    "Password reset requested for userId=%d",
                    "Session expired for userId=%d",
                    "User profile updated for userId=%d",
                    "Failed login attempt %d for userId=%d",
                    "Account locked after multiple failed attempts for userId=%d"
            ),
            "inventory-service", List.of(
                    "Stock level updated for productId=%d: %d units remaining",
                    "Low stock alert for productId=%d: only %d units left",
                    "Restock request created for productId=%d",
                    "Inventory sync completed: %d products updated",
                    "Product %d marked as out of stock",
                    "Warehouse transfer initiated for %d units of productId=%d",
                    "SKU mismatch detected for productId=%d"
            ),
            "notification-service", List.of(
                    "Email sent to user%d@example.com",
                    "SMS notification delivered to +1-555-%07d",
                    "Push notification sent to %d devices",
                    "Email delivery failed for user%d@example.com",
                    "Notification queue depth: %d messages",
                    "Template rendering failed for templateId=%d",
                    "Notification retry %d for messageId=%d"
            )
    );

    private static final Map<String, List<MessageTemplate>> PRECOMPILED_TEMPLATES =
            SERVICE_MESSAGES.entrySet().stream().collect(Collectors.toUnmodifiableMap(
                    Map.Entry::getKey,
                    e -> e.getValue().stream()
                            .map(t -> new MessageTemplate(t, extractArgTypes(t)))
                            .toList()
            ));

    @Scheduled(fixedDelay = 2000)
    public void emitSimulatedLog() {
        if (!simulationState.isRunning()) {
            return;
        }
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        String serviceName = SERVICES.get(rng.nextInt(SERVICES.size()));
        LogLevel level = weightedRandomLevel(rng);
        String message = generateMessage(serviceName, rng);
        LogEntry entry = new LogEntry(
                UUID.randomUUID().toString(),
                serviceName,
                level,
                message,
                Instant.now(),
                UUID.randomUUID().toString().replace("-", "").substring(0, 16)
        );
        publishLog(entry);
    }

    public void publishLog(LogEntry entry) {
        var future = kafkaTemplate.send(TOPIC, entry.id(), entry);
        if (future != null) {
            future.whenComplete((result, ex) -> {
                if (ex != null) {
                    log.error("Failed to publish log entry {}: {}", entry.id(), ex.getMessage());
                } else {
                    log.debug("Published log [{}] {} - {}", entry.level(), entry.serviceName(), entry.message());
                }
            });
        }
    }

    private LogLevel weightedRandomLevel(ThreadLocalRandom rng) {
        int roll = rng.nextInt(100);
        if (roll < 60) return LogLevel.INFO;
        else if (roll < 85) return LogLevel.WARN;
        else if (roll < 98) return LogLevel.ERROR;
        else return LogLevel.FATAL;
    }

    private String generateMessage(String serviceName, ThreadLocalRandom rng) {
        List<MessageTemplate> templates = PRECOMPILED_TEMPLATES.get(serviceName);
        if (templates == null || templates.isEmpty()) {
            return "Log event from " + serviceName;
        }
        MessageTemplate spec = templates.get(rng.nextInt(templates.size()));
        List<Character> argTypes = spec.argTypes();
        if (argTypes.isEmpty()) {
            return spec.template();
        }
        Object[] args = new Object[argTypes.size()];
        for (int i = 0; i < argTypes.size(); i++) {
            if (argTypes.get(i) == 'f') {
                args[i] = rng.nextDouble(10.0, 5000.0);
            } else {
                args[i] = rng.nextInt(100000);
            }
        }
        try {
            return String.format(spec.template(), args);
        } catch (Exception e) {
            return spec.template();
        }
    }

    private static List<Character> extractArgTypes(String template) {
        List<Character> types = new ArrayList<>();
        Matcher matcher = FORMAT_SPECIFIER_PATTERN.matcher(template);
        while (matcher.find()) {
            types.add(matcher.group(1).charAt(0));
        }
        return List.copyOf(types);
    }
}
