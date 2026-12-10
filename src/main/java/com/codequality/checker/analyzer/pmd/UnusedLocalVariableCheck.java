package com.codequality.checker.analyzer.pmd;

import net.sourceforge.pmd.lang.java.ast.ASTLocalVariableDeclaration;
import net.sourceforge.pmd.lang.java.rule.bestpractices.UnusedLocalVariableRule;

public class UnusedLocalVariableCheck extends UnusedLocalVariableRule {
    @Override
    public Object visit(ASTLocalVariableDeclaration declaration, Object data) {
        // PMD treats names starting with "unused" as intentional. This checker still reports unread declarations.
        for (var variable : declaration.getVarIds()) {
            if (variable.getName().startsWith("unused") && variable.getLocalUsages().isEmpty()) {
                asCtx(data).addViolation(variable, variable.getName());
            }
        }
        return super.visit(declaration, data);
    }
}
