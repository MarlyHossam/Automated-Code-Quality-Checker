package com.codequality.checker.analyzer.pmd;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import net.sourceforge.pmd.lang.java.ast.ASTAnnotationTypeDeclaration;
import net.sourceforge.pmd.lang.java.ast.ASTAssignableExpr.ASTNamedReferenceExpr;
import net.sourceforge.pmd.lang.java.ast.ASTAssignmentExpression;
import net.sourceforge.pmd.lang.java.ast.ASTClassDeclaration;
import net.sourceforge.pmd.lang.java.ast.ASTCompactConstructorDeclaration;
import net.sourceforge.pmd.lang.java.ast.ASTConstructorDeclaration;
import net.sourceforge.pmd.lang.java.ast.ASTEnumDeclaration;
import net.sourceforge.pmd.lang.java.ast.ASTExecutableDeclaration;
import net.sourceforge.pmd.lang.java.ast.ASTExpression;
import net.sourceforge.pmd.lang.java.ast.ASTExpressionStatement;
import net.sourceforge.pmd.lang.java.ast.ASTFieldAccess;
import net.sourceforge.pmd.lang.java.ast.ASTFormalParameters;
import net.sourceforge.pmd.lang.java.ast.ASTMethodDeclaration;
import net.sourceforge.pmd.lang.java.ast.ASTReturnStatement;
import net.sourceforge.pmd.lang.java.ast.ASTThisExpression;
import net.sourceforge.pmd.lang.java.ast.ASTVariableAccess;
import net.sourceforge.pmd.lang.java.ast.JavaNode;
import net.sourceforge.pmd.lang.java.ast.JavadocComment;
import net.sourceforge.pmd.lang.java.ast.JavadocCommentOwner;
import net.sourceforge.pmd.lang.java.ast.ModifierOwner;
import net.sourceforge.pmd.lang.java.rule.AbstractJavaRulechainRule;
import net.sourceforge.pmd.lang.java.symbols.JFieldSymbol;
import net.sourceforge.pmd.lang.java.symbols.JMethodSymbol;
import net.sourceforge.pmd.lang.java.types.TypeTestUtil;
import net.sourceforge.pmd.properties.PropertyDescriptor;
import net.sourceforge.pmd.properties.PropertyFactory;

/** Reports missing or incomplete Javadoc according to the configured finding type. */
public final class JavadocDocumentationRule extends AbstractJavaRulechainRule {
    private static final PropertyDescriptor<Boolean> CHECK_MISSING = PropertyFactory.booleanProperty("checkMissing")
            .desc("Selects missing Javadoc findings when true and completeness findings when false.")
            .defaultValue(true)
            .build();

    public JavadocDocumentationRule() {
        super(ASTClassDeclaration.class, ASTMethodDeclaration.class,
                ASTConstructorDeclaration.class, ASTCompactConstructorDeclaration.class);
        definePropertyDescriptor(CHECK_MISSING);
    }

    @Override
    public Object visitJavaNode(JavaNode node, Object data) {
        if (!(node instanceof JavadocCommentOwner declaration)
                || !(node instanceof ModifierOwner modifiers)
                || !requiresJavadoc(modifiers)) {
            return data;
        }

        boolean checkMissing = getProperty(CHECK_MISSING);
        var comment = classicJavadoc(declaration);
        if (comment == null) {
            if (checkMissing && !hasMissingJavadocExemption(declaration)) {
                asCtx(data).addViolation(declaration, missingDescription(declaration));
            }
        } else if (!checkMissing) {
            boolean canInherit = inheritsCompleteJavadoc(declaration);
            var javadoc = JavadocContents.read(comment, canInherit);
            if (!javadoc.inheritsOnly() || !canInherit) {
                List<String> problems = completenessProblems(declaration, javadoc);
                if (!problems.isEmpty()) {
                    asCtx(data).addViolation(declaration, "Javadoc is incomplete: " + String.join("; ", problems) + ".");
                }
            }
        }
        return data;
    }

    private static boolean requiresJavadoc(ModifierOwner declaration) {
        if (!declaration.hasVisibility(ModifierOwner.Visibility.V_PUBLIC)) {
            return false;
        }
        if (declaration instanceof ASTClassDeclaration type) {
            return !type.isInterface();
        }
        return !(declaration.getEnclosingType() instanceof ASTAnnotationTypeDeclaration)
                && !(declaration instanceof ASTConstructorDeclaration
                    && declaration.getEnclosingType() instanceof ASTEnumDeclaration);
    }

