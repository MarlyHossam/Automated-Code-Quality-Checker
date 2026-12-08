package com.codequality.checker.analyzer.pmd;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import net.sourceforge.pmd.lang.java.ast.JavadocComment;

/** Reads block and inline tags from one Javadoc comment already associated by PMD. */
record JavadocContents(boolean hasContent, boolean inheritsOnly, Map<String, Description> parameters,
                       Description returnDescription) {
    private static final Pattern TOKENS = Pattern.compile(
            "(?m)^\\h*@([A-Za-z][A-Za-z0-9]*)\\b|\\{@([A-Za-z][A-Za-z0-9]*)\\b|<!--|<(/?)(?i:pre|code)\\b[^<>]*>");
    private static final Pattern INLINE_OR_COMMENT = Pattern.compile("\\{@([A-Za-z][A-Za-z0-9]*)\\b|<!--");
    private static final Pattern PARAMETER = Pattern.compile(
            "\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*(?=\\p{javaWhitespace}|$)");
    private static final Pattern INHERIT_ONLY = Pattern.compile("\\{@inheritDoc\\s*}");
    private static final Pattern FORMATTING = Pattern.compile(
            "(?i)</?[a-z][a-z0-9:-]*(?:\\s[^<>]*+|/)?>"
                    + "|&(?:nbsp|ensp|emsp|thinsp|#0*(?:9|10|13|32|160)|#x0*(?:9|a|d|20|a0));|[\\s\\p{Z}*]+");

    enum Description {
        MISSING, EMPTY, PRESENT;

        Description or(Description other) {
            if (this == PRESENT || other == PRESENT) {
                return PRESENT;
            }
            return this == EMPTY || other == EMPTY ? EMPTY : MISSING;
        }
    }

    static JavadocContents read(JavadocComment comment, boolean canInherit) {
        String raw = comment.getText().toString();
        String body = raw.substring(3, Math.max(3, raw.length() - 2)).lines()
                .map(line -> line.stripLeading().replaceFirst("^\\*\\h?", ""))
                .collect(Collectors.joining("\n"));

        var tags = new ArrayList<BlockTag>();
        Description returns = Description.MISSING;
        var tokens = TOKENS.matcher(body);
        int codeDepth = 0;
        int offset = 0;
        while (tokens.find(offset)) {
            offset = tokens.end();
            if (tokens.group(1) != null) {
                if (codeDepth == 0) {
                    tags.add(new BlockTag(tokens.group(1), tokens.start(), offset));
                }
            } else if (tokens.group(2) != null) {
                int close = endOfInlineTag(body, offset);
                if (close < 0) {
                    break;
                }
                // Java 21 permits an inline return at the beginning of the main description.
                if (codeDepth == 0 && tags.isEmpty() && "return".equals(tokens.group(2))
                        && body.substring(0, tokens.start()).isBlank()) {
                    returns = descriptionOf(body.substring(offset, close), canInherit);
                }
                offset = close + 1;
            } else if (tokens.group(3) != null) {
                if ("/".equals(tokens.group(3))) {
                    codeDepth = Math.max(0, codeDepth - 1);
                } else if (!tokens.group().endsWith("/>")) {
                    codeDepth++;
                }
            } else {
                offset = afterHtmlComment(body, offset);
            }
        }

        Map<String, Description> parameters = new HashMap<>();
        for (int index = 0; index < tags.size(); index++) {
            BlockTag tag = tags.get(index);
            int end = index + 1 < tags.size() ? tags.get(index + 1).start() : body.length();
            String value = body.substring(tag.valueStart(), end).strip();
            if ("param".equals(tag.name())) {
                var identifier = PARAMETER.matcher(value);
                if (identifier.lookingAt()) {
                    Description description = descriptionOf(value.substring(identifier.end()), canInherit);
                    parameters.merge(identifier.group(), description, Description::or);
                }
            } else if ("return".equals(tag.name())) {
                returns = returns.or(descriptionOf(value, canInherit));
            }
        }

        boolean hasContent = !tags.isEmpty() || returns != Description.MISSING
                || descriptionOf(body, canInherit) == Description.PRESENT;
        return new JavadocContents(hasContent, INHERIT_ONLY.matcher(body.strip()).matches(),
                Map.copyOf(parameters), returns);
    }

    private static Description descriptionOf(String text, boolean canInherit) {
        var markup = INLINE_OR_COMMENT.matcher(text);
        int offset = 0;
        while (markup.find(offset)) {
            if (hasPlainText(text.substring(offset, markup.start()))) {
                return Description.PRESENT;
            }
            offset = markup.end();
            String tag = markup.group(1);
            if (tag == null) {
                offset = afterHtmlComment(text, offset);
                continue;
            }
            int close = endOfInlineTag(text, offset);
            if (close < 0) {
                return Description.EMPTY;
            }
            String value = text.substring(offset, close);
            boolean described = switch (tag) {
                case "inheritDoc" -> canInherit;
                case "code", "literal" -> !value.isBlank();
                default -> hasPlainText(value);
            };
            if (described) {
                return Description.PRESENT;
            }
            offset = close + 1;
        }
        return hasPlainText(text.substring(offset)) ? Description.PRESENT : Description.EMPTY;
    }

    private static boolean hasPlainText(String text) {
        return !FORMATTING.matcher(text).replaceAll("").isEmpty();
    }

    private static int afterHtmlComment(String text, int start) {
        int end = text.indexOf("-->", start);
        return end < 0 ? text.length() : end + 3;
    }

    private static int endOfInlineTag(String text, int start) {
        int braces = 1;
        for (int index = start; index < text.length(); index++) {
            char character = text.charAt(index);
            if (character == '{') {
                braces++;
            } else if (character == '}' && --braces == 0) {
                return index;
            }
        }
        return -1;
    }

    private record BlockTag(String name, int start, int valueStart) {}
}
