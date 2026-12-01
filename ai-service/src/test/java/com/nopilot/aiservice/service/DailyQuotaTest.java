package com.nopilot.aiservice.service;

import com.nopilot.aiservice.config.AiProperties;
import com.nopilot.aiservice.exception.QuotaExceededException;
import com.nopilot.aiservice.service.DailyQuota.Kind;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DailyQuotaTest {

    /** A clock the test can move forward. */
    static class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-11-24T10:00:00Z");
        void advanceDays(long days) { now = now.plusSeconds(days * 86_400); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    private static boolean rejected(DailyQuota quota, String user, Kind kind) {
        try {
            quota.consume(user, kind);
            return false;
        } catch (QuotaExceededException expected) {
            return true;
        }
    }

    @Test
    void zeroMeansUnlimited() {
        DailyQuota quota = new DailyQuota(new AiProperties(), new MutableClock());
        for (int i = 0; i < 500; i++) {
            quota.consume("a@x.io", Kind.CHAT);
        }
    }

    @Test
    void perUserLimitAppliesToThatUserOnly() {
        AiProperties properties = new AiProperties();
        properties.getLimits().setDailyChat(2);
        DailyQuota quota = new DailyQuota(properties, new MutableClock());

        quota.consume("a@x.io", Kind.CHAT);
        quota.consume("A@X.IO", Kind.CHAT);                     // same user, case-insensitive
        assertTrue(rejected(quota, "a@x.io", Kind.CHAT));
        quota.consume("b@x.io", Kind.CHAT);                     // another user is unaffected
        quota.consume("a@x.io", Kind.GUIDE);                    // other kinds have their own (unlimited) counter
    }

    @Test
    void limitsAreIndependentPerKind() {
        AiProperties properties = new AiProperties();
        properties.getLimits().setDailyGuide(1);
        properties.getLimits().setDailyIngest(1);
        DailyQuota quota = new DailyQuota(properties, new MutableClock());

        quota.consume("a@x.io", Kind.GUIDE);
        quota.consume("a@x.io", Kind.INGEST);
        assertTrue(rejected(quota, "a@x.io", Kind.GUIDE));
        assertTrue(rejected(quota, "a@x.io", Kind.INGEST));
    }

    @Test
    void globalChatLimitCoversAllUsers() {
        AiProperties properties = new AiProperties();
        properties.getLimits().setGlobalDailyChat(3);
        DailyQuota quota = new DailyQuota(properties, new MutableClock());

        quota.consume("a@x.io", Kind.CHAT);
        quota.consume("b@x.io", Kind.CHAT);
        quota.consume("c@x.io", Kind.CHAT);
        assertTrue(rejected(quota, "d@x.io", Kind.CHAT));
    }

    @Test
    void refusedRequestsDoNotConsumeQuota() {
        AiProperties properties = new AiProperties();
        properties.getLimits().setDailyChat(1);
        properties.getLimits().setGlobalDailyChat(5);
        DailyQuota quota = new DailyQuota(properties, new MutableClock());

        quota.consume("a@x.io", Kind.CHAT);
        for (int i = 0; i < 10; i++) {
            assertTrue(rejected(quota, "a@x.io", Kind.CHAT));   // refused: must not eat the global budget
        }
        quota.consume("b@x.io", Kind.CHAT);
        quota.consume("c@x.io", Kind.CHAT);
    }

    @Test
    void countersResetOnTheNextDay() {
        MutableClock clock = new MutableClock();
        AiProperties properties = new AiProperties();
        properties.getLimits().setDailyChat(1);
        DailyQuota quota = new DailyQuota(properties, clock);

        quota.consume("a@x.io", Kind.CHAT);
        assertTrue(rejected(quota, "a@x.io", Kind.CHAT));
        clock.advanceDays(1);
        quota.consume("a@x.io", Kind.CHAT);
        assertEquals(true, rejected(quota, "a@x.io", Kind.CHAT));
    }

    @Test
    void messageTellsTheUserWhatHappened() {
        AiProperties properties = new AiProperties();
        properties.getLimits().setDailyChat(1);
        DailyQuota quota = new DailyQuota(properties, new MutableClock());
        quota.consume("a@x.io", Kind.CHAT);
        try {
            quota.consume("a@x.io", Kind.CHAT);
        } catch (QuotaExceededException e) {
            assertTrue(e.getMessage().contains("Daily limit"));
            assertTrue(e.getMessage().contains("chat"));
        }
    }
}
