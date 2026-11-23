package com.nopilot.aiservice.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ChatRequest(
        @NotBlank @Size(max=1000) String question,
        /** Optional: the developer's previous question, used only to understand short follow-ups. */
        @Size(max=1000) String previousQuestion) {
}
