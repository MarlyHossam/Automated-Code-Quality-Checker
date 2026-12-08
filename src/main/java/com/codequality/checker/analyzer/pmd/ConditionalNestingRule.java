package com.codequality.checker.analyzer.pmd;

import net.sourceforge.pmd.lang.ast.Node;
import net.sourceforge.pmd.lang.java.ast.ASTExecutableDeclaration;
import net.sourceforge.pmd.lang.java.ast.ASTIfStatement;
import net.sourceforge.pmd.lang.java.ast.ASTLambdaExpression;
import net.sourceforge.pmd.lang.java.ast.ASTTypeDeclaration;
import net.sourceforge.pmd.lang.java.rule.design.AvoidDeeplyNestedIfStmtsRule;
import net.sourceforge.pmd.lang.rule.RuleTargetSelector;

/**
 * Counts enclosing if statements within one executable scope. A direct else-if stays at the same level.
 */
public final class ConditionalNestingRule extends AvoidDeeplyNestedIfStmtsRule {
    @Override
    protected RuleTargetSelector buildTargetSelector() {
        return RuleTargetSelector.forTypes(ASTIfStatement.class);
    }

    @Override
    public Object visit(ASTIfStatement node, Object data) {
        int problemDepth = (Integer) getProperty(getPropertyDescriptor("problemDepth"));
        if (!isElseIf(node, node.getParent()) && conditionalDepth(node) == problemDepth) {
            asCtx(data).addViolation(node, problemDepth);
        }
        return data;
    }

    private static int conditionalDepth(ASTIfStatement statement) {
        int depth = 1;
        Node child = statement;
        for (Node parent = statement.getParent(); parent != null; parent = parent.getParent()) {
            if (parent instanceof ASTLambdaExpression || parent instanceof ASTExecutableDeclaration
                    || parent instanceof ASTTypeDeclaration) {
                break;
            }
            if (parent instanceof ASTIfStatement && !isElseIf(child, parent)) {
                depth++;
            }
            child = parent;
        }
        return depth;
    }

    private static boolean isElseIf(Node child, Node parent) {
        return child instanceof ASTIfStatement && parent instanceof ASTIfStatement enclosing
                && enclosing.getElseBranch() == child;
    }
}
