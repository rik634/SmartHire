package com.smarthire.model.dto;

import com.smarthire.model.entity.AgentStep;
import com.smarthire.model.entity.EvaluationResultEntity;
import com.smarthire.model.entity.ResumeEntity;

import java.time.LocalDateTime;
import java.util.List;

public class DashboardDto {

    /**
     * List-view row — one per candidate, no rawText.
     * Merges ResumeEntity + EvaluationResultEntity into one flat response.
     */
    public record EvaluationSummary(
            String        evaluationId,
            String        candidateName,
            String        candidateEmail,
            List<String>  skills,
            int           experienceYears,
            String        decision,          // null if agent hasn't finished yet
            int           overallScore,
            boolean       interviewScheduled,
            String        interviewSlot,
            LocalDateTime uploadedAt,
            LocalDateTime completedAt,
            String        status             // QUEUED | COMPLETE | FAILED
    ) {
        public static EvaluationSummary from(ResumeEntity resume, EvaluationResultEntity result) {
            boolean complete = result != null;
            return new EvaluationSummary(
                    resume.getEvaluationId(),
                    resume.getFullName(),
                    resume.getCandidateEmail(),
                    resume.getSkills(),
                    resume.getTotalExperienceYears(),
                    complete ? result.getDecision()       : null,
                    complete ? result.getOverallScore()   : 0,
                    complete && result.isInterviewScheduled(),
                    complete ? result.getInterviewSlot()  : null,
                    resume.getUploadedAt(),
                    complete ? result.getCompletedAt()    : null,
                    complete ? "COMPLETE" : "QUEUED"
            );
        }
    }

    /**
     * Full audit view for one evaluation — what HR sees when they click a candidate.
     * Includes every agent step with human-readable reasoning.
     */
    public record EvaluationAuditView(
            EvaluationSummary      summary,
            String                 agentReasoning,   // final LLM explanation
            List<AgentStepView>    steps,
            int                    totalSteps,
            long                   durationMs        // uploadedAt → completedAt
    ) {}

    /**
     * One agent tool call — rendered for HR readability.
     * toolOutput is the raw JSON; parsedSummary is a one-line human description.
     */
    public record AgentStepView(
            int           stepNumber,
            String        toolName,
            String        agentReasoning,   // WHY the LLM called this tool
            String        toolInput,
            String        toolOutput,
            String        parsedSummary,    // e.g. "Score: 82 (STRONG_FIT) — matched 4/5 skills"
            LocalDateTime executedAt
    ) {
        public static AgentStepView from(AgentStep step) {
            return new AgentStepView(
                    step.getStepNumber(),
                    step.getToolName(),
                    step.getAgentReasoning(),
                    step.getToolInput(),
                    step.getToolOutput(),
                    summarise(step),
                    step.getExecutedAt()
            );
        }

        private static String summarise(AgentStep step) {
            return switch (step.getToolName()) {
                case "parseResumeSkills"    -> "Extracted skills and experience from resume";
                case "findMatchingRoles"    -> "Searched pgvector for semantically matching roles";
                case "scoreCandidate"       -> scoreSummary(step.getToolOutput());
                case "checkRoleAvailability"-> availabilitySummary(step.getToolOutput());
                case "scheduleInterview"    -> interviewSummary(step.getToolOutput());
                case "notifyCandidate"      -> notifySummary(step.getToolOutput());
                default                     -> step.getToolName() + " executed";
            };
        }

        private static String scoreSummary(String json) {
            try {
                // Simple field extraction without ObjectMapper dependency in a record
                int score   = extractInt(json, "score");
                String label = extractStr(json, "label");
                return "Score: " + score + " (" + label + ")";
            } catch (Exception e) { return "Scored candidate"; }
        }

        private static String availabilitySummary(String json) {
            boolean available = json.contains("\"available\":true");
            return available ? "Role is OPEN — proceeding to interview" : "Role is CLOSED — skipping interview";
        }

        private static String interviewSummary(String json) {
            String slot = extractStr(json, "slot");
            return slot.isBlank() ? "Interview scheduled" : "Interview scheduled: " + slot;
        }

        private static String notifySummary(String json) {
            String decision = extractStr(json, "decision");
            return "Candidate notified: " + decision;
        }

        private static int extractInt(String json, String key) {
            int idx = json.indexOf("\"" + key + "\":");
            if (idx < 0) return 0;
            String rest = json.substring(idx + key.length() + 3).trim();
            StringBuilder num = new StringBuilder();
            for (char c : rest.toCharArray()) {
                if (Character.isDigit(c)) num.append(c); else if (!num.isEmpty()) break;
            }
            return num.isEmpty() ? 0 : Integer.parseInt(num.toString());
        }

        private static String extractStr(String json, String key) {
            int idx = json.indexOf("\"" + key + "\":\"");
            if (idx < 0) return "";
            int start = idx + key.length() + 4;
            int end   = json.indexOf("\"", start);
            return end > start ? json.substring(start, end) : "";
        }
    }

    /**
     * Aggregate stats for the dashboard overview panel.
     */
    public record DashboardStats(
            long totalEvaluated,
            long strongFit,
            long possibleFit,
            long notFit,
            long queued,
            long interviewsScheduled,
            double avgScore
    ) {}
}