    private static JavadocComment classicJavadoc(JavadocCommentOwner declaration) {
        var comment = declaration.getJavadocComment();
        return comment != null && comment.getText().startsWith("/**") ? comment : null;
    }

    private static boolean hasMissingJavadocExemption(JavadocCommentOwner declaration) {
        return declaration instanceof ASTMethodDeclaration method
                && (isSimpleAccessor(method) || inheritsCompleteJavadoc(method));
    }

    private static boolean inheritsCompleteJavadoc(JavadocCommentOwner declaration) {
        if (!(declaration instanceof ASTMethodDeclaration method) || !method.isOverridden()) {
            return false;
        }
        var visited = new HashSet<ASTMethodDeclaration>();
        while (visited.add(method) && method.isOverridden()
                && method.getOverriddenMethod().getSymbol() instanceof JMethodSymbol parent) {
            ASTMethodDeclaration inherited = parent.tryGetNode();
            if (inherited == null) {
                break;
            }
            var comment = classicJavadoc(inherited);
            if (comment != null) {
                var javadoc = JavadocContents.read(comment, false);
                if (!javadoc.inheritsOnly()) {
                    return completenessProblems(inherited, javadoc).isEmpty();
                }
            }
            method = inherited;
        }
        return false;
    }

    private static List<String> completenessProblems(JavadocCommentOwner declaration, JavadocContents javadoc) {
        if (!javadoc.hasContent()) {
            return List.of("empty Javadoc");
        }
        var problems = new ArrayList<String>();
        if (declaration instanceof ASTExecutableDeclaration executable) {
            for (var parameter : ASTFormalParameters.orEmpty(executable.getFormalParameters())) {
                String tag = parameter.getVarId().getName();
                var description = javadoc.parameters().getOrDefault(tag, JavadocContents.Description.MISSING);
                addProblem(problems, "@param " + tag, description);
            }
        }
        if (declaration instanceof ASTMethodDeclaration method && !method.isVoid()) {
            addProblem(problems, "@return", javadoc.returnDescription());
        }
        return problems;
    }

    private static void addProblem(List<String> problems, String tag, JavadocContents.Description description) {
        switch (description) {
            case MISSING -> problems.add("missing " + tag);
            case EMPTY -> problems.add("empty description for " + tag);
            case PRESENT -> { }
        }
    }

    private static String missingDescription(JavadocCommentOwner declaration) {
        if (declaration instanceof ASTClassDeclaration type) {
            return "Public class " + type.getSimpleName() + " is missing Javadoc.";
        }
        if (declaration instanceof ASTMethodDeclaration method) {
            return "Public method " + method.getName() + " is missing Javadoc.";
        }
        return "Public constructor " + declaration.getEnclosingType().getSimpleName() + " is missing Javadoc.";
    }

    private static boolean isSimpleAccessor(ASTMethodDeclaration method) {
        var body = method.getBody();
        if (body == null || body.size() != 1) {
            return false;
        }

        var statement = body.get(0);
        if (method.getArity() == 0 && statement instanceof ASTReturnStatement result && !method.isVoid()) {
            var field = ownField(method, result.getExpr());
            if (field != null) {
                String property = capitalized(field.getSimpleName());
                return method.getName().equals("get" + property)
                        || method.getName().equals("is" + property)
                            && TypeTestUtil.isA(boolean.class, method.getResultTypeNode());
            }
        }
        if (method.getArity() == 1 && method.isVoid() && statement instanceof ASTExpressionStatement expression
                && expression.getExpr() instanceof ASTAssignmentExpression assignment && !assignment.isCompound()) {
            var field = ownField(method, assignment.getLeftOperand());
            return field != null && method.getName().equals("set" + capitalized(field.getSimpleName()))
                    && assignment.getRightOperand() instanceof ASTVariableAccess value
                    && method.getFormalParameters().get(0).getVarId().getSymbol().equals(value.getReferencedSym());
        }
        return false;
    }

    private static JFieldSymbol ownField(ASTMethodDeclaration method, ASTExpression expression) {
        if (expression instanceof ASTNamedReferenceExpr reference
                && (!(expression instanceof ASTFieldAccess access) || access.getQualifier() instanceof ASTThisExpression)
                && reference.getReferencedSym() instanceof JFieldSymbol field
                && field.getEnclosingClass().equals(method.getEnclosingType().getSymbol())) {
            return field;
        }
        return null;
    }

    private static String capitalized(String fieldName) {
        int initial = fieldName.codePointAt(0);
        return Character.toString(Character.toUpperCase(initial)) + fieldName.substring(Character.charCount(initial));
    }
}
