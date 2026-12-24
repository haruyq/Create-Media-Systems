package org.haruyq.mediasystems.platform;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Enforces that all loader-specific {@code net.neoforged.*} references stay strictly inside
 * {@code org.haruyq.mediasystems.platform.neoforge} and the thin NeoForge mod entrypoints under
 * {@code org.haruyq.mediasystems.mod}.
 */
class PlatformIsolationTest {
    private static final Path PROJECT = Path.of(System.getProperty("api.project", "."));
    private static final Pattern NEOFORGE_REF = Pattern.compile("\\bnet\\.neoforged\\.");

    @Test
    void noNeoForgeReferencesLeakOutsidePlatformAndModEntrypoints() throws IOException {
        Path root = PROJECT.resolve("src/main/java");
        assertTrue(Files.isDirectory(root), "Expected main Java source root at " + root.toAbsolutePath());

        List<String> violations = new ArrayList<>();
        int scanned = 0;
        try (Stream<Path> walk = Files.walk(root)) {
            List<Path> files = walk.filter(p -> p.toString().endsWith(".java")).sorted().toList();
            for (Path file : files) {
                String rel = root.relativize(file).toString().replace('\\', '/');
                if (rel.startsWith("org/haruyq/mediasystems/platform/neoforge/")
                        || rel.startsWith("org/haruyq/mediasystems/mod/")) {
                    continue;
                }
                scanned++;
                List<String> lines = Files.readAllLines(file);
                boolean inBlockComment = false;
                for (int i = 0; i < lines.size(); i++) {
                    String line = stripComments(lines.get(i), inBlockComment);
                    inBlockComment = nextBlockCommentState(lines.get(i), inBlockComment);
                    if (NEOFORGE_REF.matcher(line).find()) {
                        violations.add(rel + ":" + (i + 1) + ": " + lines.get(i).trim());
                    }
                }
            }
        }
        assertTrue(scanned >= 500, "Expected to scan >= 500 common Java files, scanned " + scanned);
        assertTrue(violations.isEmpty(),
                "Found net.neoforged.* references outside platform/neoforge and mod:\n" + String.join("\n", violations));
    }

    private static String stripComments(String line, boolean inBlockComment) {
        StringBuilder out = new StringBuilder(line.length());
        int i = 0;
        boolean block = inBlockComment;
        while (i < line.length()) {
            if (block) {
                int end = line.indexOf("*/", i);
                if (end < 0) {
                    return out.toString();
                }
                block = false;
                i = end + 2;
            } else if (i + 1 < line.length() && line.charAt(i) == '/' && line.charAt(i + 1) == '/') {
                return out.toString();
            } else if (i + 1 < line.length() && line.charAt(i) == '/' && line.charAt(i + 1) == '*') {
                block = true;
                i += 2;
            } else {
                out.append(line.charAt(i));
                i++;
            }
        }
        return out.toString();
    }

    private static boolean nextBlockCommentState(String line, boolean inBlockComment) {
        int i = 0;
        boolean block = inBlockComment;
        while (i < line.length()) {
            if (block) {
                int end = line.indexOf("*/", i);
                if (end < 0) {
                    return true;
                }
                block = false;
                i = end + 2;
            } else if (i + 1 < line.length() && line.charAt(i) == '/' && line.charAt(i + 1) == '/') {
                return false;
            } else if (i + 1 < line.length() && line.charAt(i) == '/' && line.charAt(i + 1) == '*') {
                block = true;
                i += 2;
            } else {
                i++;
            }
        }
        return block;
    }
}
