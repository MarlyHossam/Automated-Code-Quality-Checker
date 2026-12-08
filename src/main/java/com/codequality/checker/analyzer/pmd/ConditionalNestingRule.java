package com.codequality.checker.analyzer.pmd;

import net.sourceforge.pmd.lang.java.ast.ASTIfStatement;
import net.sourceforge.pmd.lang.java.ast.ASTStatement;
import net.sourceforge.pmd.lang.java.rule.design.AvoidDeeplyNestedIfStmtsRule;
import net.sourceforge.pmd.reporting.RuleContext;

/**
 * Extends PMD's if-depth check to count nesting inside else bodies while
 * keeping a direct else-if at the same level.
 */
public final class ConditionalNestingRule extends AvoidDeeplyNestedIfStmtsRule {
    private int depth;
    private int problemDepth;

    @Override
    public void start(RuleContext context) {
        depth = 0;
        problemDepth = (Integer) getProperty(getPropertyDescriptor("problemDepth"));
    }

    @Override
    public Object visit(ASTIfStatement node, Object data) {
        if (depth + 1 == problemDepth) {
            asCtx(data).addViolation(node, problemDepth);
            return data;
        }

        super.apply(node.getCondition(), asCtx(data));
        visitNestedBranch(node.getThenBranch(), data);
        ASTStatement elseBranch = node.getElseBranch();
        if (elseBranch instanceof ASTIfStatement nextIf) {
            visit(nextIf, data);
        } else if (elseBranch != null) {
            visitNestedBranch(elseBranch, data);
        }
        return data;
    }

    private void visitNestedBranch(ASTStatement branch, Object data) {
        depth++;
        try {
            super.apply(branch, asCtx(data));
        } finally {
            depth--;
        }
    }
}
