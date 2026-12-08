package com.codequality.checker.analyzer.pmd;

import net.sourceforge.pmd.lang.ast.Node;
import net.sourceforge.pmd.lang.java.JavaLanguageModule;
import net.sourceforge.pmd.lang.java.ast.ASTIfStatement;
import net.sourceforge.pmd.lang.java.rule.codestyle.EmptyControlStatementRule;
import net.sourceforge.pmd.reporting.RuleContext;

/** Applies PMD's empty control statement check only to if and else bodies. */
final class EmptyConditionalBranchRule extends EmptyControlStatementRule {
    static final String NAME = "EmptyConditionalBranch";

    EmptyConditionalBranchRule() {
        setName(NAME);
        setLanguage(JavaLanguageModule.getInstance());
        // PMD 7.20.0 defaults allowCommentedBlocks to false.
    }

    @Override
    public void apply(Node node, RuleContext context) {
        if (node instanceof ASTIfStatement statement) {
            visit(statement, context);
        }
    }
}
