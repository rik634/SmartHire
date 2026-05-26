package com.smarthire.controller;

import com.smarthire.model.dto.DashboardDto;
import com.smarthire.model.dto.DashboardDto.*;
import com.smarthire.model.entity.EvaluationResultEntity;
import com.smarthire.model.entity.ResumeEntity;
import com.smarthire.repository.AgentStepRepository;
import com.smarthire.repository.EvaluationResultRepository;
import com.smarthire.repository.ResumeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * HR-facing dashboard.
 *
 * GET  /api/dashboard/stats                        — aggregate overview numbers
 * GET  /api/dashboard/evaluations                  — all candidates (summary, no rawText)
 * GET  /api/dashboard/evaluations?decision=X       — filter by STRONG_FIT / POSSIBLE_FIT / NOT_FIT
 * GET  /api/dashboard/evaluations/{id}             — full audit view: steps + reasoning + duration
 * GET  /api/dashboard/evaluations/{id}/steps       — just the agent steps
 * GET  /api/dashboard/observability/tools          — tool call frequency across all evaluations
 */
@RestController
@RequestMapping("/api/dashboard")
@RequiredArgsConstructor
public class DashboardController {

    private final ResumeRepository           resumeRepository;
    private final AgentStepRepository        agentStepRepository;
    private final EvaluationResultRepository resultRepository;

    // ── Stats ──────────────────────────────────────────────────────────────────

    /**
     * Aggregate numbers for the dashboard overview panel.
     * All counts are DB-level aggregates — no full table scans.
     */
    @GetMapping("/stats")
    public DashboardStats stats() {
        long total    = resultRepository.count();
        long strong   = resultRepository.countByDecision("STRONG_FIT");
        long possible = resultRepository.countByDecision("POSSIBLE_FIT");
        long notFit   = resultRepository.countByDecision("NOT_FIT");
        long queued   = resumeRepository.count() - total;
        long interviews = resultRepository.countByInterviewScheduledTrue();
        double avg    = resultRepository.avgScore();

        return new DashboardStats(total, strong, possible, notFit,
                Math.max(queued, 0), interviews, avg);
    }

    // ── Evaluations list ───────────────────────────────────────────────────────

    /**
     * All candidates as summary rows — no rawText, merged with result if complete.
     * Optional ?decision= filter for STRONG_FIT / POSSIBLE_FIT / NOT_FIT.
     */
    @GetMapping("/evaluations")
    public List<EvaluationSummary> evaluations(
            @RequestParam(required = false) String decision
    ) {
        // Build a lookup map of results by evaluationId for O(1) join
        Map<String, EvaluationResultEntity> resultMap = resultRepository.findAll().stream()
                .collect(Collectors.toMap(EvaluationResultEntity::getEvaluationId, r -> r));

        List<ResumeEntity> resumes = decision != null
                ? resumeRepository.findAll().stream()
                        .filter(r -> {
                            var result = resultMap.get(r.getEvaluationId());
                            return result != null && decision.equals(result.getDecision());
                        }).toList()
                : resumeRepository.findAll();

        return resumes.stream()
                .map(r -> EvaluationSummary.from(r, resultMap.get(r.getEvaluationId())))
                .toList();
    }

    // ── Evaluation detail ──────────────────────────────────────────────────────

    /**
     * Full audit view for one candidate.
     * This is the explainability endpoint — HR can read exactly what the agent
     * did, why it called each tool, and what each tool returned.
     */
    @GetMapping("/evaluations/{evaluationId}")
    public ResponseEntity<EvaluationAuditView> evaluationDetail(
            @PathVariable String evaluationId
    ) {
        return resumeRepository.findByEvaluationId(evaluationId).map(resume -> {
            var result = resultRepository.findByEvaluationId(evaluationId).orElse(null);
            var summary = EvaluationSummary.from(resume, result);

            var steps = agentStepRepository
                    .findByEvaluationIdOrderByStepNumber(evaluationId)
                    .stream()
                    .map(AgentStepView::from)
                    .toList();

            // Compute wall-clock duration of the agent run
            long durationMs = 0;
            if (result != null && resume.getUploadedAt() != null && result.getCompletedAt() != null) {
                durationMs = Duration.between(resume.getUploadedAt(), result.getCompletedAt()).toMillis();
            }

            String agentReasoning = result != null ? result.getAgentReasoning() : null;

            return ResponseEntity.ok(new EvaluationAuditView(
                    summary, agentReasoning, steps, steps.size(), durationMs));
        }).orElse(ResponseEntity.notFound().build());
    }

    /**
     * Just the agent steps — for clients that only need the audit trail.
     * Each step includes: toolName, agentReasoning (WHY), toolInput, toolOutput, parsedSummary.
     */
    @GetMapping("/evaluations/{evaluationId}/steps")
    public ResponseEntity<List<AgentStepView>> agentSteps(
            @PathVariable String evaluationId
    ) {
        var steps = agentStepRepository
                .findByEvaluationIdOrderByStepNumber(evaluationId)
                .stream()
                .map(AgentStepView::from)
                .toList();

        return steps.isEmpty()
                ? ResponseEntity.notFound().build()
                : ResponseEntity.ok(steps);
    }

    // ── Observability ──────────────────────────────────────────────────────────

    /**
     * Tool call frequency across all evaluations.
     * Answers: "How often does the agent schedule interviews vs. reject candidates?"
     * Useful for detecting agent behaviour drift over time.
     *
     * Example response:
     *   { "parseResumeSkills": 142, "findMatchingRoles": 142,
     *     "scoreCandidate": 138, "notifyCandidate": 142,
     *     "scheduleInterview": 31, "checkRoleAvailability": 35 }
     */
    @GetMapping("/observability/tools")
    public Map<String, Long> toolCallFrequency() {
        Map<String, Long> freq = new LinkedHashMap<>();
        agentStepRepository.countByToolName()
                .forEach(row -> freq.put((String) row[0], (Long) row[1]));
        return freq;
    }
}
