package com.nopilot.aiservice.service;

import com.nopilot.aiservice.config.AiProperties;
import com.nopilot.aiservice.exception.QuotaExceededException;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Daily usage caps so a public demo cannot burn through a free LLM quota.
 * Counted in memory per user and per day (UTC): they reset on restart, which is acceptable for a demo.
 * A limit of 0 means "unlimited" (the default, so local development is unaffected).
 */
@Component
public class DailyQuota {

    public enum Kind { CHAT, GUIDE, INGEST }

    private final AiProperties properties;
    private final Clock clock;
    private final Map<String, Integer> counts = new HashMap<>();

    @Autowired
    public DailyQuota(AiProperties properties) {
        this(properties, Clock.systemUTC());
    }

    DailyQuota(AiProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    /** Counts one use, or throws QuotaExceededException (HTTP 429) if the limit is already reached. */
    public synchronized void consume(String email, Kind kind) {

        String today = LocalDate.now(clock).toString();
        counts.keySet().removeIf(key -> !key.startsWith(today + "|"));

        int perUser = limitFor(kind);
        String userKey = today + "|" + kind + "|" + (email == null ? "" : email.toLowerCase(Locale.ROOT));
        if (perUser > 0 && counts.getOrDefault(userKey, 0) >= perUser) {
            throw new QuotaExceededException("Daily limit reached for this demo (" + perUser + " "
                    + kind.name().toLowerCase(Locale.ROOT) + " requests per day). Try again tomorrow.");
        }

        int global = kind == Kind.CHAT ? properties.getLimits().getGlobalDailyChat() : 0;
        String globalKey = today + "|GLOBAL|" + kind;
        if (global > 0 && counts.getOrDefault(globalKey, 0) >= global) {
            throw new QuotaExceededException(
                    "The demo has reached its daily question limit for all visitors. Please try again tomorrow.");
        }

        if (perUser > 0) {
            counts.merge(userKey, 1, Integer::sum);
        }
        if (global > 0) {
            counts.merge(globalKey, 1, Integer::sum);
        }
    }

    private int limitFor(Kind kind) {
        AiProperties.Limits limits = properties.getLimits();
        return switch (kind) {
            case CHAT -> limits.getDailyChat();
            case GUIDE -> limits.getDailyGuide();
            case INGEST -> limits.getDailyIngest();
        };
    }
}
