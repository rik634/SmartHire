package com.smarthire.service;

import com.smarthire.agent.ResumeExtractionAgent;
import com.smarthire.model.dto.CandidateProfile;
import com.smarthire.model.entity.ResumeEntity;
import com.smarthire.repository.ResumeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class ResumeParserService {

    private final ResumeExtractionAgent extractionAgent;
    private final ResumeRepository resumeRepository;

    /**
     * 1. Extract raw text from PDF using Spring AI's PDF reader
     * 2. Send text to LLM → structured CandidateProfile (Java record)
     * 3. Persist to DB
     *
     * @return the raw extracted text (passed into the Kafka event for the agent pipeline)
     */
    public String parseAndSave(Resource pdfResource, String evaluationId, String candidateEmail) {
        // Step 1: PDF → raw text
        String rawText = extractTextFromPdf(pdfResource);
        log.info("Extracted {} chars from PDF for evaluationId={}", rawText.length(), evaluationId);

        // Step 2: raw text → structured CandidateProfile via LLM
        CandidateProfile profile = extractionAgent.extract(rawText);
        log.info("LLM extracted profile: name={}, skills={}", profile.fullName(), profile.skills());

        // Step 3: persist to DB
        ResumeEntity entity = ResumeEntity.builder()
                .evaluationId(evaluationId)
                .candidateEmail(candidateEmail)
                .fullName(profile.fullName())
                .phone(profile.phone())
                .totalExperienceYears(profile.totalExperienceYears())
                .summary(profile.summary())
                .skills(profile.skills())
                .education(profile.education())
                .rawText(rawText)
                .build();

        resumeRepository.save(entity);
        log.info("Saved resume entity for evaluationId={}", evaluationId);

        return rawText;
    }

    public Optional<ResumeEntity> getByEvaluationId(String evaluationId) {
        return resumeRepository.findByEvaluationId(evaluationId);
    }

    private String extractTextFromPdf(Resource pdfResource) {
        var reader = new PagePdfDocumentReader(pdfResource);
        return reader.get().stream()
                .map(doc -> doc.getFormattedContent())
                .collect(Collectors.joining("\n"));
    }
}
