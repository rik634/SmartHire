package com.smarthire.controller;

import com.smarthire.model.dto.ResumeUploadEvent;
import com.smarthire.pipeline.ResumeEventProducer;
import com.smarthire.repository.EvaluationResultRepository;
import com.smarthire.service.ResumeParserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/resumes")
@RequiredArgsConstructor
@Slf4j
public class ResumeController {

    private final ResumeParserService parserService;
    private final ResumeEventProducer eventProducer;
    private final EvaluationResultRepository resultRepository;

    /**
     * POST /api/resumes/upload
     * Accepts a PDF, parses it via LLM, saves to DB, then fires async agent pipeline.
     * Returns 202 immediately — evaluation runs in background via Kafka.
     */
    @PostMapping("/upload")
    public ResponseEntity<Map<String, String>> upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam("email") String candidateEmail,
            @RequestParam(value = "jobRoleId", required = false) String jobRoleId
    ) throws Exception {
        String evaluationId = UUID.randomUUID().toString();

        // PDF → LLM extraction → DB (synchronous, fast)
        String resumeText = parserService.parseAndSave(
                new InputStreamResource(file.getInputStream()),
                evaluationId,
                candidateEmail
        );

        // Fire-and-forget: agent evaluation runs async via Kafka
        eventProducer.publishResumeUploaded(
                new ResumeUploadEvent(evaluationId, candidateEmail, resumeText, jobRoleId)
        );

        log.info("Resume uploaded and queued: evaluationId={}, email={}", evaluationId, candidateEmail);

        return ResponseEntity.accepted().body(Map.of(
                "evaluationId", evaluationId,
                "status", "QUEUED",
                "message", "Resume received. Poll /api/resumes/" + evaluationId + "/status for result."
        ));
    }

    /**
     * GET /api/resumes/{evaluationId}/status
     * Returns evaluation result if agent has finished, otherwise returns parsed resume
     * with QUEUED status. Clients poll this until decision != null.
     */
    @GetMapping("/{evaluationId}/status")
    public ResponseEntity<?> status(@PathVariable String evaluationId) {
        // Check if agent has completed — result consumer persists this
        var result = resultRepository.findByEvaluationId(evaluationId);
        if (result.isPresent()) {
            return ResponseEntity.ok(result.get());
        }
        // Agent still running — return parsed resume with QUEUED status
        return parserService.getByEvaluationId(evaluationId)
                .<ResponseEntity<?>>map(resume -> ResponseEntity.ok(
                        Map.of("status", "QUEUED", "resume", resume)))
                .orElse(ResponseEntity.notFound().build());
    }
}
