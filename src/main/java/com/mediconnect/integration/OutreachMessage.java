package com.mediconnect.integration;

/**
 * Minimum-necessary outreach message: only an approved template reference and an optional opaque priority-slot
 * reference. Wording is owned by the approved template (SPEC.md open question 4); no names, clinical detail,
 * provider or specialty are ever passed.
 */
public record OutreachMessage(String templateId, String prioritySlotRef) {
}
