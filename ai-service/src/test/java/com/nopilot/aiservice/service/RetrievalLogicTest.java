package com.nopilot.aiservice.service;

import com.nopilot.aiservice.model.ContextChunk;
import com.nopilot.aiservice.model.RetrievedChunk;
import com.nopilot.aiservice.service.QueryPlanner.Intent;
import com.nopilot.aiservice.service.QueryPlanner.QueryPlan;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RetrievalLogicTest {

    private final QueryPlanner planner = new QueryPlanner();

    private static RetrievedChunk chunk(UUID repo, String id, String path, int start, double score) {
        return new RetrievedChunk(id, score, Map.of("repositoryId", repo.toString(), "filePath", path,
                "startLine", start, "endLine", start + 9, "contentHash", "h" + id), "code " + id);
    }

    // ---------------------------------------------------------------- QueryPlanner

    @Test
    void entryPointQuestionsAreDetected() {
        assertEquals(Intent.ENTRY_POINT, planner.plan("Where does the application start?", null).intent());
        assertEquals(Intent.ENTRY_POINT, planner.plan("What is the entry point?", null).intent());
    }

    @Test
    void overviewQuestionsAreDetected() {
        assertEquals(Intent.OVERVIEW, planner.plan("Explain the architecture of demo.", null).intent());
        assertEquals(Intent.OVERVIEW, planner.plan("How does data flow through this application?", null).intent());
        assertEquals(Intent.OVERVIEW, planner.plan("What are the most important components?", null).intent());
    }

    @Test
    void ordinaryQuestionsStayGeneral() {
        assertEquals(Intent.GENERAL, planner.plan("How is the password hashed?", null).intent());
    }

    @Test
    void classAndFileNamesBecomePathHints() {
        QueryPlan plan = planner.plan("What does AuthController do and what is in src/main/config.yml?", null);
        assertTrue(plan.pathHints().contains("AuthController"));
        assertTrue(plan.pathHints().contains("src/main/config.yml"));
        assertTrue(plan.terms().contains("authcontroller"));
        assertFalse(plan.terms().contains("what"));
    }

    @Test
    void shortFollowUpsBorrowThePreviousQuestion() {
        QueryPlan plan = planner.plan("and its dependencies?", "Explain AuthController");
        assertTrue(plan.retrievalQuery().contains("AuthController"));
        assertTrue(plan.retrievalQuery().contains("dependencies"));
    }

    @Test
    void longIndependentQuestionsIgnoreThePreviousQuestion() {
        QueryPlan plan = planner.plan("Describe how the database connection pool is configured for production", "Explain AuthController");
        assertFalse(plan.retrievalQuery().contains("AuthController"));
    }

    @Test
    void emptyInputDoesNotFail() {
        assertEquals(Intent.GENERAL, planner.plan("", null).intent());
        assertEquals(Intent.GENERAL, planner.plan(null, null).intent());
    }

    // ---------------------------------------------------------------- RankFusion

    @Test
    void chunkInSeveralListsOutranksSingleListChunk() {
        UUID repo = UUID.randomUUID();
        RetrievedChunk a = chunk(repo, "a", "A.java", 1, 0.9);
        RetrievedChunk b = chunk(repo, "b", "B.java", 1, 0.8);
        RetrievedChunk c = chunk(repo, "c", "C.java", 1, 0.7);
        List<RetrievedChunk> fused = RankFusion.fuse(List.of(List.of(a, b), List.of(c, b)), new double[]{1, 1}, 10);
        assertEquals("b", fused.get(0).id());
        assertEquals(3, fused.size());
    }

    @Test
    void fusedScoresAreNormalisedAndLimitApplies() {
        UUID repo = UUID.randomUUID();
        RetrievedChunk a = chunk(repo, "a", "A.java", 1, 0.9);
        RetrievedChunk b = chunk(repo, "b", "B.java", 1, 0.8);
        List<RetrievedChunk> fused = RankFusion.fuse(List.of(List.of(a, b), List.of(a, b)), new double[]{1, 1}, 1);
        assertEquals(1, fused.size());
        assertEquals(1.0, fused.get(0).score(), 0.0001);
    }

    @Test
    void weightedListCanWin() {
        UUID repo = UUID.randomUUID();
        RetrievedChunk v = chunk(repo, "v", "V.java", 1, 0.9);
        RetrievedChunk p = chunk(repo, "p", "P.java", 1, 0.0);
        List<RetrievedChunk> fused = RankFusion.fuse(List.of(List.of(v), List.of(p)), new double[]{1.0, 1.4}, 5);
        assertEquals("p", fused.get(0).id());
    }

    // ---------------------------------------------------------------- AnswerPostProcessor

    @Test
    void citationsToMissingContextAreRemoved() {
        AnswerPostProcessor.Result result = AnswerPostProcessor.process("It starts in main [1] and uses a pool [9].", 3);
        assertEquals("It starts in main [1] and uses a pool.", result.answer());
        assertEquals(1, result.cited().size());
        assertTrue(result.cited().contains(1));
    }

    @Test
    void groupedCitationsKeepOnlyValidNumbers() {
        AnswerPostProcessor.Result result = AnswerPostProcessor.process("See [1, 7] and [2].", 3);
        assertEquals("See [1] and [2].", result.answer());
        assertTrue(result.cited().contains(2));
        assertFalse(result.cited().contains(7));
    }

    @Test
    void codeIndentationIsPreserved() {
        String answer = "Example:\n```java\nif (x) {\n    run();\n}\n```\n\n\n\nDone [1].";
        AnswerPostProcessor.Result result = AnswerPostProcessor.process(answer, 1);
        assertTrue(result.answer().contains("    run();"));
        assertFalse(result.answer().contains("\n\n\n"));
    }

    @Test
    void nullOrBlankAnswersBecomeEmpty() {
        assertEquals("", AnswerPostProcessor.process(null, 3).answer());
        assertEquals("", AnswerPostProcessor.process("   \n ", 3).answer());
    }

    // ---------------------------------------------------------------- RepoMap

    @Test
    void repoMapSummarisesLanguagesAndFolders() {
        String map = RepoMap.summarize(List.of("src/main/java/a/A.java", "src/main/java/a/B.java", "README.md", "pom.xml"));
        assertTrue(map.contains("Indexed files: 4"));
        assertTrue(map.contains("Java 2"));
        assertTrue(map.contains("src/main/java/a (2)"));
        assertEquals("", RepoMap.summarize(List.of()));
    }

    // ---------------------------------------------------------------- ContextBuilder (ranked packing + isolation)

    @Test
    void rankedPackingKeepsOrderIsolatesRepositoriesAndCapsPerFile() {
        UUID repo = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        ContextBuilder builder = new ContextBuilder();
        List<RetrievedChunk> ranked = List.of(
                chunk(repo, "1", "A.java", 1, 0.1),
                chunk(other, "x", "Secret.java", 1, 1.0),   // another repository: must never appear
                chunk(repo, "2", "A.java", 20, 0.9),
                chunk(repo, "3", "A.java", 40, 0.9),
                chunk(repo, "4", "B.java", 1, 0.5));
        List<ContextChunk> context = builder.buildRanked(repo, ranked, 10, 2, 10_000);
        assertEquals(3, context.size());
        assertEquals("A.java", context.get(0).filePath());
        assertEquals(1, context.get(0).startLine());          // caller's order kept, not re-sorted by score
        assertEquals("B.java", context.get(2).filePath());
        assertTrue(context.stream().noneMatch(c -> c.filePath().equals("Secret.java")));
    }
}
