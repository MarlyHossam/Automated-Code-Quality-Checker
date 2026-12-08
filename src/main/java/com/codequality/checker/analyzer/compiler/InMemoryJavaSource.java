
package com.codequality.checker.analyzer.compiler;

import javax.tools.SimpleJavaFileObject;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Objects;

final class InMemoryJavaSource extends SimpleJavaFileObject {

    private final String sourceCode;

    // Initialize the virtual Java source file.
    InMemoryJavaSource(String fileName, String sourceCode) {
        super(createUri(fileName), Kind.SOURCE);

        this.sourceCode = Objects.requireNonNull(
                sourceCode, "Source code cannot be null."
        );
    }

    // Return the submitted source code to the compiler.
    @Override
    public CharSequence getCharContent(boolean ignoreEncodingErrors) {
        return sourceCode;
    }

    // Create a safe virtual URI for the submitted filename.
    private static URI createUri(String fileName) {

        if (fileName == null
                || fileName.isBlank()
                || fileName.contains("/")
                || fileName.contains("\\")
                || !fileName.toLowerCase(Locale.ROOT).endsWith(".java")) {

            throw new IllegalArgumentException(
                "A valid Java base filename is required."
            );
        }

        // Normalize the extension for the Java compiler.
        String normalizedFileName =
                fileName.substring(0, fileName.length() - 5) + ".java";

        try {
            return new URI(
                    "string", null, "/" + normalizedFileName, null
            );
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException(
                "Invalid Java filename.", e
            );
        }
    }
}
