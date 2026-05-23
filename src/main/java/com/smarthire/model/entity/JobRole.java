package com.smarthire.model.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;
import java.util.List;

/**
 * A job opening stored in PostgreSQL.
 * The description is also embedded and stored in pgvector
 * for semantic matching against candidate profiles.
 */
@Entity
@Table(name = "job_roles")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class JobRole {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String title;           // "Senior Java Engineer"
    private String department;      // "Engineering"
    private String location;        // "Bangalore / Remote"

    @Column(columnDefinition = "TEXT")
    private String description;     // full JD — also embedded in pgvector

    @ElementCollection
    @CollectionTable(name = "job_required_skills")
    private List<String> requiredSkills;  // ["Java", "Spring Boot", "Kafka"]

    private int minExperienceYears; // 2
    private int maxExperienceYears; // 5
    private String status;          // OPEN, CLOSED, ON_HOLD

    // pgvector document ID — stored so we can delete/re-index when role changes.
    // Spring AI assigns its own UUID per document; this is NOT the same as id.
    private String vectorDocumentId;

    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
    }
}