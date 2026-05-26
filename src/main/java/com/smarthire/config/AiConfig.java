package com.smarthire.config;

import com.smarthire.agent.AgentAuditListener;
import com.smarthire.agent.RecruitingAgent;
import com.smarthire.agent.RecruitingAgentTools;
import com.smarthire.agent.ResumeExtractionAgent;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.service.AiServices;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.util.List;

@Configuration
public class AiConfig {

    @Value("${langchain4j.openai.api-key}")
    private String apiKey;

    @Value("${langchain4j.openai.model-name}")
    private String modelName;

    @Value("${langchain4j.openai.temperature}")
    private double temperature;

    @Value("${langchain4j.openai.max-tokens}")
    private int maxTokens;

    /**
     * The LangChain4j chat model — used ONLY by the agent.
     * This is separate from Spring AI's model (which handles embeddings + pgvector).
     *
     * Two separate models in this project:
     *   Spring AI  → embeddings + vector store (pgvector)
     *   LangChain4j → agent reasoning + tool calling
     */
    @Bean
    public OpenAiChatModel agentChatModel() {
        return OpenAiChatModel.builder()
                .apiKey(apiKey)
                .modelName(modelName)
                .temperature(temperature)
                .maxTokens(maxTokens)
                .timeout(Duration.ofSeconds(60))
                .logRequests(true)   // see every prompt sent to OpenAI in logs
                .logResponses(true)  // see every response — great for debugging
                .build();
    }

    /**
     * Structured extraction agent — parses resume text into CandidateProfile.
     * No tools needed; AiServices handles JSON deserialization automatically.
     */
    @Bean
    public ResumeExtractionAgent resumeExtractionAgent(OpenAiChatModel chatModel) {
        return AiServices.builder(ResumeExtractionAgent.class)
                .chatLanguageModel(chatModel)
                .build();
    }

    @Bean
    public RecruitingAgent recruitingAgent(
            OpenAiChatModel chatModel,
            RecruitingAgentTools tools,
            AgentAuditListener auditListener
    ) {
        return AiServices.builder(RecruitingAgent.class)
                .chatLanguageModel(chatModel)
                .tools(tools)
                .listeners(List.of(auditListener)) // captures LLM reasoning per tool call
                .build();
    }
}