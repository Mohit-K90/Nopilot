package com.nopilot.aiservice.service;

import com.nopilot.aiservice.config.AiProperties;
import com.nopilot.aiservice.model.RetrievedChunk;
import com.nopilot.aiservice.service.QueryPlanner.Intent;
import com.nopilot.aiservice.service.QueryPlanner.QueryPlan;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Hybrid retrieval: vector similarity + file-name/anchor matching + keyword matching, merged with
 * Reciprocal Rank Fusion. Still no extra LLM call; the extra cost is two cheap SQL queries.
 */
@Service
public class RetrievalService {

    public record Result(List<RetrievedChunk> chunks, int vectorHits, int pathHits, int keywordHits, QueryPlan plan) {
    }

    /** Files that explain what a project is and how it is built. */
    private static final List<String> OVERVIEW_ANCHORS = List.of(
            "readme", "pom.xml", "package.json", "build.gradle", "pyproject.toml", "requirements.txt",
            "docker-compose", "application.yml", "application.yaml", "application.properties");

    /** Typical application entry points. */
    private static final List<String> ENTRY_ANCHORS = List.of(
            "application.java", "main.java", "main.py", "app.py", "manage.py", "index.js", "server.js",
            "app.js", "main.ts", "index.ts", "main.tsx");

    private static final List<String> ENTRY_CONTENT = List.of(
            "@SpringBootApplication", "public static void main", "if __name__", "app.listen(", "createRoot(");

    private static final int PATH_LIMIT = 8;
    private static final int KEYWORD_LIMIT = 8;
    private static final int PER_FILE_FROM_PATH = 2;

    private final AiIndexStore store;
    private final QueryPlanner planner;
    private final AiProperties properties;

    public RetrievalService(AiIndexStore store, QueryPlanner planner, AiProperties properties) {
        this.store = store;
        this.planner = planner;
        this.properties = properties;
    }

    public Result retrieve(UUID repositoryId, String email, String question, String previousQuestion) {

        QueryPlan plan = planner.plan(question, previousQuestion);

        List<RetrievedChunk> vector = store.search(repositoryId, email, plan.retrievalQuery(),
                properties.getChat().getRetrievalTopK(), properties.getRetrieval().getSimilarityThreshold());

        List<String> pathPatterns = new ArrayList<>(plan.pathHints());
        if (plan.intent() == Intent.OVERVIEW) {
            pathPatterns.addAll(OVERVIEW_ANCHORS);
            pathPatterns.addAll(ENTRY_ANCHORS);
        } else if (plan.intent() == Intent.ENTRY_POINT) {
            pathPatterns.addAll(ENTRY_ANCHORS);
            pathPatterns.addAll(OVERVIEW_ANCHORS.subList(0, 2));
        }
        List<RetrievedChunk> byPath = pathPatterns.isEmpty()
                ? List.of()
                : store.searchByPath(repositoryId, email, pathPatterns, PER_FILE_FROM_PATH, PATH_LIMIT);

        List<String> contentTerms = new ArrayList<>(plan.terms());
        if (plan.intent() == Intent.ENTRY_POINT) {
            contentTerms.addAll(ENTRY_CONTENT);
        }
        List<RetrievedChunk> byKeyword = contentTerms.isEmpty()
                ? List.of()
                : store.searchByContent(repositoryId, email, contentTerms, KEYWORD_LIMIT);

        // Named files and anchors are strong signals, so the path list outweighs plain keyword hits.
        List<RetrievedChunk> fused = RankFusion.fuse(
                List.of(vector, byPath, byKeyword),
                new double[]{1.0, 1.4, 0.7},
                properties.getChat().getRetrievalTopK() * 2);

        return new Result(fused, vector.size(), byPath.size(), byKeyword.size(), plan);
    }
}
