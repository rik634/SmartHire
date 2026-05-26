package com.smarthire.controller;

import com.smarthire.model.dto.EvaluationResult.RoleMatch;
import com.smarthire.model.entity.JobRole;
import com.smarthire.repository.JobRoleRepository;
import com.smarthire.service.JobIndexingService;
import com.smarthire.service.SemanticMatchService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/jobs")
@RequiredArgsConstructor
public class JobController {

    private final JobIndexingService  jobIndexingService;
    private final JobRoleRepository   jobRoleRepository;
    private final SemanticMatchService semanticMatchService;

    /** Create a role — saves to DB and indexes in pgvector for RAG matching. */
    @PostMapping
    public ResponseEntity<JobRole> create(@RequestBody JobRole role) {
        return ResponseEntity.ok(jobIndexingService.createAndIndexRole(role));
    }

    @GetMapping
    public List<JobRole> list(@RequestParam(required = false) String status) {
        return status != null
                ? jobRoleRepository.findByStatus(status)
                : jobRoleRepository.findAll();
    }

    @GetMapping("/{id}")
    public ResponseEntity<JobRole> get(@PathVariable Long id) {
        return jobRoleRepository.findById(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PatchMapping("/{id}/status")
    public ResponseEntity<Void> updateStatus(
            @PathVariable Long id,
            @RequestParam String status
    ) {
        jobIndexingService.updateRoleStatus(id, status);
        return ResponseEntity.noContent().build();
    }

    /**
     * POST /api/jobs/match
     * Given a free-text candidate skills summary, return semantically matched roles.
     * Useful for HR to preview matches before uploading a full resume.
     */
    @PostMapping("/match")
    public List<RoleMatch> matchBySkills(
            @RequestParam String skills,
            @RequestParam(defaultValue = "0") int experienceYears
    ) {
        return semanticMatchService.findMatches(skills, experienceYears);
    }
}
