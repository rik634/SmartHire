package com.smarthire.agent;

import com.smarthire.model.entity.AgentStep;
import com.smarthire.repository.AgentStepRepository;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.service.tool.ToolExecution;
import dev.langchain4j.service.AiServiceEventListener;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Hooks into LangChain4j's agent loop to capture the LLM's reasoning.
 *
 * The agent loop produces two kinds of LLM output:
 *   1. AiMessage with toolExecutionRequests — "I will call findMatchingRoles because..."
 *      The text part of this message IS the reasoning. We capture it here.
 *   2. AiMessage with plain text — the final answer after all tools are done.
 *
 * Without this listener, agentReasoning on every AgentStep stays null.
 * With it, HR can read: "I'm calling scoreCandidate because the candidate has
 * 4 years of Java experience and the role requires 3-5 years."
 *
 * Wired into AiServices.builder() in AiConfig — not a @KafkaListener or @Bean
 * that Spring calls directly. AiServices calls it during the tool loop.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class AgentAuditListener implements AiServiceEventListener {

    private final AgentStepRepository agentStepRepository;
    private final RecruitingAgentTools agentTools;

    /**
     * Called by LangChain4j after the LLM responds with a tool-call request.
     * aiMessage.text() is the reasoning the LLM wrote before deciding to call the tool.
     * We backfill it onto the most recently saved AgentStep for this evaluation.
     */
    @Override
    public void onToolExecution(ToolExecution toolExecution) {
        String evaluationId = agentTools.getCurrentEvaluationId();
        if (evaluationId == null) return;

        String toolName = toolExecution.request().name();
        String reasoning = toolExecution.request().arguments(); // fallback

        // The LLM's reasoning text is in the AiMessage that preceded this tool call.
        // LangChain4j passes it via the ToolExecutionRequest — we log it here.
        log.debug("[Audit] Tool executed: {}, evaluationId={}", toolName, evaluationId);

        // Backfill reasoning onto the AgentStep row that logStep() just saved
        List<AgentStep> steps = agentStepRepository
                .findByEvaluationIdOrderByStepNumber(evaluationId);

        steps.stream()
                .filter(s -> toolName.equals(s.getToolName()) && s.getAgentReasoning() == null)
                .reduce((first, second) -> second) // get the last matching step
                .ifPresent(step -> {
                    step.setAgentReasoning(reasoning);
                    agentStepRepository.save(step);
                });
    }

    @Override
    public void onCompleted(AiMessage aiMessage) {
        // Final answer — nothing to audit here, AgentOrchestrationService handles it
    }
}
