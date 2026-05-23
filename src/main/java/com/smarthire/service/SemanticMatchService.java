package com.smarthire.service;

import com.smarthire.model.dto.CandidateProfile;
import com.smarthire.model.dto.EvaluationResult.RoleMatch;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Semantic job matching via pgvector cosine similarity.
 *
 * CodeSense used RAG for Q&A: embed docs → embed question → find relevant chunks.
 * SmartHire uses RAG for MATCHING: embed job descriptions → embed candidate profile
 * → find closest job descriptions. Same vector math, different purpose.
 *
 * The key insight: both the job description and the candidate profile must be
 * embedded as rich natural-language paragraphs — NOT as keyword lists.
 * Cosine similarity measures semantic direction, not keyword overlap.
 * "5 years building distributed systems with Java" is semantically close to
 * "Senior Backend Engineer — Java, microservices, high-throughput systems"
 * even though they share few exact words.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SemanticMatchService {

    private final VectorStore vectorStore;

    private static final int    TOP_K           = 5;
    private static final double MIN_SIMILARITY  = 0.55;

    /**
     * Find the top matching job roles for a candidate profile.
     *
     * The query is a rich paragraph that mirrors the structure of indexed job
     * descriptions — this maximises cosine similarity because both vectors
     * are embedded from similarly structured text.
     */
    public List<RoleMatch> findMatches(CandidateProfile profile) {
        String query = buildCandidateQuery(profile);
        log.info("Semantic search for candidate={}, query length={}", profile.fullName(), query.length());
        return search(query);
    }

    /**
     * Overload used by the agent tool — takes raw skills + experience string
     * when a full CandidateProfile isn't available yet.
     */
    public List<RoleMatch> findMatches(String skillsSummary, int experienceYears) {
        String query = buildSkillsQuery(skillsSummary, experienceYears);
        log.info("Semantic search for skills='{}', years={}", skillsSummary, experienceYears);
        return search(query);
    }

    // ── Private ────────────────────────────────────────────────────────────────

    private List<RoleMatch> search(String query) {
        List<Document> docs = vectorStore.similaritySearch(
                SearchRequest.query(query)
                        .withTopK(TOP_K)
                        .withSimilarityThreshold(MIN_SIMILARITY)
        );

        List<RoleMatch> matches = docs.stream()
                .map(doc -> new RoleMatch(
                        parseLong(doc.getMetadata().get("roleId")),
                        (String) doc.getMetadata().getOrDefault("title", "Unknown"),
                        doc.getScore() != null ? doc.getScore() : 0.0,
                        buildMatchReason(doc)
                ))
                .toList();

        log.info("Found {} semantic matches (threshold={})", matches.size(), MIN_SIMILARITY);
        return matches;
    }

    /**
     * Rich paragraph query — mirrors the format used in JobIndexingService.buildEmbeddingText().
     * Symmetry between index-time and query-time text is critical for cosine similarity quality.
     *
     * Bad query:  "java, spring, kafka"
     * Good query: "Job Title: Senior Backend Engineer\nRequired Skills: Java, Spring Boot, Kafka\n..."
     */
    private String buildCandidateQuery(CandidateProfile profile) {
        String skills = String.join(", ", profile.skills());
        String experience = profile.experience().stream()
                .map(e -> e.role() + " at " + e.company())
                .reduce((a, b) -> a + "; " + b)
                .orElse("No experience listed");

        return String.format("""
                Candidate Profile: %s
                Skills: %s
                Total Experience: %d years
                Recent Roles: %s
                Education: %s
                Summary: %s
                """,
                profile.fullName(),
                skills,
                profile.totalExperienceYears(),
                experience,
                String.join(", ", profile.education()),
                profile.summary()
        );
    }

    /**
     * Lightweight query when only skills + years are available (agent tool path).
     */
    private String buildSkillsQuery(String skills, int years) {
        return String.format("""
                Candidate Skills: %s
                Total Experience: %d years
                Looking for: software engineering, backend development, technical roles
                """,
                skills, years
        );
    }

    private String buildMatchReason(Document doc) {
        String title  = (String) doc.getMetadata().getOrDefault("title", "");
        String dept   = (String) doc.getMetadata().getOrDefault("department", "");
        double score  = doc.getScore() != null ? doc.getScore() : 0.0;
        return String.format("%.0f%% semantic match — %s, %s", score * 100, title, dept);
    }

    private Long parseLong(Object value) {
        if (value == null) return 0L;
        try { return Long.parseLong(value.toString()); }
        catch (NumberFormatException e) { return 0L; }
    }
}
