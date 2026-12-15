package com.codequality.checker.analyzer.pmd;

import java.util.regex.Pattern;
import net.sourceforge.pmd.lang.java.JavaLanguageModule;
import net.sourceforge.pmd.lang.java.ast.ASTCompilationUnit;
import net.sourceforge.pmd.lang.java.ast.JavaComment;
import net.sourceforge.pmd.lang.java.rule.AbstractJavaRulechainRule;

/** Checks the content of existing ordinary Java comments. */
final class OrdinaryCommentRule extends AbstractJavaRulechainRule {
    static final String NAME = "OrdinaryComment";
    private static final Pattern BLOCK_LINE_PREFIX = Pattern.compile("(?m)^\\h*\\*(?=\\s|$)");
    private static final Pattern PLACEHOLDER = Pattern.compile("(?i)(?:TODO|FIXME)\\s*:?");

    OrdinaryCommentRule() {
        super(ASTCompilationUnit.class);
        setName(NAME);
        setLanguage(JavaLanguageModule.getInstance());
    }

    @Override
    public Object visit(ASTCompilationUnit unit, Object data) {
        for (JavaComment comment : unit.getComments()) {
            PmdCpdAnalyzer.checkCancelled();
            String raw = comment.getText().toString();
            // Keep documentation-shaped comments under the existing Javadoc policy.
            if (comment.hasJavadocContent() || raw.startsWith("///")) {
                continue;
            }

            String content = comment.isSingleLine() ? raw.substring(2).strip()
                    : BLOCK_LINE_PREFIX.matcher(raw.substring(2, raw.length() - 2)).replaceAll("").strip();
            if (content.isEmpty() || PLACEHOLDER.matcher(content).matches()) {
                asCtx(data).addViolationWithPosition(unit, comment.getToken(),
                        "This comment is empty or contains only a TODO or FIXME marker.");
            }
        }
        return data;
    }
}
