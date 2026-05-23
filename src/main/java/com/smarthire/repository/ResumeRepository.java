package com.smarthire.repository;

import com.smarthire.model.entity.ResumeEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ResumeRepository extends JpaRepository<ResumeEntity, Long> {
    Optional<ResumeEntity> findByEvaluationId(String evaluationId);
}
