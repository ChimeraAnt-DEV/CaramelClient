package org.chimeramc.client.core.mods;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Pins the JNI parity rule with hand-written inputs, then runs it against the real repository.
 *
 * <p>The second half is the CI check the spec asks for: it walks every Java/Kotlin source for a
 * {@code native} (Java) or {@code external fun} (Kotlin, honouring {@code @JvmName}) declaration and
 * every sweetloader C++ source for a {@code Java_...} export, mangles both sides, and fails if they
 * disagree in either direction. It has already caught real mismatches in this repository's history
 * (a class moved to a different package while its export kept the old one).
 *
 * <p>Classes whose native implementation lives in a prebuilt library with no source here (the
 * {@code libmtbinloader2.so} bindings) are excluded from the Java side, because there is no C++
 * source to compare against. That exclusion is deliberately narrow and explicit.
 */
public class JniBindingParityTest {

    // --- The pure rule -----------------------------------------------------------------------

    @Test
    public void aDeclarationManglesToItsJniSymbol() {
        assertEquals("Java_org_chimeramc_client_preloader_PreloaderInput_nativeOnTouch",
                JniBindingParity.jniSymbol("org.chimeramc.client.preloader", "PreloaderInput",
                        "nativeOnTouch"));
    }

    @Test
    public void overloadsAreComparedOnTheirBaseName() {
        assertEquals("Java_a_b_C_d", JniBindingParity.baseSymbol("Java_a_b_C_d__Ljava_lang_String_2"));
        assertEquals("Java_a_b_C_d", JniBindingParity.baseSymbol("Java_a_b_C_d"));
    }

    @Test
    public void aDeclaredNativeWithNoExportIsAProblem() {
        List<JniBindingParity.Problem> problems = JniBindingParity.compare(
                Collections.singletonList("Java_a_b_C_missing"),
                Collections.singletonList("Java_a_b_C_present"),
                Collections.emptySet());
        assertEquals(2, problems.size());
        assertTrue(problems.stream().anyMatch(p -> p.kind.equals("missing-export")
                && p.symbol.equals("Java_a_b_C_missing")));
        assertTrue(problems.stream().anyMatch(p -> p.kind.equals("stale-export")
                && p.symbol.equals("Java_a_b_C_present")));
    }

    @Test
    public void matchingSidesHaveNoProblems() {
        List<String> same = Arrays.asList("Java_a_b_C_x", "Java_a_b_C_y");
        assertTrue(JniBindingParity.compare(same, same, Collections.emptySet()).isEmpty());
    }

    @Test
    public void theAllowlistExcludesPrebuiltOnlyDeclarations() {
        Set<String> allow = new HashSet<>(Collections.singletonList("Java_a_b_Prebuilt_nativeInit"));
        List<JniBindingParity.Problem> problems = JniBindingParity.compare(
                Collections.singletonList("Java_a_b_Prebuilt_nativeInit"),
                Collections.emptyList(), allow);
        assertTrue("an allow-listed declaration needs no export", problems.isEmpty());
    }

    // --- The repository scan (the CI check) --------------------------------------------------

    /**
     * Classes whose {@code native} methods are implemented by a prebuilt library, not by the
     * sweetloader source. Listed by FQN; excluded from the Java side of the comparison only.
     */
    private static final Set<String> PREBUILT_BOUND_CLASSES = new HashSet<>(Arrays.asList(
            "io.bambosan.mbloader.launcherUtils.LibBindings",
            // Implemented by the Rust `libcaramel_packguard.so`, not by the sweetloader C++ tree.
            "org.chimeramc.client.core.packguard.PackGuardNative"));

    /**
     * SweetLoader exports with no Java declaration. Empty: the last such export was removed from the
     * sweetloader together with the Java class that declared it, so the parity check now runs with no
     * C++ exemption at all.
     */
    private static final Set<String> PENDING_PRELOADER_REMOVALS = Collections.emptySet();

    @Test
    public void everyNativeDeclarationHasAMatchingExportAndViceVersa() throws IOException {
        Path repo = findRepoRoot();
        Set<String> javaSymbols = scanJavaDeclarations(repo);
        Set<String> cppSymbols = scanCppExports(repo);

        // Sanity: the scan must have found the surface, or a broken scan would pass vacuously.
        assertTrue("scan found too few Java native declarations: " + javaSymbols.size(),
                javaSymbols.size() > 60);
        assertTrue("scan found too few C++ exports: " + cppSymbols.size(), cppSymbols.size() > 50);

        List<JniBindingParity.Problem> problems =
                JniBindingParity.compare(javaSymbols, cppSymbols, Collections.emptySet(),
                        PENDING_PRELOADER_REMOVALS);
        assertTrue("JNI binding parity failed:\n" + join(problems), problems.isEmpty());
    }

