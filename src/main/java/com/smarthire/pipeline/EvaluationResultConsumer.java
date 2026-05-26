package com.smarthire.pipeline;

import com.smarthire.model.dto.EvaluationResult;
import com.smarthire.model.entity.EvaluationResultEntity;
import com.smarthire.repository.EvaluationResultRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

/**
 * Consumes evaluation-complete-events and persists the result to PostgreSQL.
 *
 * Why a separate consumer for this?
 * - ResumeEventConsumer already has one job: run the agent.
 * - Persistence is a separate concern — if the DB write fails, we don't want
 *   to re-run the entire agent. This consumer can retry independently.
 * - Follows the single-responsibility principle at the consumer level.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class EvaluationResultConsumer {

    private final EvaluationResultRepository resultRepository;

    @KafkaListener(
            topics           = "${smarthire.kafka.topics.evaluation-complete}",
            groupId          = "${spring.kafka.consumer.group-id}-results",
            containerFactory = "resultKafkaListenerContainerFactory"
    )
    public void onEvaluationComplete(
            EvaluationResult result,
            @Header(KafkaHeaders.RECEIVED_PARTITION) int partition,
            @Header(KafkaHeaders.OFFSET) long offset
    ) {
        log.info("Persisting evaluation result: id={}, decision={}, partition={}, offset={}",
                result.evaluationId(), result.decision(), partition, offset);

        // Idempotent upsert — if Kafka retries delivery we don't create duplicates
        resultRepository.findByEvaluationId(result.evaluationId()).ifPresentOrElse(
                existing -> log.info("Result already persisted for id={}, skipping", result.evaluationId()),
                () -> resultRepository.save(EvaluationResultEntity.builder()
                        .evaluationId(result.evaluationId())
                        .candidateName(result.candidateName())
                        .candidateEmail(result.candidateEmail())
                        .overallScore(result.overallScore())
                        .decision(result.decision())
                        .interviewScheduled(result.interviewScheduled())
                        .interviewSlot(result.interviewSlot())
                        .agentReasoning(result.agentReasoning())
                        .build())
        );
    }
}
