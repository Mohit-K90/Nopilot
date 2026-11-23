package com.nopilot.aiservice.service;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cleans a model answer before it is returned:
 *  - citations that point to a context number that does not exist ("[9]" when only 5 chunks were sent)
 *    are removed, so the answer never cites something the model was not given;
 *  - the set of really-cited context numbers is reported (the UI highlights those sources).
 */
public final class AnswerPostProcessor {

    public record Result(String answer, Set<Integer> cited) {
    }

    private static final Pattern CITATION = Pattern.compile("( ?)\\[(\\d{1,2}(?:\\s*,\\s*\\d{1,2})*)]");

    private AnswerPostProcessor() {
    }

    public static Result process(String answer, int contextSize) {

        String text = answer == null ? "" : answer;
        Set<Integer> cited = new LinkedHashSet<>();
        Matcher matcher = CITATION.matcher(text);
        StringBuilder out = new StringBuilder();

        while (matcher.find()) {
            StringBuilder valid = new StringBuilder();
            for (String part : matcher.group(2).split(",")) {
                int number = Integer.parseInt(part.trim());
                if (number >= 1 && number <= contextSize) {
                    cited.add(number);
                    valid.append(valid.length() == 0 ? "" : ", ").append(number);
                }
            }
            matcher.appendReplacement(out, valid.length() == 0 ? "" : Matcher.quoteReplacement(matcher.group(1) + "[" + valid + "]"));
        }
        matcher.appendTail(out);

        String cleaned = out.toString()
                .replaceAll("[ \\t]+\\n", "\n")
                .replaceAll("\\n{3,}", "\n\n")
                .strip();
        return new Result(cleaned, cited);
    }
}
