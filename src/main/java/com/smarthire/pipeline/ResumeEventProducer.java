package com.smarthire.pipeline;

import com.smarthire.model.dto.ResumeUploadEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * Publishes a Kafka event when a resume is uploaded.
 *
 * WHY KAFKA?
 * Agent evaluation takes 10-30 seconds (multiple LLM calls).
 * You cannot make the HTTP request wait that long.
 *
 * Pattern:
 *   HTTP upload → return 202 Accepted immediately
 *              → publish Kafka event (takes milliseconds)
 *              → consumer picks it up and runs agent in background
 *              → candidate polls /results/{evaluationId} for outcome
 *
 * This decoupling is a core production pattern for all slow AI workloads.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ResumeEventProducer {

    private final KafkaTemplate<String, ResumeUploadEvent> kafkaTemplate;

    @Value("${smarthire.kafka.topics.resume-uploaded}")
    private String topic;

    public void publishResumeUploaded(ResumeUploadEvent event) {
        // Key = evaluationId ensures all messages for one evaluation
        // go to the same partition (ordering guarantee)
        kafkaTemplate.send(topic, event.evaluationId(), event)
                .whenComplete((result, ex) -> {
                    if (ex == null) {
                        log.info("Published resume event: id={}, partition={}, offset={}",
                                event.evaluationId(),
                                result.getRecordMetadata().partition(),
                                result.getRecordMetadata().offset());
                    } else {
                        log.error("Failed to publish event for: {}", event.candidateEmail(), ex);
                    }
                });
    }
}