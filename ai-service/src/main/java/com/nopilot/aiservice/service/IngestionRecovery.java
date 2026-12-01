package com.nopilot.aiservice.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * If the process stops while indexing (restart, crash), those repositories would stay INGESTING forever.
 * Nothing can be running at startup, so they are marked FAILED and can simply be indexed again.
 */
@Component
public class IngestionRecovery {

    private static final Logger log = LoggerFactory.getLogger(IngestionRecovery.class);

    private final AiIndexStore indexStore;

    public IngestionRecovery(AiIndexStore indexStore) {
        this.indexStore = indexStore;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recover() {
        int recovered = indexStore.failInterrupted();
        if (recovered > 0) {
            log.warn("Marked {} interrupted indexing job(s) as FAILED", recovered);
        }
    }
}
