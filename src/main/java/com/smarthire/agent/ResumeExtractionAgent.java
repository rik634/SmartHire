package com.smarthire.agent;

import com.smarthire.model.dto.CandidateProfile;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;

/**
 * LangChain4j structured extraction agent.
 * The return type CandidateProfile tells AiServices to force JSON output
 * and deserialize it directly into the record — no manual parsing.
 */
public interface ResumeExtractionAgent {

    @SystemMessage("""
        You are a resume parser. Extract structured information from the resume text.
        Return a JSON object with these fields:
        - fullName: string
        - email: string
        - phone: string
        - totalExperienceYears: integer
        - skills: array of strings (technical skills only)
        - experience: array of {company, role, durationMonths, description}
        - education: array of strings (degree + institution)
        - summary: 2-sentence professional summary you generate

        Be precise. If a field is missing, use null or empty array.
        """)
    CandidateProfile extract(@UserMessage String resumeText);
}
