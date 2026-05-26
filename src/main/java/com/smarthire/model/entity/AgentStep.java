package com.smarthire.model.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

/**
 * Audit log of every tool the agent called during evaluation.
 *
 * This is the "explainability" feature — HR can see exactly
 * WHY the agent ranked a candidate, step by step.
 *
 * Every tool call → one row in this table.
 * Example rows for one evaluation:
 *   step=1, tool="parseResume",       input="Rahul_resume.pdf", output="{skills:[Java,Spring]...}"
 *   step=2, tool="findMatchingRoles", input="{skills...}",       output="[Senior Java Eng, Backend Dev]"
 *   step=3, tool="scoreCandidate",    input="{candidate,roles}", output="{score:82, reason:...}"
 *   step=4, tool="scheduleInterview", input="{candidateId,role}", output="Interview on Mon 10am"
 */
@Entity
@Table(name = "agent_steps")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentStep {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String evaluationId;    // UUID linking all steps for one resume
    private int stepNumber;         // 1, 2, 3...
    private String toolName;        // "findMatchingRoles"
    private String agentReasoning;  // LLM's thought before calling this tool

    @Column(columnDefinition = "TEXT")
    private String toolInput;       // what the agent passed in

    @Column(columnDefinition = "TEXT")
    private String toolOutput;      // what your Java code returned

    private LocalDateTime executedAt;

    @PrePersist
    protected void onCreate() {
        executedAt = LocalDateTime.now();
    }
}