    /**
     * The JNI entry-point table must list every owner class the sweetloader exports for.
     *
     * <p>The table is prose, so nothing else keeps it in step with the code: a new {@code Java_…}
     * export whose owner class is missing from the table would leave the documentation wrong while
     * every other check stayed green. This reads the real table and compares the owner classes it
     * names against the classes the C++ exports encode.
     */
    @Test
    public void theJniTableListsEveryExportOwner() throws IOException {
        Path repo = findRepoRoot();
        Path table = repo.resolve("docs/sweetloader-jni-entry-points.md");
        assertTrue("the JNI table is missing: " + table, Files.isRegularFile(table));

        Set<String> ownersInCode = new TreeSet<>();
        for (String symbol : scanCppExports(repo)) {
            String owner = ownerClassOf(symbol);
            if (owner != null) ownersInCode.add(owner);
        }
        assertFalse("the scan found no owner classes", ownersInCode.isEmpty());

        String text = new String(Files.readAllBytes(table), StandardCharsets.UTF_8);
        Set<String> missing = new TreeSet<>();
        for (String owner : ownersInCode) {
            if (!text.contains(owner)) missing.add(owner);
        }
        assertTrue("the JNI table does not name these owner classes: " + missing, missing.isEmpty());
    }

    /**
     * The owner FQN a mangled symbol encodes, or null when it does not carry a recognisable
     * {@code native} method suffix (a helper export).
     */
    private static String ownerClassOf(String symbol) {
        String body = symbol.startsWith("Java_") ? symbol.substring("Java_".length()) : symbol;
        // An overload suffix starts at the first "__" (a single "_" between name parts becomes "_1"
        // in the mangled form, so "__" is unambiguous).
        int overload = body.indexOf("__");
        if (overload >= 0) body = body.substring(0, overload);
        int nativeIdx = body.indexOf("_native");
        if (nativeIdx < 0) return null;
        String cls = body.substring(0, nativeIdx);
        if (cls.isEmpty()) return null;
        // `cls` already carries the full package path with `_` separators (the mangled symbol
        // starts `Java_org_chimeramc_client_...`), so it is dotted, not prefixed.
        return cls.replace('_', '.');
    }

    @Test
    public void theCppAllowlistHidesOnlyItsOwnExports() {
        Set<String> cppAllow = new HashSet<>(Collections.singletonList("Java_a_b_C_dead"));
        List<JniBindingParity.Problem> problems = JniBindingParity.compare(
                Collections.singletonList("Java_a_b_C_live"),
                Arrays.asList("Java_a_b_C_dead", "Java_a_b_C_live", "Java_a_b_C_other"),
                Collections.emptySet(), cppAllow);
        assertEquals("only the allow-listed export is skipped", 1, problems.size());
        assertEquals("stale-export", problems.get(0).kind);
        assertEquals("Java_a_b_C_other", problems.get(0).symbol);
    }

    @Test
    public void thePrebuiltBoundClassesAreNotAlsoExportedByTheSweetLoader() throws IOException {
        // A class is either prebuilt-bound or sweetloader-implemented, never both: if a prebuilt-bound
        // class ever gained a sweetloader export, the scan exclusion would hide a real drift.
        Set<String> cppSymbols = scanCppExports(findRepoRoot());
        for (String cls : PREBUILT_BOUND_CLASSES) {
            String prefix = "Java_" + cls.replace('.', '_') + "_";
            assertFalse("prebuilt-bound class is exported by the sweetloader: " + cls,
                    cppSymbols.stream().anyMatch(s -> s.startsWith(prefix)));
        }
    }

    private static String join(List<JniBindingParity.Problem> problems) {
        StringBuilder b = new StringBuilder();
        for (JniBindingParity.Problem p : problems) b.append("  ").append(p).append('\n');
        return b.toString();
    }

    private static final Pattern PACKAGE = Pattern.compile("^\\s*package\\s+([\\w.]+)", Pattern.MULTILINE);
    // Anchored to a real declaration line: a comment/JavaDoc line (starting with * or //) is never a
    // type, so prose like "the host class was moved" cannot be mistaken for the class's own name.
    private static final Pattern CLASS = Pattern.compile(
            "^(?!\\s*[*/])\\s*(?:(?:public|private|protected|internal|final|open|abstract|data|sealed"
                    + "|annotation|value|inline)\\s+)*(?:class|object|interface|enum\\s+class|enum)\\s+(\\w+)",
            Pattern.MULTILINE);
    private static final Pattern JAVA_NATIVE = Pattern.compile(
            "^\\s*(?:public|private|protected|static|final|\\s)*\\bnative\\b[^;{]*?\\b(\\w+)\\s*\\(",
            Pattern.MULTILINE);
    private static final Pattern KOTLIN_EXTERNAL = Pattern.compile(
            "^\\s*(?:public|private|internal|protected|\\s)*(?:external\\s+fun|fun\\s+external)\\s+(\\w+)",
            Pattern.MULTILINE);
    private static final Pattern JVM_NAME = Pattern.compile("@JvmName\\(\"([\\w$]+)\"\\)");
    private static final Pattern CPP_EXPORT = Pattern.compile("Java_[A-Za-z0-9_]+");

