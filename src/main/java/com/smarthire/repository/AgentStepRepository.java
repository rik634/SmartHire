package com.smarthire.repository;

import com.smarthire.model.entity.AgentStep;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface AgentStepRepository extends JpaRepository<AgentStep, Long> {
    List<AgentStep> findByEvaluationIdOrderByStepNumber(String evaluationId);

    /** How many times has each tool been called across all evaluations — useful for observability. */
    @Query("SELECT s.toolName, COUNT(s) FROM AgentStep s GROUP BY s.toolName ORDER BY COUNT(s) DESC")
    List<Object[]> countByToolName();
}
