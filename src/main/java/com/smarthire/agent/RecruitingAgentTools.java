package com.smarthire.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarthire.model.entity.AgentStep;
import com.smarthire.model.entity.JobRole;
import com.smarthire.repository.AgentStepRepository;
import com.smarthire.repository.JobRoleRepository;
import com.smarthire.service.NotificationService;
import com.smarthire.service.SemanticMatchService;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Every method here is a TOOL the agent can call.
 *
 * The @Tool description is what the LLM reads to decide WHEN and HOW to call
 * each tool. Write it clearly — this is the most important part of agent design.
 *
 * Agent loop (driven entirely by the LLM):
 *   LLM reads system prompt + resume → picks a tool → LangChain4j calls the
 *   Java method → result returned to LLM → LLM picks next tool → repeat until
 *   LLM decides evaluation is complete and returns final text.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class RecruitingAgentTools {

    private final JobRoleRepository   jobRoleRepository;
    private final AgentStepRepository agentStepRepository;
    private final NotificationService notificationService;
    private final SemanticMatchService semanticMatchService;
    private final ObjectMapper        objectMapper;

    // ThreadLocal: each of the 3 Kafka consumer threads gets its own copy.
    // Without this, concurrent evaluations would overwrite each other's state.
    private final ThreadLocal<String>  currentEvaluationId = new ThreadLocal<>();
    private final ThreadLocal<Integer> stepCounter         = ThreadLocal.withInitial(() -> 0);

    public void initEvaluation(String evaluationId) {
        currentEvaluationId.set(evaluationId);
        stepCounter.set(0);
    }

    /** Exposed for AgentAuditListener to correlate tool executions to evaluations. */
    public String getCurrentEvaluationId() {
        return currentEvaluationId.get();
    }

    /** Must be called after evaluation completes to avoid ThreadLocal memory leaks. */
    public void clearEvaluation() {
        currentEvaluationId.remove();
        stepCounter.remove();
    }

    // ── Tool 1: Parse skills from resume text ──────────────────────────────────
    @Tool("""
        Extract a structured list of technical skills and total years of
        experience from the resume text. Returns JSON with fields:
        skills (list), totalYears (int), topStrengths (list of 3 strings).
        Call this first before any other tool.
        """)
    public String parseResumeSkills(
            @P("The full resume text to parse") String resumeText
    ) {
        log.info("[Agent Tool] parseResumeSkills called");

        List<String> foundSkills = extractKeywords(resumeText,
                List.of("java", "spring", "kafka", "redis", "postgresql", "docker",
                        "kubernetes", "microservices", "rest", "aws", "gcp", "azure",
                        "python", "react", "angular", "mongodb", "mysql", "hibernate",
                        "jpa", "junit", "testcontainers", "git", "ci/cd", "maven", "gradle"));

        int years = extractYearsOfExperience(resumeText);

        Map<String, Object> result = Map.of(
                "skills",       foundSkills,
                "totalYears",   years,
                "topStrengths", foundSkills.stream().limit(3).toList()
        );

        String output = toJson(result);
        logStep("parseResumeSkills", resumeText.substring(0, Math.min(100, resumeText.length())), output);
        return output;
    }

    // ── Tool 2: Find matching roles via RAG ────────────────────────────────────
    @Tool("""
        Find job roles that semantically match the candidate's skills and experience.
        Uses vector similarity search across all open positions.
        Input: a comma-separated list of the candidate's top skills, and their total years of experience.
        Returns: list of matching roles with title, department, and semantic match score.
        Call this after parseResumeSkills.
        """)
    public String findMatchingRoles(
            @P("Candidate's skills as comma-separated string, e.g. 'Java, Spring Boot, Kafka'") String candidateSkills,
            @P("Total years of experience as integer") int experienceYears
    ) {
        log.info("[Agent Tool] findMatchingRoles: skills={}, years={}", candidateSkills, experienceYears);

        // Delegate to SemanticMatchService — single source of truth for matching logic
        var matches = semanticMatchService.findMatches(candidateSkills, experienceYears);

        var roles = matches.stream()
                .map(m -> Map.<String, Object>of(
                        "roleId",     m.roleId(),
                        "title",      m.roleTitle(),
                        "matchScore", String.format("%.2f", m.matchScore()),
                        "reason",     m.matchReason()
                ))
                .toList();

        String output = toJson(Map.of("matchedRoles", roles, "totalFound", roles.size()));
        logStep("findMatchingRoles", candidateSkills, output);
        return output;
    }

    // ── Tool 3: Score candidate against a specific role ────────────────────────
    @Tool("""
        Compute a fit score (0-100) for a candidate against a specific job role.
        Score >= 75 means strong candidate. Score 50-74 means possible fit. Below 50 means not a fit.
        Input: candidateSkills (comma-separated) and roleId (number).
        Returns: score, label, matched skills, missing skills, and reasoning.
        """)
    public String scoreCandidate(
            @P("Candidate skills as comma-separated string") String candidateSkills,
            @P("The job role ID to score against")           String roleId
    ) {
        log.info("[Agent Tool] scoreCandidate: skills={}, roleId={}", candidateSkills, roleId);

        JobRole role = jobRoleRepository.findById(Long.parseLong(roleId))
                .orElseThrow(() -> new RuntimeException("Role not found: " + roleId));

        List<String> candidateSkillList = Arrays.stream(candidateSkills.split(","))
                .map(String::trim).map(String::toLowerCase).toList();

        List<String> requiredSkills = role.getRequiredSkills().stream()
                .map(String::toLowerCase).toList();

        long matchCount = requiredSkills.stream().filter(candidateSkillList::contains).count();

        int skillScore = requiredSkills.isEmpty() ? 50
                : (int) ((matchCount * 100.0) / requiredSkills.size());

        boolean isJavaRole = role.getTitle().toLowerCase().contains("java") || requiredSkills.contains("java");
        int finalScore = isJavaRole && candidateSkillList.contains("java")
                ? Math.min(100, skillScore + 10) : skillScore;

        String label = finalScore >= 75 ? "STRONG_FIT" : finalScore >= 50 ? "POSSIBLE_FIT" : "NOT_FIT";

        List<String> matched = requiredSkills.stream().filter(candidateSkillList::contains).toList();
        List<String> missing = requiredSkills.stream().filter(s -> !candidateSkillList.contains(s)).toList();

        Map<String, Object> result = Map.of(
                "score",     finalScore,
                "label",     label,
                "matched",   matched,
                "missing",   missing,
                "reasoning", String.format("Candidate has %d/%d required skills. %s",
                        matchCount, requiredSkills.size(),
                        missing.isEmpty() ? "All requirements met." : "Missing: " + String.join(", ", missing))
        );

        String output = toJson(result);
        logStep("scoreCandidate", "skills=" + candidateSkills + ", roleId=" + roleId, output);
        return output;
    }

    // ── Tool 4: Check if role is still open ────────────────────────────────────
    @Tool("""
        Check if a specific job role is still accepting applications.
        Returns: available (boolean), role title, and current status.
        Always call this before scheduling an interview.
        """)
    public String checkRoleAvailability(
            @P("The job role ID to check") String roleId
    ) {
        log.info("[Agent Tool] checkRoleAvailability: roleId={}", roleId);

        JobRole role = jobRoleRepository.findById(Long.parseLong(roleId)).orElse(null);

        Map<String, Object> result = role == null
                ? Map.of("available", false, "reason", "Role not found")
                : Map.of(
                        "available", "OPEN".equals(role.getStatus()),
                        "title",     role.getTitle(),
                        "status",    role.getStatus(),
                        "reason",    "OPEN".equals(role.getStatus())
                                ? "Role is actively hiring" : "Role is " + role.getStatus()
                  );

        String output = toJson(result);
        logStep("checkRoleAvailability", roleId, output);
        return output;
    }

    // ── Tool 5: Schedule interview ─────────────────────────────────────────────
    @Tool("""
        Schedule an interview for a strong candidate.
        Only call this if the candidate scored >= 75 AND role is available.
        Input: candidateEmail and roleId.
        Returns: interview slot (day and time) and confirmation details.
        """)
    public String scheduleInterview(
            @P("Candidate's email address") String candidateEmail,
            @P("The job role ID")           String roleId
    ) {
        log.info("[Agent Tool] scheduleInterview: email={}, roleId={}", candidateEmail, roleId);

        // Deterministic slot — same input always produces same slot (reproducible in tests)
        String[] slots = {"Monday 10:00 AM", "Tuesday 2:00 PM", "Wednesday 11:00 AM",
                          "Thursday 3:00 PM", "Friday 10:00 AM"};
        String slot = slots[Math.abs(candidateEmail.hashCode()) % 5];

        JobRole role = jobRoleRepository.findById(Long.parseLong(roleId))
                .orElseThrow(() -> new RuntimeException("Role not found"));

        Map<String, Object> result = Map.of(
                "scheduled",    true,
                "slot",         slot,
                "roleTitle",    role.getTitle(),
                "meetingLink",  "https://meet.smarthire.com/" + Math.abs(candidateEmail.hashCode()),
                "confirmation", "Interview scheduled for " + slot
        );

        String output = toJson(result);
        logStep("scheduleInterview", candidateEmail + " for role " + roleId, output);
        return output;
    }

    // ── Tool 6: Notify candidate ───────────────────────────────────────────────
    @Tool("""
        Send the candidate an email notification about their application outcome.
        Always call this as the LAST step after evaluation is complete.
        Input: candidateEmail, decision (STRONG_FIT/POSSIBLE_FIT/NOT_FIT),
        and a brief personalized message explaining the outcome.
        """)
    public String notifyCandidate(
            @P("Candidate's email")                            String candidateEmail,
            @P("Decision: STRONG_FIT, POSSIBLE_FIT, NOT_FIT") String decision,
            @P("Personalized message for the candidate")       String message
    ) {
        log.info("[Agent Tool] notifyCandidate: email={}, decision={}", candidateEmail, decision);

        // Delegate to NotificationService — swap email transport there without touching agent logic
        notificationService.notifyOutcome(candidateEmail, decision, message);

        Map<String, Object> result = Map.of(
                "sent",     true,
                "to",       candidateEmail,
                "decision", decision,
                "message",  message
        );

        String output = toJson(result);
        logStep("notifyCandidate", candidateEmail, output);
        return output;
    }

    // ── Private helpers ────────────────────────────────────────────────────────

    /** Persists every tool call — HR audit trail for explainability. */
    private void logStep(String toolName, String input, String output) {
        if (currentEvaluationId.get() == null) return;

        int step = stepCounter.get() + 1;
        stepCounter.set(step);

        agentStepRepository.save(AgentStep.builder()
                .evaluationId(currentEvaluationId.get())
                .stepNumber(step)
                .toolName(toolName)
                .toolInput(input)
                .toolOutput(output)
                .build());
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return obj.toString();
        }
    }

    private List<String> extractKeywords(String text, List<String> keywords) {
        String lower = text.toLowerCase();
        return keywords.stream().filter(lower::contains).collect(Collectors.toList());
    }

    private int extractYearsOfExperience(String text) {
        var matcher = java.util.regex.Pattern
                .compile("(\\d+)\\s*(?:years?|yrs?)")
                .matcher(text.toLowerCase());
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : 0;
    }
}
