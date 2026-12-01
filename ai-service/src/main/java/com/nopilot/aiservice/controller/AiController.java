package com.nopilot.aiservice.controller;

import com.nopilot.aiservice.service.DailyQuota;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import com.nopilot.aiservice.dto.request.ChatRequest;
import com.nopilot.aiservice.service.AiOrchestrationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/ai/repositories")
public class AiController {
    private final AiOrchestrationService service;
    private final DailyQuota quota;
    public AiController(AiOrchestrationService service, DailyQuota quota) { this.service=service; this.quota=quota; }

    @PostMapping("/{id}/ingest")
    public ResponseEntity<Map<String,Object>> ingest(@PathVariable UUID id,
            @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization,
            Authentication authentication) {
        quota.consume(authentication.getName(), DailyQuota.Kind.INGEST);
        Map<String,Object> result = service.ingest(id,authentication.getName(),bearer(authorization));
        // 202 = accepted, indexing continues in the background (async mode); 200 = finished (sync mode).
        boolean accepted = Boolean.TRUE.equals(result.get("accepted"));
        return ResponseEntity.status(accepted ? HttpStatus.ACCEPTED : HttpStatus.OK).body(result);
    }

    @PostMapping("/{id}/chat")
    public Map<String,Object> chat(@PathVariable UUID id,@Valid @RequestBody ChatRequest request,
            Authentication authentication) {
        quota.consume(authentication.getName(), DailyQuota.Kind.CHAT);
        return service.chat(id,authentication.getName(),request.question(),request.previousQuestion());
    }

    @GetMapping("/{id}/guide")
    public Map<String,Object> guide(@PathVariable UUID id,
            @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization,
            Authentication authentication) {
        quota.consume(authentication.getName(), DailyQuota.Kind.GUIDE);
        return service.guide(id,authentication.getName(),bearer(authorization));
    }

    @GetMapping("/{id}/status")
    public Map<String,Object> status(@PathVariable UUID id,Authentication authentication) {
        return service.status(id,authentication.getName());
    }

    private String bearer(String value) {
        if(value==null || !value.startsWith("Bearer ")) throw new IllegalArgumentException("Bearer token required");
        return value.substring(7);
    }
}
