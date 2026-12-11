// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * On the device java.util.regex runs on ICU, which refuses a '}' that is not escaped and closes no
 * quantifier; the JVM of these tests takes it as a literal. A pattern like {@code \{(\w+)}} passes
 * every host test and stops the decoy set-up on the phone, so the regex literals are checked here.
 */
class IcuRegexTest {
    private static final Pattern REGEX_CALL =
            Pattern.compile("Pattern\\.compile\\(|\\.matches\\(|\\.split\\(|\\.replaceAll\\(|\\.replaceFirst\\(");
    private static final Pattern LITERAL = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"");

    @Test
    void noRegexLiteralHasABareClosingBrace() throws IOException {
        List<String> found = new ArrayList<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                List<String> lines = Files.readAllLines(file);
                for (int i = 0; i < lines.size(); i++) {
                    if (!REGEX_CALL.matcher(lines.get(i)).find()) {
                        continue;
                    }
                    Matcher m = LITERAL.matcher(lines.get(i));
                    while (m.find()) {
                        String regex = unescape(m.group(1));
                        if (bareClosingBrace(regex)) {
                            found.add(file + ":" + (i + 1) + " " + regex);
                        }
                    }
                }
            }
        }
        assertEquals(List.of(), found);
    }

    @Test
    void theCheckFindsWhatIcuRefuses() {
        // Measured on the emulator's ICU (2026-12-11): the first three refused, the rest compiled.
        assertTrue(bareClosingBrace("\\{([^{}]*)}"));
        assertTrue(bareClosingBrace("\\{q}"));
        assertTrue(bareClosingBrace("(?s).*\\{[a-z]+}.*"));
        assertTrue(!bareClosingBrace("\\{([^{}]*)\\}"));
        assertTrue(!bareClosingBrace("\\d(?:[ .]{0,2}\\d){5,}"));
        assertTrue(!bareClosingBrace("[{}<>]|&#?\\w+;"));
        assertTrue(!bareClosingBrace("(?<!\\p{L})\\p{L}{3,}"));
        assertTrue(!bareClosingBrace("\\[(?:photo|voice[^\\]]*)]"));
    }

    /** True when the pattern holds a '}' outside a class that no '{' of a quantifier or a \p{..} opened. */
    static boolean bareClosingBrace(String regex) {
        int classDepth = 0;
        for (int i = 0; i < regex.length(); i++) {
            char c = regex.charAt(i);
            if (c == '\\' && i + 1 < regex.length()) {
                char next = regex.charAt(++i);
                if ("pPxN".indexOf(next) >= 0 && i + 1 < regex.length() && regex.charAt(i + 1) == '{') {
                    i = Math.max(i, regex.indexOf('}', i));
                }
            } else if (c == '[') {
                classDepth++;
            } else if (c == ']' && classDepth > 0) {
                classDepth--;
            } else if (classDepth == 0 && c == '{') {
                int end = regex.indexOf('}', i);
                if (end < 0) {
                    return false;
                }
                i = end;
            } else if (classDepth == 0 && c == '}') {
                return true;
            }
        }
        return false;
    }

    private static String unescape(String literal) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < literal.length(); i++) {
            char c = literal.charAt(i);
            if (c != '\\' || i + 1 == literal.length()) {
                out.append(c);
                continue;
            }
            char next = literal.charAt(++i);
            switch (next) {
                case 'u' -> {
                    out.append((char) Integer.parseInt(literal.substring(i + 1, i + 5), 16));
                    i += 4;
                }
                case 'n' -> out.append('\n');
                case 't' -> out.append('\t');
                default -> out.append(next);
            }
        }
        return out.toString();
    }
}
