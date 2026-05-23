package com.smarthire.repository;

import com.smarthire.model.entity.EvaluationResultEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface EvaluationResultRepository extends JpaRepository<EvaluationResultEntity, Long> {
    Optional<EvaluationResultEntity> findByEvaluationId(String evaluationId);
    List<EvaluationResultEntity> findByDecision(String decision);
    long countByDecision(String decision);
    long countByInterviewScheduledTrue();

    @Query("SELECT COALESCE(AVG(e.overallScore), 0) FROM EvaluationResultEntity e")
    double avgScore();
}
