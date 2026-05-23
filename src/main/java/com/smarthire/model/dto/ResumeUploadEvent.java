package com.smarthire.model.dto;

/**
 * Kafka message published when a resume is uploaded.
 * The consumer picks this up and starts the agent.
 */
public record ResumeUploadEvent(
        String evaluationId,    // UUID — ties all agent steps together
        String candidateEmail,
        String resumeText,      // extracted PDF text
        String jobRoleId        // optional: specific role candidate applied for
) {}