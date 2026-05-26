package com.smarthire.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Sends candidate outcome notifications.
 * Production: swap the log.info body for JavaMail / SES / SendGrid.
 * The interface is stable — the agent tool calls this regardless of transport.
 */
@Service
@Slf4j
public class NotificationService {

    public void notifyOutcome(String candidateEmail, String decision, String message) {
        String subject = switch (decision) {
            case "STRONG_FIT"   -> "Great news about your SmartHire application!";
            case "POSSIBLE_FIT" -> "Update on your SmartHire application";
            default             -> "Your SmartHire application status";
        };

        // TODO: replace with JavaMail / SES / SendGrid
        log.info("""
            ── OUTBOUND EMAIL ─────────────────────────────
            To:      {}
            Subject: {}
            Body:    {}
            ───────────────────────────────────────────────
            """, candidateEmail, subject, message);
    }
}
