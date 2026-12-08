
package com.codequality.checker.analyzer.compiler;

import javax.tools.SimpleJavaFileObject;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.regex.Pattern;

final class InMemoryJavaSource extends SimpleJavaFileObject {

    // Match AnalysisRequest for callers that invoke the compiler directly.
    private static final Pattern JAVA_FILENAME = Pattern.compile("(?i)[^/\\\\\\p{Cntrl}]+\\.java");
    private final String sourceCode;

    // Initialize the virtual Java source file.
    InMemoryJavaSource(String fileName, String sourceCode) {
        super(createUri(fileName), Kind.SOURCE);

        if (sourceCode == null || sourceCode.isBlank() || sourceCode.length() > 200_000) {
            throw new IllegalArgumentException("Enter nonblank Java source of at most 200,000 characters.");
        }
        this.sourceCode = sourceCode;
    }

    // Return the submitted source code to the compiler.
    @Override
    public CharSequence getCharContent(boolean ignoreEncodingErrors) {
        return sourceCode;
    }

    // Create a safe virtual URI for the submitted filename.
    private static URI createUri(String fileName) {

        if (fileName == null || fileName.length() > 255 || !JAVA_FILENAME.matcher(fileName).matches()) {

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
