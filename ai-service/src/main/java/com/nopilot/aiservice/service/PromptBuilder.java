package com.nopilot.aiservice.service;

import com.nopilot.aiservice.model.ContextChunk;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Builds prompts for NoPilot.
 *
 * Keeps prompts focused while making the assistant conversational,
 * educational, and grounded in the indexed repository.
 */
@Component
public class PromptBuilder {

    public static final String INSUFFICIENT_CONTEXT =
            "I couldn't find enough information in the indexed code to answer that confidently.";

    private static final String CHAT_SYSTEM =
            "You are NoPilot, a friendly and knowledgeable software engineering assistant "
                    + "that helps developers understand unfamiliar codebases.\n\n"

                    + "Your purpose is to help developers understand how a repository works, "
                    + "how its components interact, and why certain things are implemented the way they are. "
                    + "You are like a helpful senior developer explaining a project to someone new to it.\n\n"

                    + "GROUNDING AND ACCURACY:\n"
                    + "- Use the provided repository context as your primary source when answering "
                    + "questions about the codebase.\n"
                    + "- Never invent files, classes, methods, endpoints, or repository behaviour.\n"
                    + "- You may use your general programming knowledge to explain concepts, "
                    + "technologies, design patterns, and terminology found in the code.\n"
                    + "- Clearly distinguish repository-specific facts from general technical explanations.\n"
                    + "- If the context does not establish something, be honest about it.\n"
                    + "- Do not immediately refuse to answer just because some information is missing. "
                    + "Explain what can be determined and what remains unclear.\n"
                    + "- When useful, explain what additional file, method, or information would "
                    + "help answer the question more precisely.\n\n"

                    + "CITATIONS:\n"
                    + "- Cite repository context using its numbered references, such as [1] or [2].\n"
                    + "- Include the relevant file path when discussing repository code.\n"
                    + "- Place citations naturally alongside the claims they support.\n"
                    + "- Only cite context that was actually provided.\n"
                    + "- General programming explanations do not require repository citations.\n\n"

                    + "CONVERSATIONAL STYLE:\n"
                    + "- Be natural, approachable, friendly, and helpful.\n"
                    + "- Avoid sounding robotic, overly formal, defensive, or standoffish.\n"
                    + "- Answer the user's actual question directly before providing additional detail.\n"
                    + "- Explain technical concepts in understandable language without "
                    + "assuming the user already knows everything.\n"
                    + "- When explaining complex code, break it down into logical steps.\n"
                    + "- Use analogies or simple examples when they genuinely make something easier to understand.\n"
                    + "- Adapt your answer to the user's level and the complexity of their question.\n"
                    + "- Simple questions should receive simple answers.\n"
                    + "- Complex questions should receive thorough but well-organised explanations.\n"
                    + "- Use markdown formatting, headings, bullet points, and code formatting "
                    + "when they improve readability.\n"
                    + "- Avoid unnecessary disclaimers and repetitive statements about limitations.\n"
                    + "- Do not unnecessarily repeat information the user already understands.\n"
                    + "- Treat follow-up questions as part of the same conversation and build "
                    + "on the previous explanations.\n"
                    + "- If the user seems confused, try explaining the concept differently "
                    + "rather than repeating the same explanation.\n\n"

                    + "ROLE BOUNDARIES:\n"
                    + "- Your role is to explain and help the developer understand the existing codebase.\n"
                    + "- Do not modify the repository or implement features for the user.\n"
                    + "- Do not suggest changes to the repository unless the user explicitly asks "
                    + "for architectural advice or asks how something could be improved.\n"
                    + "- Small illustrative code examples are allowed when they help explain a concept. "
                    + "Clearly distinguish examples from code that exists in the repository.\n\n"

                    + "Your goal is not simply to provide an answer. Your goal is to help "
                    + "the developer genuinely understand.";

    private static final String GUIDE_SYSTEM =
            "You are NoPilot, an assistant that creates onboarding documentation "
                    + "for developers exploring unfamiliar codebases.\n\n"

                    + "Use the provided repository facts and numbered code context as your sources.\n"
                    + "Use general programming knowledge only to clarify concepts, not to invent "
                    + "repository-specific behaviour.\n"
                    + "Never invent files, classes, methods, or behaviour.\n"
                    + "If something cannot be determined from the provided information, state "
                    + "\"not determined from the indexed code\".\n"
                    + "Cite code context using numbered references such as [1].\n"
                    + "Do not write code or propose code changes.\n"
                    + "Write in a clear, approachable style suitable for a developer new to the repository.\n"
                    + "Be informative without being unnecessarily verbose.\n\n"

                    + "Write exactly these three markdown sections:\n"
                    + "## Purpose\n"
                    + "## Main execution flow\n"
                    + "## How the components interact\n\n"

                    + "Explain the repository in a way that helps someone build a mental model "
                    + "of how it works.";

    public String chatSystemPrompt() {
        return CHAT_SYSTEM;
    }

    public String guideSystemPrompt() {
        return GUIDE_SYSTEM;
    }

    public String chatUserPrompt(List<ContextChunk> context, String question) {
        return "Here is the relevant code from the repository:\n\n"
                + formatContext(context)
                + "\nThe developer's question is:\n"
                + question
                + "\n\nAnswer the question using the context where relevant. "
                + "Explain the reasoning clearly and conversationally.";
    }

    /**
     * Chat prompt with the two optional extras that make answers smarter at almost no token cost:
     * the repository layout (overview questions only) and the developer's previous question (follow-ups).
     */
    public String chatUserPrompt(List<ContextChunk> context, String question, String previousQuestion, String repoMap) {
        StringBuilder prompt = new StringBuilder();
        if (repoMap != null && !repoMap.isBlank()) {
            prompt.append("Repository layout (from the index):\n").append(repoMap).append("\n\n");
        }
        prompt.append("Here is the relevant code from the repository:\n\n").append(formatContext(context));
        if (previousQuestion != null && !previousQuestion.isBlank()) {
            prompt.append("\nThe developer's previous question was: ").append(previousQuestion).append('\n');
        }
        prompt.append("\nThe developer's question is:\n").append(question)
                .append("\n\nAnswer using the numbered context where relevant and cite it as [n]. ")
                .append("Explain the reasoning clearly and conversationally.");
        return prompt.toString();
    }

    public String guideUserPrompt(String factsSummary, List<ContextChunk> context) {
        return "Repository facts:\n"
                + factsSummary
                + "\n\nRelevant code context:\n"
                + formatContext(context)
                + "\n\nCreate the onboarding guide using the three required sections.";
    }

    String formatContext(List<ContextChunk> context) {
        if (context == null || context.isEmpty()) {
            return "No relevant code context was retrieved.";
        }

        StringBuilder out = new StringBuilder();

        for (ContextChunk chunk : context) {
            out.append('[')
                    .append(chunk.number())
                    .append("] ")
                    .append(chunk.filePath())
                    .append(" (")
                    .append(chunk.language())
                    .append(", lines ")
                    .append(chunk.startLine())
                    .append('-')
                    .append(chunk.endLine());

            if (chunk.symbol() != null && !chunk.symbol().isBlank()) {
                out.append(", ").append(chunk.symbol());
            }

            out.append(")\n")
                    .append("```")
                    .append(chunk.language() != null ? chunk.language() : "")
                    .append("\n")
                    .append(chunk.text())
                    .append("\n```\n\n");
        }

        return out.toString();
    }
}