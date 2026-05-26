package com.smarthire.pipeline;

import com.smarthire.model.dto.EvaluationResult;
import com.smarthire.model.dto.ResumeUploadEvent;
import com.smarthire.service.AgentOrchestrationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

/**
 * Consumes resume-uploaded-events → runs the agent → publishes to output topics.
 *
 * Pipeline:
 *   ResumeController (202) → resume-uploaded-events → [this] → agent loop
 *                                                             → evaluation-complete-events
 *                                                             → evaluation-failed-events (on error)
 *
 * concurrency = "3": 3 threads, each consuming from one of the 3 partitions.
 * Matches the partition count in KafkaConfig — one thread per partition is the
 * correct Kafka scaling model. More threads than partitions would sit idle.
 *
 * Offset is committed only after onResumeUploaded() returns (AckMode.RECORD).
 * If the agent throws, DefaultErrorHandler retries 3x before the message is
 * considered failed and we publish to the dead-letter topic manually.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ResumeEventConsumer {

    private final AgentOrchestrationService orchestrationService;
    private final KafkaTemplate<String, Object> kafkaTemplate;

    @Value("${smarthire.kafka.topics.evaluation-complete}")
    private String completeTopic;

    @Value("${smarthire.kafka.topics.evaluation-failed}")
    private String failedTopic;

    @KafkaListener(
            topics          = "${smarthire.kafka.topics.resume-uploaded}",
            groupId         = "${spring.kafka.consumer.group-id}",
            concurrency     = "3",
            containerFactory = "resumeKafkaListenerContainerFactory"
    )
    public void onResumeUploaded(
            ResumeUploadEvent event,
            @Header(KafkaHeaders.RECEIVED_PARTITION) int partition,
            @Header(KafkaHeaders.OFFSET) long offset
    ) {
        log.info("Received resume event: id={}, partition={}, offset={}",
                event.evaluationId(), partition, offset);

        try {
            // Agent loop runs here — LLM calls tools autonomously, takes 10-30s
            EvaluationResult result = orchestrationService.evaluate(event);

            kafkaTemplate.send(completeTopic, event.evaluationId(), result);
            log.info("Evaluation complete: id={}, decision={}, score={}",
                    event.evaluationId(), result.decision(), result.overallScore());

        } catch (Exception e) {
            log.error("Evaluation failed for id={}: {}", event.evaluationId(), e.getMessage(), e);

            // Structured failure event — downstream consumers can react to this
            kafkaTemplate.send(failedTopic, event.evaluationId(),
                    new EvaluationFailedEvent(event.evaluationId(), event.candidateEmail(), e.getMessage()));
        }
    }
}
