package com.codequality.checker.analyzer.compiler;

import com.codequality.checker.model.DefectType;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class CompilerDiagnosticRulesTests {
    @ParameterizedTest(name = "[{index}] {0} -> {3}")
    @MethodSource("diagnostics")
    void classifiesCompilerDiagnostic(String code, String message, boolean syntaxPhase,
                                     String name, DefectType category) {
        var classification = CompilerDiagnosticRules.classify(code, message, syntaxPhase);

        assertEquals(name, classification.name());
        assertEquals(category, classification.category());
        assertFalse(classification.suggestedSolution().isBlank());
    }

    private static Stream<Arguments> diagnostics() {
        return Stream.of(
                Arguments.of("compiler.err.expected",
                        "';' expected", true,
                        "Missing Semicolon", DefectType.SYNTAX),
                Arguments.of("compiler.err.premature.eof",
                        "reached end of file while parsing", true,
                        "Unexpected End of Source", DefectType.SYNTAX),
                Arguments.of("compiler.err.expected",
                        "')' expected", true,
                        "Missing Parenthesis", DefectType.SYNTAX),
                Arguments.of("compiler.err.illegal.start.of.expr",
                        "illegal start of expression", true,
                        "Invalid Java Syntax", DefectType.SYNTAX),
                Arguments.of("compiler.err.cant.resolve.location",
                        "cannot find symbol\n  symbol:   variable missing\n  location: class Main", false,
                        "Unresolved Variable", DefectType.VARIABLE_DATA),
                Arguments.of("compiler.err.var.might.not.have.been.initialized",
                        "variable n might not have been initialized", false,
                        "Uninitialized Variable", DefectType.VARIABLE_DATA),
                Arguments.of("compiler.err.prob.found.req",
                        "incompatible types: java.lang.String cannot be converted to int", false,
                        "Incompatible Types", DefectType.VARIABLE_DATA),
                Arguments.of("compiler.err.already.defined",
                        "variable n is already defined in method m()", false,
                        "Duplicate Variable Declaration", DefectType.VARIABLE_DATA),
                Arguments.of("compiler.err.unexpected.type",
                        "unexpected type\n  required: variable\n  found:    value", false,
                        "Invalid Variable Target", DefectType.VARIABLE_DATA),
                Arguments.of("compiler.err.cant.assign.val.to.var",
                        "cannot assign a value to final variable n", false,
                        "Final Variable Reassignment", DefectType.VARIABLE_DATA),
                Arguments.of("compiler.err.cant.resolve.location.args",
                        "cannot find symbol\n  symbol:   method missing()\n  location: class Main", false,
                        "Unresolved Method", DefectType.LOGIC),
                Arguments.of("compiler.err.cant.apply.symbol",
                        "method f in class Main cannot be applied to given types;\n  required: int\n  found:    no arguments\n  reason: actual and formal argument lists differ in length", false,
                        "Invalid Method Arguments", DefectType.LOGIC),
                Arguments.of("compiler.err.missing.ret.stmt",
                        "missing return statement", false,
                        "Missing Return Statement", DefectType.LOGIC),
                Arguments.of("compiler.err.prob.found.req",
                        "incompatible types: java.lang.String cannot be converted to int", false,
                        "Incompatible Types", DefectType.VARIABLE_DATA),
                Arguments.of("compiler.err.unreachable.stmt",
                        "unreachable statement", false,
                        "Compiler-Detected Unreachable Code", DefectType.LOGIC),
                Arguments.of("compiler.err.class.public.should.be.in.file",
                        "class Main is public, should be declared in a file named Main.java", false,
                        "Public Type and Filename Mismatch", DefectType.SYNTAX),
                Arguments.of("compiler.err.report.access",
                        "value has private access in java.lang.String", false,
                        "Invalid Access", DefectType.LOGIC),
                Arguments.of("compiler.err.unreported.exception.need.to.catch.or.throw",
                        "unreported exception java.io.IOException; must be caught or declared to be thrown", false,
                        "Unhandled Checked Exception", DefectType.LOGIC),
                Arguments.of("compiler.err.doesnt.exist",
                        "package org.springframework.stereotype does not exist", false,
                        "Unresolved Package", DefectType.VARIABLE_DATA),
                Arguments.of("compiler.err.cant.resolve.location",
                        "cannot find symbol\n  symbol:   class MissingType\n  location: class Main", false,
                        "Unresolved Type", DefectType.VARIABLE_DATA),
                Arguments.of("compiler.err.expected",
                        "'}' expected", true,
                        "Missing Brace", DefectType.SYNTAX),
                Arguments.of("compiler.err.unknown.syntax",
                        "unknown parser error", true,
                        "Java Syntax Error", DefectType.SYNTAX),
                Arguments.of("compiler.err.unknown.semantic",
                        "unknown compiler error", false,
                        "Java Compilation Error", DefectType.VARIABLE_DATA),
                Arguments.of("compiler.err.cant.resolve",
                        "cannot find symbol\n  symbol: class Component", false,
                        "Unresolved Type", DefectType.VARIABLE_DATA),
                Arguments.of("compiler.err.already.defined",
                        "method m() is already defined in class Main", false,
                        "Duplicate Declaration", DefectType.VARIABLE_DATA),
                Arguments.of("compiler.err.unexpected.type",
                        "unexpected type\n  required: class\n  found:    variable", false,
                        "Java Compilation Error", DefectType.VARIABLE_DATA),
                Arguments.of("compiler.err.expected",
                        "']' expected", true,
                        "Missing Expected Token", DefectType.SYNTAX),
                Arguments.of("compiler.err.cant.apply.symbol",
                        "constructor Main in class Main cannot be applied to given types;\n  required: int\n  found:    no arguments\n  reason: actual and formal argument lists differ in length", false,
                        "Invalid Callable Arguments", DefectType.LOGIC)
        );
    }
}
