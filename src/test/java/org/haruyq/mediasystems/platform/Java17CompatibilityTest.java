package org.haruyq.mediasystems.platform;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Guards Java 17 source/API compatibility for Minecraft 1.20.1 targets by verifying every compiled class in main
 * against JDK 17 signatures in {@code $JAVA_HOME/lib/ct.sym}, and exercises {@link MsMath}, {@link MsLists}, and
 * {@link MsThreads}.
 */
class Java17CompatibilityTest {
    private static final Path PROJECT = Path.of(System.getProperty("api.project", "."));
    private static final Path MAIN_CLASSES = Path.of(System.getProperty("api.classes",
            PROJECT.resolve("build/classes/java/main").toString()));

    @Test
    void msMathMatchesJdkSemantics() {
        assertEquals(0, MsMath.clamp(-5L, 0, 10));
        assertEquals(10, MsMath.clamp(50L, 0, 10));
        assertEquals(7, MsMath.clamp(7, 0, 10));
        assertEquals(5L, MsMath.clamp(5L, 0L, 10L));
        assertEquals(1.0f, MsMath.clamp(2.5f, 0.0f, 1.0f));
        assertEquals(-1.0, MsMath.clamp(-3.0, -1.0, 1.0));
        assertThrows(IllegalArgumentException.class, () -> MsMath.clamp(0, 5, 2));
        assertThrows(IllegalArgumentException.class, () -> MsMath.clamp(0f, Float.NaN, 1f));

        assertEquals(0, MsMath.ceilDiv(0, 5));
        assertEquals(1, MsMath.ceilDiv(1, 5));
        assertEquals(1, MsMath.ceilDiv(5, 5));
        assertEquals(2, MsMath.ceilDiv(6, 5));
        assertEquals(-1, MsMath.ceilDiv(-6, 5));
        assertEquals(2L, MsMath.ceilDiv(6L, 5L));
    }

    @Test
    void msListsAccessAndMutation() {
        List<String> list = new ArrayList<>(List.of("a", "b", "c"));
        assertEquals("a", MsLists.first(list));
        assertEquals("c", MsLists.last(list));
        assertEquals("a", MsLists.removeFirst(list));
        assertEquals("c", MsLists.removeLast(list));
        assertEquals(List.of("b"), list);
        assertThrows(NoSuchElementException.class, () -> MsLists.first(List.of()));
        assertThrows(NoSuchElementException.class, () -> MsLists.last(List.of()));
    }

    @Test
    void msThreadsRunsVirtualAndDaemonWork() throws Exception {
        try (var scope = MsThreads.virtualScope()) {
            var fut = scope.submit(() -> 42);
            assertEquals(42, fut.get(5, TimeUnit.SECONDS));
        }
        Thread daemon = MsThreads.newDaemon("test-daemon", () -> {});
        assertTrue(daemon.isDaemon());
        assertEquals("test-daemon", daemon.getName());
    }

    @Test
    void mainBytecodeUsesOnlyJdk17StandardLibraryApis() throws Exception {
        Assumptions.assumeTrue(Runtime.version().feature() > 17,
                "Already running on JDK " + Runtime.version().feature() + "; javac enforces JDK 17 APIs directly");
        Path ctSym = Path.of(System.getProperty("java.home"), "lib", "ct.sym");
        Assumptions.assumeTrue(Files.isRegularFile(ctSym), "ct.sym not present in this JDK");
        Assumptions.assumeTrue(Files.isDirectory(MAIN_CLASSES), "main classes directory not present");

        Map<String, Sig> jdk17 = loadCtSym17(ctSym);
        assertFalse(jdk17.isEmpty(), "Expected JDK 17 signatures from ct.sym");

        Map<String, Set<String>> violations = new TreeMap<>();
        try (var stream = Files.walk(MAIN_CLASSES)) {
            for (Path file : stream.filter(p -> p.toString().endsWith(".class")).toList()) {
                checkClass(file, MAIN_CLASSES, jdk17, violations);
            }
        }
        assertTrue(violations.isEmpty(), () -> {
            StringBuilder sb = new StringBuilder("Found JDK 18+ API references incompatible with Java 17 (MC 1.20.1):\n");
            violations.forEach((api, classes) -> sb.append("  ").append(api).append(" -> ").append(classes).append('\n'));
            return sb.toString();
        });
    }