    private static Set<String> scanJavaDeclarations(Path repo) throws IOException {
        Set<String> symbols = new TreeSet<>();
        Path javaRoot = repo.resolve("app/src/main/java");
        try (Stream<Path> stream = Files.walk(javaRoot)) {
            for (Path file : (Iterable<Path>) stream
                    .filter(p -> p.toString().endsWith(".java") || p.toString().endsWith(".kt"))
                    ::iterator) {
                boolean kotlin = file.toString().endsWith(".kt");
                String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
                Matcher pkgM = PACKAGE.matcher(text);
                Matcher clsM = CLASS.matcher(text);
                if (!pkgM.find() || !clsM.find()) continue;
                String pkg = pkgM.group(1);
                String cls = clsM.group(1);
                if (PREBUILT_BOUND_CLASSES.contains(pkg + "." + cls)) continue;

                if (!kotlin) {
                    Matcher m = JAVA_NATIVE.matcher(text);
                    while (m.find()) {
                        symbols.add(JniBindingParity.jniSymbol(pkg, cls, m.group(1)));
                    }
                } else {
                    Matcher m = KOTLIN_EXTERNAL.matcher(text);
                    while (m.find()) {
                        // A Kotlin external fun may carry @JvmName, in which case the mangled name is
                        // the @JvmName value, not the fun name. Look back to the fun's start for the
                        // nearest preceding @JvmName.
                        String name = m.group(1);
                        int lineStart = text.lastIndexOf('\n', m.start()) + 1;
                        int lookback = Math.max(0, lineStart - 200);
                        Matcher jvm = JVM_NAME.matcher(text.substring(lookback, m.start()));
                        String jvmName = null;
                        while (jvm.find()) jvmName = jvm.group(1);
                        symbols.add(JniBindingParity.jniSymbol(pkg, cls, jvmName != null ? jvmName : name));
                    }
                }
            }
        }
        return symbols;
    }

    private static Set<String> scanCppExports(Path repo) throws IOException {
        Set<String> symbols = new TreeSet<>();
        // The native roots: the upstream sweetloader submodule, the RustyLoader fork that ships
        // beside it, and the launcher-owned Rusty mode crate. A symbol may be exported by either
        // loader; the union is the surface the Java side can bind to.
        for (Path root : Arrays.asList(repo.resolve("app/src/main/cpp/sweetloader"),
                repo.resolve("app/src/main/cpp/rustyloader"),
                repo.resolve("app/src/main/rust"))) {
            if (!Files.isDirectory(root)) continue;
            try (Stream<Path> stream = Files.walk(root)) {
                for (Path file : (Iterable<Path>) stream
                        .filter(p -> {
                            String s = p.toString();
                            return s.endsWith(".cpp") || s.endsWith(".cc")
                                    || s.endsWith(".h") || s.endsWith(".hpp")
                                    // The .universe/.singularity loader is a Rust cdylib now; its
                                    // JNI exports (`#[no_mangle] … fn Java_…`) are part of the same
                                    // surface and must be compared against the Java declarations.
                                    || s.endsWith(".rs");
                        })
                        ::iterator) {
                    String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
                    Matcher m = CPP_EXPORT.matcher(text);
                    while (m.find()) {
                        symbols.add(JniBindingParity.baseSymbol(m.group()));
                    }
                }
            }
        }
        return symbols;
    }

    /** Walks up from the working directory to the repo root (the dir holding settings.gradle). */
    private static Path findRepoRoot() {
        Path dir = Paths.get("").toAbsolutePath();
        for (int i = 0; i < 6 && dir != null; i++) {
            if (Files.exists(dir.resolve("settings.gradle"))
                    && (Files.isDirectory(dir.resolve("app/src/main/cpp/sweetloader"))
                        || Files.isDirectory(dir.resolve("app/src/main/cpp/rustyloader")))) {
                return dir;
            }
            dir = dir.getParent();
        }
        throw new IllegalStateException("repo root not found from " + Paths.get("").toAbsolutePath());
    }
}
