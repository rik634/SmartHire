package com.smarthire.service;

import com.smarthire.model.entity.JobRole;
import com.smarthire.repository.JobRoleRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class JobIndexingService {

    private final JobRoleRepository jobRoleRepository;
    private final VectorStore       vectorStore;

    public JobRole createAndIndexRole(JobRole role) {
        JobRole saved = jobRoleRepository.save(role);

        // Generate a stable document ID we control — stored on the entity so
        // we can delete the exact document later. Spring AI's VectorStore.delete()
        // takes the document's own ID, not a metadata field value.
        String docId = UUID.randomUUID().toString();

        Document doc = new Document(docId, buildEmbeddingText(saved), buildMetadata(saved));
        vectorStore.add(List.of(doc));

        // Persist the docId so updateRoleStatus can delete the right vector
        saved.setVectorDocumentId(docId);
        jobRoleRepository.save(saved);

        log.info("Indexed role '{}' (id={}, docId={})", saved.getTitle(), saved.getId(), docId);
        return saved;
    }

    public void updateRoleStatus(Long roleId, String newStatus) {
        jobRoleRepository.findById(roleId).ifPresent(role -> {
            // Delete the old vector by its document ID (not by roleId metadata)
            if (role.getVectorDocumentId() != null) {
                vectorStore.delete(List.of(role.getVectorDocumentId()));
                log.info("Deleted old vector for role id={}, docId={}", roleId, role.getVectorDocumentId());
            }

            role.setStatus(newStatus);
            // Re-index with updated status — only OPEN roles should surface in matches
            createAndIndexRole(role);
        });
    }

    /**
     * Rich paragraph for embedding — must mirror the query format in SemanticMatchService.
     * The embedding model maps both to nearby vectors only if the text structure is similar.
     */
    private String buildEmbeddingText(JobRole role) {
        return String.format("""
                Job Title: %s
                Department: %s
                Location: %s
                Required Skills: %s
                Experience: %d-%d years
                Status: %s
                Description: %s
                """,
                role.getTitle(),
                role.getDepartment(),
                role.getLocation(),
                String.join(", ", role.getRequiredSkills()),
                role.getMinExperienceYears(),
                role.getMaxExperienceYears(),
                role.getStatus(),
                role.getDescription()
        );
    }

    private Map<String, Object> buildMetadata(JobRole role) {
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("roleId",     role.getId().toString());
        metadata.put("title",      role.getTitle());
        metadata.put("department", role.getDepartment());
        metadata.put("location",   role.getLocation());
        metadata.put("status",     role.getStatus());
        return metadata;
    }
}
