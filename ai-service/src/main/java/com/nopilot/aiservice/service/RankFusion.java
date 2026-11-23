package com.nopilot.aiservice.service;

import com.nopilot.aiservice.model.RetrievedChunk;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reciprocal Rank Fusion: merges several ranked result lists (vector search, keyword search, file-name
 * matches) into one ranking without needing their scores to be comparable.
 * The fused score is normalised to (0, 1]: 1.0 means "ranked first in every list".
 */
public final class RankFusion {

    private static final double K = 60.0;

    private RankFusion() {
    }

    public static List<RetrievedChunk> fuse(List<List<RetrievedChunk>> lists, double[] weights, int limit) {

        Map<String, Double> fused = new HashMap<>();
        Map<String, RetrievedChunk> first = new LinkedHashMap<>();
        double best = 0;

        for (int l = 0; l < lists.size(); l++) {
            double weight = weights[l];
            best += weight / (K + 1);
            List<RetrievedChunk> list = lists.get(l);
            for (int rank = 0; rank < list.size(); rank++) {
                RetrievedChunk chunk = list.get(rank);
                String key = keyOf(chunk);
                fused.merge(key, weight / (K + rank + 1), Double::sum);
                first.putIfAbsent(key, chunk);
            }
        }

        List<String> order = new ArrayList<>(first.keySet());
        order.sort(Comparator.comparingDouble((String key) -> fused.get(key)).reversed()); // stable: ties keep first-seen order

        List<RetrievedChunk> result = new ArrayList<>();
        for (String key : order) {
            if (result.size() >= limit) {
                break;
            }
            RetrievedChunk chunk = first.get(key);
            double score = best == 0 ? 0 : Math.min(1.0, fused.get(key) / best);
            result.add(new RetrievedChunk(chunk.id(), score, chunk.metadata(), chunk.text()));
        }
        return result;
    }

    private static String keyOf(RetrievedChunk chunk) {
        return chunk.id() != null ? chunk.id() : chunk.filePath() + ":" + chunk.startLine();
    }
}
