package com.nopilot.aiservice.service;

import com.nopilot.aiservice.model.CodeChunk;
import com.nopilot.aiservice.model.RetrievedChunk;
import org.springframework.ai.document.Document;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Owns repository indexing metadata in PostgreSQL and delegates all embedding/vector
 * operations to Spring AI's PGVectorStore. Repository and owner metadata are applied
 * to every document and every search/delete filter.
 */
@Repository
public class AiIndexStore {
    private final JdbcTemplate jdbc;
    private final VectorStore vectorStore;
    private final String vectorTable;

    public AiIndexStore(
            JdbcTemplate jdbc,
            VectorStore vectorStore,
            @Value("${spring.ai.vectorstore.pgvector.table-name:vector_store}") String vectorTable) {
        this.jdbc = jdbc;
        this.vectorStore = vectorStore;
        if (!vectorTable.matches("[A-Za-z0-9_]+")) {
            throw new IllegalArgumentException("Invalid vector table name: " + vectorTable);
        }
        this.vectorTable = vectorTable;
    }

    public boolean isIngesting(UUID repositoryId, String email) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ai_repository_indexes WHERE repository_id = ? AND user_email = ? AND status = 'INGESTING'",
                Integer.class, repositoryId, email);
        return count != null && count > 0;
    }

    /** Startup recovery: anything still INGESTING belongs to a process that no longer exists. */
    @Transactional
    public int failInterrupted() {
        return jdbc.update("UPDATE ai_repository_indexes SET status = 'FAILED', "
                + "failure_reason = 'Interrupted by a service restart. Please index again.', "
                + "updated_at = CURRENT_TIMESTAMP WHERE status = 'INGESTING'");
    }

    @Transactional
    public void begin(UUID repositoryId, String email) {
        deleteVectors(repositoryId, email);
        jdbc.update("""
            INSERT INTO ai_repository_indexes(repository_id,user_email,status,file_count,chunk_count,updated_at)
            VALUES (?,?,'INGESTING',0,0,CURRENT_TIMESTAMP)
            ON CONFLICT(repository_id) DO UPDATE SET user_email=EXCLUDED.user_email,
              status='INGESTING',file_count=0,chunk_count=0,failure_reason=NULL,
              indexed_at=NULL,updated_at=CURRENT_TIMESTAMP
            """, repositoryId, email);
    }

    public void saveBatch(UUID repositoryId, String email, List<CodeChunk> chunks) {
        List<Document> documents = chunks.stream().map(chunk -> {
            Map<String, Object> metadata = new HashMap<>();
            metadata.put("repositoryId", repositoryId.toString());
            metadata.put("ownerEmail", email);
            metadata.put("filePath", chunk.filePath());
            metadata.put("language", chunk.language());
            metadata.put("chunkIndex", chunk.chunkIndex());
            metadata.put("startLine", chunk.startLine());
            metadata.put("endLine", chunk.endLine());
            metadata.put("contentHash", chunk.contentHash());
            if (chunk.symbol() != null && !chunk.symbol().isBlank()) {
                metadata.put("symbol", chunk.symbol());
            }
            return new Document(chunk.id(repositoryId), chunk.content(), metadata);
        }).toList();
        vectorStore.add(documents);
    }

    @Transactional
    public void complete(UUID id, String email, int files, int chunks) {
        jdbc.update("""
            UPDATE ai_repository_indexes SET user_email=?,status='READY',file_count=?,chunk_count=?,
              failure_reason=NULL,indexed_at=CURRENT_TIMESTAMP,updated_at=CURRENT_TIMESTAMP
            WHERE repository_id=?
            """, email, files, chunks, id);
    }

    @Transactional
    public void fail(UUID id, String email, String reason) {
        deleteVectors(id, email);
        jdbc.update("""
            UPDATE ai_repository_indexes SET status='FAILED',failure_reason=?,file_count=0,
              chunk_count=0,updated_at=CURRENT_TIMESTAMP WHERE repository_id=? AND user_email=?
            """, truncate(reason, 1000), id, email);
    }

    public Map<String, Object> status(UUID id, String email) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT repository_id,status,file_count,chunk_count,failure_reason,indexed_at
            FROM ai_repository_indexes WHERE repository_id=? AND user_email=?
            """, id, email);
        if (rows.isEmpty()) {
            throw new NoSuchElementException("AI index not found for this repository");
        }
        return rows.get(0);
    }

    public List<RetrievedChunk> search(UUID id, String email, String query, int limit, double threshold) {
        FilterExpressionBuilder filter = new FilterExpressionBuilder();
        Filter.Expression repositoryFilter = filter.and(
                filter.eq("repositoryId", id.toString()),
                filter.eq("ownerEmail", email)
        ).build();

        return vectorStore.similaritySearch(SearchRequest.builder()
                        .query(query)
                        .topK(limit)
                        .similarityThreshold(threshold)
                        .filterExpression(repositoryFilter)
                        .build())
                .stream()
                .map(document -> new RetrievedChunk(
                        document.getId(),
                        document.getScore() == null ? 0.0 : document.getScore(),
                        document.getMetadata(),
                        document.getText()))
                .toList();
    }

    // ---------------------------------------------------------------- lexical retrieval
    // The vector table is owned by Spring AI's PgVectorStore (id, content, metadata json, embedding).
    // These queries read it directly for exact file-name and keyword matches, always scoped to the
    // repository AND its owner. Patterns are sanitised before they reach LIKE; values are bound, never concatenated.

    /** Chunks of files whose path contains any of the patterns, at most perFile chunks per file. */
    public List<RetrievedChunk> searchByPath(UUID id, String email, List<String> patterns, int perFile, int limit) {
        List<String> likes = likePatterns(patterns);
        if (likes.isEmpty()) {
            return List.of();
        }
        List<Object> args = new ArrayList<>(List.of(id.toString(), email));
        args.addAll(likes);
        args.add(perFile);
        args.add(limit);
        String sql = "SELECT id, content, fp, lang, sl, el, sym, hash FROM ("
                + " SELECT id::text AS id, content, metadata->>'filePath' AS fp, metadata->>'language' AS lang,"
                + " metadata->>'startLine' AS sl, metadata->>'endLine' AS el, metadata->>'symbol' AS sym,"
                + " metadata->>'contentHash' AS hash,"
                + " ROW_NUMBER() OVER (PARTITION BY metadata->>'filePath' ORDER BY (metadata->>'startLine')::int) AS rn"
                + " FROM " + vectorTable
                + " WHERE metadata->>'repositoryId' = ? AND metadata->>'ownerEmail' = ?"
                + " AND (" + String.join(" OR ", java.util.Collections.nCopies(likes.size(), "metadata->>'filePath' ILIKE ?")) + ")"
                + ") t WHERE rn <= ? ORDER BY fp, rn LIMIT ?";
        return jdbc.query(sql, (rs, row) -> chunkFrom(rs, id), args.toArray());
    }

    /** Chunks whose text contains any of the terms, best (most terms matched) first. */
    public List<RetrievedChunk> searchByContent(UUID id, String email, List<String> terms, int limit) {
        List<String> likes = likePatterns(terms);
        if (likes.isEmpty()) {
            return List.of();
        }
        String hits = String.join(" + ", java.util.Collections.nCopies(likes.size(), "(CASE WHEN content ILIKE ? THEN 1 ELSE 0 END)"));
        List<Object> args = new ArrayList<>(likes);          // for the hit counter
        args.add(id.toString());
        args.add(email);
        args.addAll(likes);                                    // for the WHERE clause
        args.add(limit);
        String sql = "SELECT id::text AS id, content, metadata->>'filePath' AS fp, metadata->>'language' AS lang,"
                + " metadata->>'startLine' AS sl, metadata->>'endLine' AS el, metadata->>'symbol' AS sym,"
                + " metadata->>'contentHash' AS hash, (" + hits + ") AS hits"
                + " FROM " + vectorTable
                + " WHERE metadata->>'repositoryId' = ? AND metadata->>'ownerEmail' = ?"
                + " AND (" + String.join(" OR ", java.util.Collections.nCopies(likes.size(), "content ILIKE ?")) + ")"
                + " ORDER BY hits DESC, fp, (metadata->>'startLine')::int LIMIT ?";
        return jdbc.query(sql, (rs, row) -> chunkFrom(rs, id), args.toArray());
    }

    /** Distinct indexed file paths of a repository (used to build a compact layout summary). */
    public List<String> listFilePaths(UUID id, String email) {
        return jdbc.queryForList(
                "SELECT DISTINCT metadata->>'filePath' FROM " + vectorTable
                        + " WHERE metadata->>'repositoryId' = ? AND metadata->>'ownerEmail' = ? ORDER BY 1",
                String.class, id.toString(), email);
    }

    private RetrievedChunk chunkFrom(java.sql.ResultSet rs, UUID repositoryId) throws java.sql.SQLException {
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("repositoryId", repositoryId.toString());
        metadata.put("filePath", rs.getString("fp"));
        metadata.put("language", rs.getString("lang"));
        metadata.put("startLine", rs.getString("sl"));
        metadata.put("endLine", rs.getString("el"));
        metadata.put("contentHash", rs.getString("hash"));
        if (rs.getString("sym") != null) {
            metadata.put("symbol", rs.getString("sym"));
        }
        return new RetrievedChunk(rs.getString("id"), 0.0, metadata, rs.getString("content"));
    }

    /**
     * Keeps only safe characters (so neither "%" nor "\\" can occur) and escapes "_", which LIKE
     * would otherwise treat as "any single character".
     */
    private List<String> likePatterns(List<String> raw) {
        List<String> result = new ArrayList<>();
        for (String value : raw) {
            String clean = value == null ? "" : value.replaceAll("[^A-Za-z0-9_./@()=: -]", "").strip();
            if (clean.length() >= 3) {
                result.add("%" + clean.replace("_", "\\_") + "%");
            }
        }
        return result;
    }

    private void deleteVectors(UUID repositoryId, String email) {
        FilterExpressionBuilder filter = new FilterExpressionBuilder();
        Filter.Expression expression = filter.and(
                filter.eq("repositoryId", repositoryId.toString()),
                filter.eq("ownerEmail", email)
        ).build();
        vectorStore.delete(expression);
    }

    private String truncate(String value, int max) {
        if (value == null) return "Unknown indexing failure";
        return value.length() <= max ? value : value.substring(0, max);
    }
}
