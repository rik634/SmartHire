package com.smarthire.model.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;
import java.util.List;

@Entity
@Table(name = "resumes")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ResumeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String evaluationId;        // UUID linking to agent pipeline
    private String candidateEmail;

    private String fullName;
    private String phone;
    private int totalExperienceYears;
    private String summary;

    @ElementCollection
    @CollectionTable(name = "resume_skills")
    private List<String> skills;

    @ElementCollection
    @CollectionTable(name = "resume_education")
    private List<String> education;

    @Column(columnDefinition = "TEXT")
    private String rawText;             // original PDF text

    private LocalDateTime uploadedAt;

    @PrePersist
    protected void onCreate() {
        uploadedAt = LocalDateTime.now();
    }
}
