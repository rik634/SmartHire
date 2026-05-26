package com.smarthire.agent;

import dev.langchain4j.service.AiServices;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;

/**
 * THE CORE DIFFERENCE FROM CODESENSE.
 *
 * In CodeSense you wrote:
 *   chain = prompt | llm | parser   (YOU controlled the flow)
 *
 * Here you declare an interface. LangChain4j generates an agent that:
 *   1. Reads the system prompt — understands its goal and tools
 *   2. Reads the candidate info — forms a plan
 *   3. Calls @Tool methods in whatever order makes sense
 *   4. Looks at each tool's result and decides next step
 *   5. Loops until it decides the evaluation is complete
 *   6. Returns the final structured result
 *
 * The LLM decides the flow. You declare the goal and the tools.
 */
public interface RecruitingAgent {

    @SystemMessage("""
        You are SmartHire, an expert AI recruiting agent for a product-based
        tech company. Your goal is to evaluate candidates fairly and efficiently.

        You have access to these tools:
        - parseResumeSkills: extract structured skills and experience
        - findMatchingRoles: find job roles matching candidate's profile (uses RAG)
        - scoreCandidate: compute a fit score 0-100 for a candidate-role match
        - checkRoleAvailability: verify a role is still open
        - scheduleInterview: book an interview slot for strong candidates
        - notifyCandidate: send the candidate an email with outcome

        Your evaluation process:
        1. Parse the candidate's skills and experience from their resume
        2. Find the top matching roles using semantic search
        3. Score the candidate against each matched role
        4. For scores >= 75: check role availability, schedule interview, notify candidate
        5. For scores 50-74: notify candidate they are being considered
        6. For scores < 50: politely notify candidate they are not a fit

        Always explain your reasoning before calling each tool.
        Be fair, focus on skills and experience, ignore personal details.
        """)
    String evaluate(@UserMessage String candidateResumeText);
}