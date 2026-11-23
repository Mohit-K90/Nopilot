package com.nopilot.aiservice.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * A few lines describing the repository layout (languages, busiest folders), built from the indexed
 * file paths. Added to overview-style questions only, so the model knows the shape of the project
 * without the whole repository being sent.
 */
public final class RepoMap {

    private static final int MAX_FOLDERS = 8;
    private static final int MAX_CHARS = 700;

    private RepoMap() {
    }

    public static String summarize(List<String> paths) {

        if (paths == null || paths.isEmpty()) {
            return "";
        }

        Map<String, Integer> languages = new TreeMap<>();
        Map<String, Integer> folders = new TreeMap<>();

        for (String path : paths) {
            int dot = path.lastIndexOf('.');
            String extension = dot < 0 ? "" : path.substring(dot + 1).toLowerCase(Locale.ROOT);
            String language = switch (extension) {
                case "java" -> "Java";
                case "py" -> "Python";
                case "js", "jsx", "mjs" -> "JavaScript";
                case "ts", "tsx" -> "TypeScript";
                case "md", "rst", "txt" -> "docs";
                case "xml", "yml", "yaml", "json", "properties", "toml", "gradle" -> "config";
                default -> "other";
            };
            languages.merge(language, 1, Integer::sum);

            int slash = path.lastIndexOf('/');
            folders.merge(slash < 0 ? "(root)" : tail(path.substring(0, slash), 4), 1, Integer::sum);
        }

        List<String> languageParts = new ArrayList<>();
        languages.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .forEach(e -> languageParts.add(e.getKey() + " " + e.getValue()));

        List<String> folderParts = new ArrayList<>();
        folders.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(MAX_FOLDERS)
                .forEach(e -> folderParts.add(e.getKey() + " (" + e.getValue() + ")"));

        String text = "Indexed files: " + paths.size() + ". Languages: " + String.join(", ", languageParts)
                + ". Busiest folders: " + String.join("; ", folderParts) + ".";
        return text.length() <= MAX_CHARS ? text : text.substring(0, MAX_CHARS);
    }

    /** Keeps the last n path segments so deep package paths stay readable. */
    private static String tail(String directory, int segments) {
        String[] parts = directory.split("/");
        if (parts.length <= segments) {
            return directory;
        }
        return ".../" + String.join("/", java.util.Arrays.copyOfRange(parts, parts.length - segments, parts.length));
    }
}
