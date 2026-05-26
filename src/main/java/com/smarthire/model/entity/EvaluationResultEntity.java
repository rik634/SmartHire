package com.smarthire.model.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "evaluation_results")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EvaluationResultEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(unique = true)
    private String evaluationId;

    private String candidateName;
    private String candidateEmail;
    private int    overallScore;
    private String decision;            // STRONG_FIT | POSSIBLE_FIT | NOT_FIT
    private boolean interviewScheduled;
    private String interviewSlot;

    @Column(columnDefinition = "TEXT")
    private String agentReasoning;

    private LocalDateTime completedAt;

    @PrePersist
    protected void onCreate() {
        completedAt = LocalDateTime.now();
    }
}
