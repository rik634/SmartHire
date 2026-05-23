package com.smarthire.model.dto;

import java.util.List;

/**
 * Final output of the recruiting agent for one candidate.
 */
public record EvaluationResult(
        String evaluationId,
        String candidateName,
        String candidateEmail,
        int    overallScore,           // 0-100
        String decision,               // STRONG_FIT | POSSIBLE_FIT | NOT_FIT
        List<RoleMatch> matchedRoles,
        String agentReasoning,         // the LLM's final explanation
        boolean interviewScheduled,
        String interviewSlot           // "Monday 10am" or null
) {
    public record RoleMatch(
            Long   roleId,
            String roleTitle,
            double matchScore,          // 0.0-1.0 similarity
            String matchReason
    ) {}
}