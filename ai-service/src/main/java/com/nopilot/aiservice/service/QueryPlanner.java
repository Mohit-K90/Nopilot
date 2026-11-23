package com.nopilot.aiservice.service;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns a raw question into a retrieval plan WITHOUT calling the LLM (no extra tokens, no latency).
 *
 * Plain vector search handles vague questions badly ("where does it start?", "explain the architecture"),
 * and it cannot know that "AuthController" is a file name. The plan therefore carries:
 *  - a retrieval query that includes the previous question for short follow-ups,
 *  - identifier-like keywords for lexical matching,
 *  - file/class-name hints,
 *  - an intent (overview / entry point / general) that selects "anchor" files (README, build file, entry point).
 */
@Component
public class QueryPlanner {

    public enum Intent { OVERVIEW, ENTRY_POINT, GENERAL }

    public record QueryPlan(String retrievalQuery, List<String> terms, List<String> pathHints, Intent intent) {
    }

    private static final int MAX_TERMS = 8;
    private static final int MAX_HINTS = 4;
    private static final int MAX_QUERY_CHARS = 600;
    private static final int SHORT_QUESTION_WORDS = 8;

    private static final Pattern OVERVIEW = Pattern.compile(
            "\\b(architecture|overview|structure|purpose|big picture|main components?|important components?|"
                    + "key components?|data flow|flows? through|how (does|is) (this|the) (project|repo|repository|"
                    + "application|app|system|codebase)|what (is|does) (this|the) (project|repo|repository|"
                    + "application|app|codebase))\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern ENTRY = Pattern.compile(
            "\\b(entry ?points?|starts?|starting|started|bootstrap\\w*|main (method|class|function)|launch\\w*|"
                    + "where does .{0,30}(begin|start|run))\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern FOLLOW_UP_START = Pattern.compile(
            "^\\s*(and|also|what about|how about|why|then|so|but|it|its|that|this|those|these|they|them)\\b",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern TOKEN = Pattern.compile("[A-Za-z_][A-Za-z0-9_./-]{2,}");
    private static final Pattern CAMEL = Pattern.compile("[a-z][A-Z]|[A-Z][a-z]+[A-Z]");
    private static final Pattern FILE_EXTENSION = Pattern.compile("\\.[A-Za-z]{1,5}$");

    private static final Set<String> STOPWORDS = Set.of(
            "the", "and", "for", "are", "with", "this", "that", "what", "which", "where", "when", "how", "why",
            "does", "did", "can", "could", "would", "should", "about", "into", "from", "there", "their", "them",
            "have", "has", "had", "was", "were", "will", "your", "you", "its", "not", "but", "all", "any", "use",
            "used", "uses", "using", "work", "works", "explain", "tell", "show", "give", "describe", "code",
            "file", "files", "class", "method", "function", "repository", "project", "application", "app",
            "please", "also", "then", "than", "more", "most", "some", "each", "such", "only", "very");

    public QueryPlan plan(String question, String previousQuestion) {

        String q = question == null ? "" : question.trim();
        String previous = previousQuestion == null ? "" : previousQuestion.trim();

        String query = isFollowUp(q, previous) ? previous + " " + q : q;
        if (query.length() > MAX_QUERY_CHARS) {
            query = query.substring(0, MAX_QUERY_CHARS);
        }

        List<String> terms = new ArrayList<>();
        Set<String> hints = new LinkedHashSet<>();
        Matcher matcher = TOKEN.matcher(query);
        while (matcher.find()) {
            String token = trimPunctuation(matcher.group());
            if (token.length() < 3) {
                continue;
            }
            String lower = token.toLowerCase(Locale.ROOT);
            if (looksLikePathOrClass(token) && hints.size() < MAX_HINTS) {
                hints.add(token);
            }
            if (!STOPWORDS.contains(lower) && !terms.contains(lower) && terms.size() < MAX_TERMS) {
                terms.add(lower);
            }
        }

        return new QueryPlan(query, terms, new ArrayList<>(hints), intentOf(q));
    }

    boolean isFollowUp(String question, String previous) {
        if (previous.isEmpty() || question.isEmpty()) {
            return false;
        }
        int words = question.split("\\s+").length;
        return words <= SHORT_QUESTION_WORDS || FOLLOW_UP_START.matcher(question).find();
    }

    Intent intentOf(String question) {
        if (ENTRY.matcher(question).find()) {
            return Intent.ENTRY_POINT;
        }
        if (OVERVIEW.matcher(question).find()) {
            return Intent.OVERVIEW;
        }
        return Intent.GENERAL;
    }

    /** Words that look like a file name, a path, or a CamelCase class name. */
    private boolean looksLikePathOrClass(String token) {
        if (token.contains("/")) {
            return true;
        }
        if (FILE_EXTENSION.matcher(token).find() && token.length() >= 4) {
            return true;
        }
        return token.length() >= 5 && CAMEL.matcher(token).find();
    }

    private String trimPunctuation(String token) {
        int end = token.length();
        while (end > 0 && ".-/".indexOf(token.charAt(end - 1)) >= 0) {
            end--;
        }
        return token.substring(0, end);
    }
}
