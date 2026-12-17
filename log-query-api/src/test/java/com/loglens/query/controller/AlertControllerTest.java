package com.loglens.query.controller;

import com.loglens.query.entity.AlertEntity;
import com.loglens.query.repository.AlertRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.domain.Sort;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AlertController.class)
class AlertControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private AlertRepository alertRepository;

    @Test
    void shouldReturnAlerts() throws Exception {
        when(alertRepository.findAll(any(Sort.class))).thenReturn(List.of());
        mockMvc.perform(get("/api/v1/alerts")).andExpect(status().isOk());
    }

    @Test
    void shouldReturnActiveAlerts() throws Exception {
        when(alertRepository.findByAcknowledgedFalseAndSeverityOrderByCreatedAtDesc("CRITICAL")).thenReturn(List.of());
        mockMvc.perform(get("/api/v1/alerts/active")).andExpect(status().isOk());
    }

    @Test
    void shouldFilterByCombinedAcknowledgedAndSeverity() throws Exception {
        when(alertRepository.findByAcknowledgedAndSeverityOrderByCreatedAtDesc(true, "WARN")).thenReturn(List.of());
        mockMvc.perform(get("/api/v1/alerts")
                        .param("acknowledged", "true")
                        .param("severity", "warn"))
                .andExpect(status().isOk());

        verify(alertRepository).findByAcknowledgedAndSeverityOrderByCreatedAtDesc(true, "WARN");
    }

    @Test
    void shouldSkipRedundantSaveWhenAlertAlreadyAcknowledged() throws Exception {
        UUID id = UUID.randomUUID();
        AlertEntity alert = new AlertEntity();
        alert.setId(id.toString());
        alert.setServiceName("payment-service");
        alert.setLevel("ERROR");
        alert.setSeverity("CRITICAL");
        alert.setCreatedAt(Instant.now());
        alert.setAcknowledged(true);

        when(alertRepository.findById(id.toString())).thenReturn(Optional.of(alert));

        mockMvc.perform(patch("/api/v1/alerts/{id}/acknowledge", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.acknowledged").value(true));

        verify(alertRepository, never()).save(any());
    }

    @Test
    void shouldReturn400WhenAlertUuidIsMalformed() throws Exception {
        mockMvc.perform(patch("/api/v1/alerts/not-a-uuid/acknowledge"))
                .andExpect(status().isBadRequest());
    }
}
