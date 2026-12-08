package com.loglens.query.repository;

import com.loglens.query.entity.AlertEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AlertRepository extends JpaRepository<AlertEntity, String> {
    List<AlertEntity> findByAcknowledgedFalseAndSeverityOrderByCreatedAtDesc(String severity);
    List<AlertEntity> findByAcknowledgedFalseOrderByCreatedAtDesc();
    List<AlertEntity> findBySeverityOrderByCreatedAtDesc(String severity);
    List<AlertEntity> findByAcknowledgedOrderByCreatedAtDesc(boolean acknowledged);
    List<AlertEntity> findByAcknowledgedAndSeverityOrderByCreatedAtDesc(boolean acknowledged, String severity);
}
