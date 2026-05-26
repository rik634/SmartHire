package com.smarthire.model.dto;

import java.time.Instant;

public record EvaluationFailedEvent(
        String evaluationId,
        String candidateEmail,
        String errorMessage,
        Instant failedAt
) {
    public EvaluationFailedEvent(String evaluationId, String candidateEmail, String errorMessage) {
        this(evaluationId, candidateEmail, errorMessage, Instant.now());
    }
}
