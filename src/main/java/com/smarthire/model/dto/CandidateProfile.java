package com.smarthire.model.dto;

import java.util.List;

/**
 * Structured data extracted from a resume PDF by the LLM.
 * Spring AI / LangChain4j deserializes the LLM's JSON response
 * directly into this record — no manual parsing.
 */
public record CandidateProfile(
        String fullName,
        String email,
        String phone,
        int totalExperienceYears,
        List<String> skills,            // ["Java", "Spring Boot", "Kafka", "Docker"]
        List<WorkExperience> experience,
        List<String> education,
        String summary                  // 2-sentence LLM-generated profile summary
) {
    public record WorkExperience(
            String company,
            String role,
            int durationMonths,
            String description
    ) {}
}