    private record Sig(String name, String superName, List<String> interfaces, Set<String> methods, Set<String> fields) {
    }

    private static Map<String, Sig> loadCtSym17(Path ctSym) throws IOException {
        Map<String, Sig> map = new HashMap<>();
        try (ZipFile zip = new ZipFile(ctSym.toFile())) {
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!name.endsWith(".sig")) continue;
                int slash = name.indexOf('/');
                if (slash < 0 || name.substring(0, slash).indexOf('H') < 0) continue; // 'H' == JDK 17
                try (InputStream in = zip.getInputStream(entry)) {
                    Sig sig = parseSig(in.readAllBytes());
                    map.put(sig.name(), sig);
                }
            }
        }
        return map;
    }

    private static boolean isJdkClass(String internal) {
        if (internal.startsWith("com/sun/jna/")) return false;
        return internal.startsWith("java/") || internal.startsWith("javax/")
                || internal.startsWith("com/sun/") || internal.startsWith("jdk/");
    }

    private static boolean hasMethod(Map<String, Sig> jdk17, String owner, String key, Set<String> visited) {
        if (owner == null || !visited.add(owner)) return false;
        Sig sig = jdk17.get(owner);
        if (sig == null) return false;
        if (sig.methods().contains(key)) return true;
        if ((owner.equals("java/lang/invoke/MethodHandle") || owner.equals("java/lang/invoke/VarHandle"))
                && sig.methods().stream().anyMatch(m -> m.startsWith(key.substring(0, key.indexOf(':') + 1)))) {
            return true;
        }
        if (hasMethod(jdk17, sig.superName(), key, visited)) return true;
        for (String itf : sig.interfaces()) {
            if (hasMethod(jdk17, itf, key, visited)) return true;
        }
        return false;
    }

    private static boolean hasField(Map<String, Sig> jdk17, String owner, String key, Set<String> visited) {
        if (owner == null || !visited.add(owner)) return false;
        Sig sig = jdk17.get(owner);
        if (sig == null) return false;
        if (sig.fields().contains(key)) return true;
        if (hasField(jdk17, sig.superName(), key, visited)) return true;
        for (String itf : sig.interfaces()) {
            if (hasField(jdk17, itf, key, visited)) return true;
        }
        return false;
    }

    private static void checkClass(Path file, Path root, Map<String, Sig> jdk17, Map<String, Set<String>> violations)
            throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes));
        if (in.readInt() != 0xCAFEBABE) return;
        in.readUnsignedShort();
        in.readUnsignedShort();
        int cpCount = in.readUnsignedShort();
        int[] tags = new int[cpCount];
        String[] utf8 = new String[cpCount];
        int[] idx1 = new int[cpCount];
        int[] idx2 = new int[cpCount];
        for (int i = 1; i < cpCount; i++) {
            int tag = in.readUnsignedByte();
            tags[i] = tag;
            switch (tag) {
                case 1 -> utf8[i] = in.readUTF();
                case 3, 4 -> in.readInt();
                case 5, 6 -> {
                    in.readLong();
                    i++;
                }
                case 7, 8, 16, 19, 20 -> idx1[i] = in.readUnsignedShort();
                case 9, 10, 11, 12, 17, 18 -> {
                    idx1[i] = in.readUnsignedShort();
                    idx2[i] = in.readUnsignedShort();
                }
                case 15 -> {
                    in.readUnsignedByte();
                    idx1[i] = in.readUnsignedShort();
                }
                default -> throw new IOException("Unknown constant pool tag " + tag);
            }
        }
        String rel = root.relativize(file).toString().replace('\\', '/').replace(".class", "");
        for (int i = 1; i < cpCount; i++) {
            int tag = tags[i];
            if (tag == 7) {
                String cls = utf8[idx1[i]];
                // MatchException is synthesized by javac 21 for exhaustive enum switch expressions (javac 17 emits IncompatibleClassChangeError).
                if (cls != null && !cls.startsWith("[") && !cls.equals("java/lang/MatchException")
                        && isJdkClass(cls) && !jdk17.containsKey(cls)) {
                    violations.computeIfAbsent("CLASS " + cls, k -> new TreeSet<>()).add(rel);
                }
            } else if (tag == 9 || tag == 10 || tag == 11) {
                String owner = utf8[idx1[idx1[i]]];
                if (owner == null || owner.startsWith("[") || owner.equals("java/lang/MatchException")
                        || !isJdkClass(owner)) continue;
                String member = utf8[idx1[idx2[i]]];
                String desc = utf8[idx2[idx2[i]]];
                if (!jdk17.containsKey(owner)) {
                    violations.computeIfAbsent("CLASS " + owner, k -> new TreeSet<>()).add(rel);
                    continue;
                }
                String key = member + ":" + desc;
                if (tag == 9) {
                    if (!hasField(jdk17, owner, key, new HashSet<>())) {
                        violations.computeIfAbsent("FIELD " + owner + "." + member + ":" + desc, k -> new TreeSet<>()).add(rel);
                    }
                } else if (!hasMethod(jdk17, owner, key, new HashSet<>())) {
                    violations.computeIfAbsent("METHOD " + owner + "." + member + desc, k -> new TreeSet<>()).add(rel);
                }
            }
        }
    }

    private static Sig parseSig(byte[] bytes) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes));
        in.readInt();
        in.readUnsignedShort();
        in.readUnsignedShort();
        int cpCount = in.readUnsignedShort();
        String[] utf8 = new String[cpCount];
        int[] idx1 = new int[cpCount];
        for (int i = 1; i < cpCount; i++) {
            int tag = in.readUnsignedByte();
            switch (tag) {
                case 1 -> utf8[i] = in.readUTF();
                case 3, 4 -> in.readInt();
                case 5, 6 -> {
                    in.readLong();
                    i++;
                }
                case 7, 8, 16, 19, 20 -> idx1[i] = in.readUnsignedShort();
                case 9, 10, 11, 12, 17, 18 -> {
                    in.readUnsignedShort();
                    in.readUnsignedShort();
                }
                case 15 -> {
                    in.readUnsignedByte();
                    idx1[i] = in.readUnsignedShort();
                }
                default -> throw new IOException("Unknown constant pool tag " + tag);
            }
        }
        in.readUnsignedShort();
        String thisName = utf8[idx1[in.readUnsignedShort()]];
        int sup = in.readUnsignedShort();
        String superName = sup == 0 ? null : utf8[idx1[sup]];
        int itfCount = in.readUnsignedShort();
        List<String> itfs = new ArrayList<>(itfCount);
        for (int i = 0; i < itfCount; i++) itfs.add(utf8[idx1[in.readUnsignedShort()]]);

        Set<String> fields = new HashSet<>();
        int fCount = in.readUnsignedShort();
        for (int i = 0; i < fCount; i++) {
            in.readUnsignedShort();
            fields.add(utf8[in.readUnsignedShort()] + ":" + utf8[in.readUnsignedShort()]);
            skipAttrs(in);
        }
        Set<String> methods = new HashSet<>();
        int mCount = in.readUnsignedShort();
        for (int i = 0; i < mCount; i++) {
            in.readUnsignedShort();
            methods.add(utf8[in.readUnsignedShort()] + ":" + utf8[in.readUnsignedShort()]);
            skipAttrs(in);
        }
        return new Sig(thisName, superName, itfs, methods, fields);
    }

    private static void skipAttrs(DataInputStream in) throws IOException {
        int count = in.readUnsignedShort();
        for (int i = 0; i < count; i++) {
            in.readUnsignedShort();
            in.skipNBytes(in.readInt());
        }
    }
}
