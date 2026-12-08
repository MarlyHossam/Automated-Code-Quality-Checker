package com.codequality.checker.analyzer.compiler;

import com.codequality.checker.model.DefectType;

import java.util.Locale;
import java.util.regex.Pattern;

final class CompilerDiagnosticRules {

    private CompilerDiagnosticRules() {
    }

    record Classification(
            String name,
            DefectType category,
            String suggestedSolution) {
    }

    static Classification classify(
            String code,
            String message,
            boolean syntaxPhase) {

        String text = message.toLowerCase(Locale.ROOT);

        return switch (code) {

            case "compiler.err.expected" -> {

                if (text.equals("';' expected")) {
                    yield rule(
                            "Missing Semicolon",
                            DefectType.SYNTAX,
                            "Add the required semicolon at the appropriate statement or declaration boundary."
                    );
                }

                if (text.equals("')' expected")
                        || text.equals("'(' expected")) {
                    yield rule(
                            "Missing Parenthesis",
                            DefectType.SYNTAX,
                            "Check the expression or statement and add the required parenthesis."
                    );
                }

                if (text.equals("'}' expected")
                        || text.equals("'{' expected")) {
                    yield rule(
                            "Missing Brace",
                            DefectType.SYNTAX,
                            "Check the affected block and add the required brace."
                    );
                }

                yield rule(
                        "Missing Expected Token",
                        DefectType.SYNTAX,
                        "Review the compiler message and insert the required Java token."
                );
            }

            case "compiler.err.premature.eof" ->
                    rule(
                            "Unexpected End of Source",
                            DefectType.SYNTAX,
                            "Check for incomplete statements, expressions or unclosed blocks."
                    );

            case "compiler.err.illegal.start.of.expr",
                 "compiler.err.illegal.start.of.type" ->
                    rule(
                            "Invalid Java Syntax",
                            DefectType.SYNTAX,
                            "Review the affected expression or declaration and correct its Java syntax."
                    );

            case "compiler.err.cant.resolve",
                 "compiler.err.cant.resolve.location",
                 "compiler.err.cant.resolve.args",
                 "compiler.err.cant.resolve.location.args" -> {

                if (hasSymbolKind(text, "variable")) {
                    yield rule(
                            "Unresolved Variable",
                            DefectType.VARIABLE_DATA,
                            "Check the variable declaration, spelling, scope and available dependencies."
                    );
                }

                if (hasSymbolKind(text, "method")) {
                    yield rule(
                            "Unresolved Method",
                            DefectType.LOGIC,
                            "Check the method name, declaration, receiver and available dependencies."
                    );
                }

                if (hasSymbolKind(text, "class")
                        || hasSymbolKind(text, "interface")) {
                    yield rule(
                            "Unresolved Type",
                            DefectType.VARIABLE_DATA,
                            "Check the type name, imports and dependencies. The type may be unavailable in single-file analysis."
                    );
                }

                yield rule(
                        "Unresolved Symbol",
                        DefectType.VARIABLE_DATA,
                        "Check the symbol declaration, spelling, scope, imports and dependencies."
                );
            }

            case "compiler.err.var.might.not.have.been.initialized" ->
                    rule(
                            "Uninitialized Variable",
                            DefectType.VARIABLE_DATA,
                            "Ensure the variable is assigned a valid value on every required execution path before use."
                    );

            case "compiler.err.prob.found.req" -> {

                if (text.startsWith("incompatible types:")) {
                    yield rule(
                            "Incompatible Types",
                            DefectType.VARIABLE_DATA,
                            "Use a value compatible with the required Java type. Review assignments, arguments or return expressions as appropriate."
                    );
                }

                yield fallback(syntaxPhase);
            }

            case "compiler.err.already.defined" -> {

                if (text.startsWith("variable ")) {
                    yield rule(
                            "Duplicate Variable Declaration",
                            DefectType.VARIABLE_DATA,
                            "Remove or rename the conflicting variable declaration and review its scope."
                    );
                }

                yield rule(
                        "Duplicate Declaration",
                        DefectType.VARIABLE_DATA,
                        "Remove or rename the conflicting declaration."
                );
            }

            case "compiler.err.unexpected.type" -> {

                if (Pattern.compile(
                        "(?m)^\\s*required:\\s*variable\\s*$"
                ).matcher(text).find()
                        && Pattern.compile(
                        "(?m)^\\s*found:\\s*value\\s*$"
                ).matcher(text).find()) {

                    yield rule(
                            "Invalid Variable Target",
                            DefectType.VARIABLE_DATA,
                            "Use a valid writable variable where Java requires a variable rather than a value."
                    );
                }

                yield fallback(syntaxPhase);
            }

            case "compiler.err.cant.assign.val.to.var" -> {

                if (text.contains("final variable")) {
                    yield rule(
                            "Final Variable Reassignment",
                            DefectType.VARIABLE_DATA,
                            "Avoid assigning a new value to an already assigned final variable. Review its initialization and intended immutability."
                    );
                }

                yield fallback(syntaxPhase);
            }

            case "compiler.err.cant.apply.symbol",
                 "compiler.err.cant.apply.symbols" -> {

                if (text.startsWith("method ")
                        || text.contains("no suitable method")) {
                    yield rule(
                            "Invalid Method Arguments",
                            DefectType.LOGIC,
                            "Check the number, order and types of arguments against the available method signatures."
                    );
                }

                yield rule(
                        "Invalid Callable Arguments",
                        DefectType.LOGIC,
                        "Check the arguments against the available method or constructor signatures."
                );
            }

            case "compiler.err.missing.ret.stmt" ->
                    rule(
                            "Missing Return Statement",
                            DefectType.LOGIC,
                            "Ensure every required execution path returns a value compatible with the declared return type."
                    );

            case "compiler.err.unreachable.stmt" ->
                    rule(
                            "Compiler-Detected Unreachable Code",
                            DefectType.LOGIC,
                            "Review the preceding control flow and remove or restructure statements that cannot be reached."
                    );

            case "compiler.err.class.public.should.be.in.file" ->
                    rule(
                            "Public Type and Filename Mismatch",
                            DefectType.SYNTAX,
                            "Make the Java filename match the public type name."
                    );

            case "compiler.err.report.access" ->
                    rule(
                            "Invalid Access",
                            DefectType.LOGIC,
                            "Review the access modifier and use an accessible declaration or an appropriate public interface."
                    );

            case "compiler.err.unreported.exception.need.to.catch.or.throw" ->
                    rule(
                            "Unhandled Checked Exception",
                            DefectType.LOGIC,
                            "Handle the checked exception with an appropriate catch block or declare it in the method's throws clause."
                    );

            case "compiler.err.doesnt.exist" ->
                    rule(
                            "Unresolved Package",
                            DefectType.VARIABLE_DATA,
                            "Check the package name and required dependencies. The package may be unavailable in single-file analysis."
                    );

            default -> fallback(syntaxPhase);
        };
    }

    private static boolean hasSymbolKind(
            String message,
            String kind) {

        return Pattern.compile(
                "(?m)^\\s*symbol:\\s*"
                        + Pattern.quote(kind)
                        + "\\b"
        ).matcher(message).find();
    }

    private static Classification rule(
            String name,
            DefectType category,
            String suggestedSolution) {

        return new Classification(
                name,
                category,
                suggestedSolution
        );
    }

    private static Classification fallback(
            boolean syntaxPhase) {

        return rule(
                syntaxPhase
                        ? "Java Syntax Error"
                        : "Java Compilation Error",
                syntaxPhase
                        ? DefectType.SYNTAX
                        : DefectType.VARIABLE_DATA,
                "Review the reported compiler error and correct the affected Java code."
        );
    }
}
