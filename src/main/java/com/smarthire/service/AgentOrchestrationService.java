package com.smarthire.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarthire.agent.RecruitingAgent;
import com.smarthire.agent.RecruitingAgentTools;
import com.smarthire.model.dto.CandidateProfile;
import com.smarthire.model.dto.EvaluationResult;
import com.smarthire.model.dto.EvaluationResult.RoleMatch;
import com.smarthire.model.entity.AgentStep;
import com.smarthire.model.dto.ResumeUploadEvent;
import com.smarthire.repository.AgentStepRepository;
import com.smarthire.repository.ResumeRepository;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class AgentOrchestrationService {

    private final RecruitingAgent      recruitingAgent;
    private final RecruitingAgentTools agentTools;
    private final AgentStepRepository  agentStepRepository;
    private final SemanticMatchService semanticMatchService;
    private final ResumeRepository     resumeRepository;
    private final ObjectMapper         objectMapper;

    @RateLimiter(name = "llm-api")
    public EvaluationResult evaluate(ResumeUploadEvent event) {
        log.info("Starting agent evaluation: id={}, candidate={}",
                event.evaluationId(), event.candidateEmail());

        agentTools.initEvaluation(event.evaluationId());
        try {
            String userMessage = buildUserMessage(event);

            // Hand off to the agent — LLM drives the tool-call loop from here.
            // It will call: parseResumeSkills → findMatchingRoles → scoreCandidate
            //               → checkRoleAvailability → scheduleInterview → notifyCandidate
            // Each call is logged to agent_steps by RecruitingAgentTools.
            String agentResponse = recruitingAgent.evaluate(userMessage);

            log.info("Agent evaluation complete for {}", event.candidateEmail());

            // Build EvaluationResult from the structured AgentStep audit rows,
            // not from regex on the agent's free-text response.
            return buildResultFromSteps(event, agentResponse);

        } finally {
            // Always clean up ThreadLocals — prevents memory leaks in thread pools
            agentTools.clearEvaluation();
        }
    }

    private String buildUserMessage(ResumeUploadEvent event) {
        StringBuilder msg = new StringBuilder("Evaluate this candidate:\n\n")
                .append(event.resumeText())
                .append("\n\nCandidate email: ").append(event.candidateEmail())
                .append("\nEvaluation ID: ").append(event.evaluationId());

        if (event.jobRoleId() != null && !event.jobRoleId().isBlank()) {
            msg.append("\n\nNote: Candidate applied specifically for role ID: ")
               .append(event.jobRoleId());
        }
        return msg.toString();
    }

    /**
     * Derive structured EvaluationResult from the AgentStep rows the tools wrote.
     *
     * Why this beats regex on agentResponse:
     *   - scoreCandidate tool already returned {"score":82,"label":"STRONG_FIT",...}
     *   - scheduleInterview tool already returned {"slot":"Monday 10:00 AM",...}
     *   - We just parse those JSON outputs — no guessing from free text.
     */
    private EvaluationResult buildResultFromSteps(ResumeUploadEvent event, String agentResponse) {
        List<AgentStep> steps = agentStepRepository
                .findByEvaluationIdOrderByStepNumber(event.evaluationId());

        int     bestScore          = 50;
        String  decision           = "NOT_FIT";
        boolean interviewScheduled = false;
        String  interviewSlot      = null;
        String  candidateName      = event.candidateEmail();
        List<RoleMatch> roleMatches = new ArrayList<>();

        for (AgentStep step : steps) {
            try {
                JsonNode out = objectMapper.readTree(step.getToolOutput());
                switch (step.getToolName()) {
                    case "scoreCandidate" -> {
                        int score = out.path("score").asInt(50);
                        if (score > bestScore) {
                            bestScore = score;
                            decision  = out.path("label").asText("NOT_FIT");
                        }
                    }
                    case "findMatchingRoles" -> {
                        out.path("matchedRoles").forEach(role -> roleMatches.add(new RoleMatch(
                                role.path("roleId").asLong(0),
                                role.path("title").asText(""),
                                role.path("matchScore").asDouble(0),
                                role.path("reason").asText("")
                        )));
                    }
                    case "scheduleInterview" -> {
                        if (out.path("scheduled").asBoolean(false)) {
                            interviewScheduled = true;
                            interviewSlot      = out.path("slot").asText(null);
                        }
                    }
                }
            } catch (Exception e) {
                log.warn("Could not parse output for step {}: {}", step.getToolName(), e.getMessage());
            }
        }

        // If the agent didn't call findMatchingRoles (e.g. early failure), fall back to
        // a direct semantic search using the full CandidateProfile from DB.
        if (roleMatches.isEmpty()) {
            resumeRepository.findByEvaluationId(event.evaluationId()).ifPresent(resume -> {
                var profile = new CandidateProfile(
                        resume.getFullName(), resume.getCandidateEmail(), resume.getPhone(),
                        resume.getTotalExperienceYears(), resume.getSkills(), List.of(),
                        resume.getEducation(), resume.getSummary()
                );
                roleMatches.addAll(semanticMatchService.findMatches(profile));
                log.info("Fallback semantic match found {} roles for evaluationId={}",
                        roleMatches.size(), event.evaluationId());
            });
        }

        String[] lines = event.resumeText().split("\n");
        if (lines.length > 0 && !lines[0].isBlank()) candidateName = lines[0].trim();

        return new EvaluationResult(
                event.evaluationId(), candidateName, event.candidateEmail(),
                bestScore, decision, roleMatches, agentResponse, interviewScheduled, interviewSlot
        );
    }
}
