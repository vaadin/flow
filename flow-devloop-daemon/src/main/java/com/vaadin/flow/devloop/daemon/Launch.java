/*
 * Copyright 2000-2026 Vaadin Ltd.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */
package com.vaadin.flow.devloop.daemon;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Composes the app JVM command line, resolves the classpath through Maven, and
 * puts HotswapAgent on it - provisioning one through {@link HotswapAgentJar} if
 * the build has not already, so the user never has to.
 * <p>
 * Phase 0.5 established that getting the flag set right matters as much as
 * having the jar: without the JPMS opens, HotswapAgent's core helper fails on
 * every redefine and its plugins degrade silently. Nine flags have to be right
 * and one wrong one fails quietly, which is exactly why the daemon composes
 * them rather than a human.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 */
final class Launch {

    static final boolean WINDOWS = System.getProperty("os.name", "")
            .toLowerCase(Locale.ROOT).startsWith("windows");

    /**
     * HotswapAgent plugins the loop will not have running; see
     * {@link #jvmFlags} for what each of them would do. Each entry is the
     * {@code name} of the plugin's {@code @Plugin} annotation, which is not
     * always the short one: Jackson's is {@code JacksonPlugin}.
     */
    static final String DISABLED_HOTSWAP_PLUGINS = "Vaadin,Spring,SpringBoot,Jetty,JacksonPlugin";

    /** Maven's epilogue, which says nothing about why a build failed. */
    static final Pattern BOILERPLATE = Pattern
            .compile("^(To see the full stack trace|Re-run Maven|"
                    + "For more information about the errors|"
                    + "After correcting the problems|\\[Help \\d+\\]|mvn <args>)");

    /**
     * The {@code -> [Help 1]} tail Maven hangs on an error line, which is
     * decoration rather than part of the message.
     * <p>
     * Possessive throughout: nothing here has to backtrack, and without that a
     * long run of whitespace makes the scan quadratic.
     */
    static final Pattern HELP_TAIL = Pattern
            .compile("\\s*+->\\s*+\\[Help \\d++\\]$");

    /**
     * The daemon property carrying the developer's own flags for the app JVM;
     * see {@link #readConfiguredJvmFlags()}.
     */
    static final String JVM_ARGS_PROPERTY = "vaadin.dev.jvmArgs";

    /** What separates the flags in {@value #JVM_ARGS_PROPERTY}. */
    private static final Pattern JVM_ARGS_SEPARATOR = Pattern
            .compile("[\\s|]+");

    /**
     * The packages opened to HotswapAgent and its plugins.
     * {@code jdk.internal.loader} is for its ProxyPlugin, which clears the
     * JDK's proxy class cache after an interface is redefined. A plain apply
     * restarts the application when a proxied interface changes shape anyway,
     * but {@code apply --no-restart} keeps the redefine: without this open the
     * plugin fails, the stale proxy class stays, and calling a method added to
     * the interface - for example through an {@code executeJs(Class)} proxy -
     * throws {@code AbstractMethodError}. A later apply then sees no structural
     * change left to escalate, so the error stays until a manual restart.
     * <p>
     * The list includes every package the Vaadin IntelliJ and VS Code plugins
     * open when they launch an application with HotswapAgent, so that the same
     * code runs under the dev loop the way it runs from the IDE.
     * {@code sun.nio.ch}, {@code sun.security.action} and the
     * {@code com.sun.beans} packages are here only for that parity: no dev-loop
     * failure has been traced to their absence.
     */
    private static final List<String> ADD_OPENS = List.of("java.base/java.lang",
            "java.base/java.lang.reflect", "java.base/java.io",
            "java.base/java.util", "java.base/jdk.internal.loader",
            "java.base/sun.nio.ch", "java.base/sun.security.action",
            "java.desktop/java.beans", "java.desktop/com.sun.beans",
            "java.desktop/com.sun.beans.introspect",
            "java.desktop/com.sun.beans.util");

    /**
     * Where each module is told to write its classpath, <em>relative</em> on
     * purpose: Maven aligns a relative {@code File} plugin parameter to the
     * executing project's own basedir, so one reactor invocation leaves every
     * module its own file instead of all of them overwriting one. An absolute
     * path made that a race the application module only won by sorting last.
     */
    private static final String CLASSPATH_FILE = "target/devloop/cp.txt";

    /**
     * Re-read whenever a pom changes: a pom edit can add or remove a module,
     * and the aggregation graph is what the cache stamp is computed from - so a
     * module that did not exist when the daemon started would otherwise never
     * be watched.
     */
    private volatile Reactor reactor;

    private final Path root;
    private final Log log;

    /**
     * The last successful resolution, so a Maven failure degrades instead of
     * breaking.
     */
    private volatile Project project;

    /** See {@link #requestJvmFlags}. */
    private final AtomicReference<List<String>> requestedJvmFlags = new AtomicReference<>(
            List.of());

    /**
     * Why the last resolution failed, when it failed and there was no earlier
     * answer to fall back on. Kept rather than thrown so {@code status} can
     * report it, and so an {@code apply} says "classpath: ..." instead of
     * handing javac a classpath of one directory and printing a hundred
     * consequences.
     */
    private volatile String resolutionError;

    /**
     * Whether the classpath in hand is the synthetic app-only fallback, as
     * opposed to a real resolution that has merely gone stale. Launching
     * against the former cannot work; launching against the latter is a
     * judgement call the developer should be told about, not refused.
     */
    private volatile boolean classpathUnusable;

    /**
     * The classpath the running app was actually launched with.
     * <p>
     * A JVM's class path is fixed for its lifetime, so this is the only way to
     * answer "is the running app still the app the poms describe?". Editing a
     * pom changes what the build resolves and nothing about the process already
     * running - and since a pom edit touches no {@code .java} file, the source
     * scan finds nothing and the apply used to report "no changes" over an app
     * running a classpath that no longer exists on paper.
     */
    private volatile String launchedClasspath;

    /** How many times Maven has actually been run, so a caller can tell. */
    private final AtomicLong resolutions = new AtomicLong();

    /**
     * How this project's application is started; see {@link AppRuntime}.
     * <p>
     * Decided once per reactor rather than once per daemon. The poms are what
     * decide it - the packaging, and which server plugin the application module
     * declares - so a pom edit can move the answer: to another EE level, to
     * another plugin version, or to no server plugin at all. Holding the
     * decision and the reactor it was made from in one reference is what makes
     * {@link #rereadReactor} enough to un-decide it, with no second place to
     * remember.
     */
    private final AtomicReference<Decided> runtime = new AtomicReference<>();

    /** Which poms moved the last time the stamp was rewritten, app-relative. */
    private volatile List<String> changedPoms = List.of();

    /**
     * Held by whatever writes to the loop's {@code target/classes}: an apply's
     * compile and class removal, and the Maven runs a launch or a resolve
     * makes. A restart is not serialized with an apply, so without it the two
     * can write the same class files at once. Fair, so they run in arrival
     * order.
     */
    private final ReentrantLock compileLock = new ReentrantLock(true);

    /** The JVM chosen for the application; see {@link #appJvm()}. */
    private volatile Jvm.Jdk appJvm;

    Launch(Reactor reactor, Log log) {
        this.reactor = reactor;
        this.root = reactor.app().dir();
        this.log = log;
    }

    /**
     * The resolved shape of the build: which modules are in the edit loop, what
     * the app runs with, and what each module compiles against.
     * <p>
     * Per-module compile classpaths rather than one shared one, because sharing
     * the application's would let a library module compile against a type only
     * the application declares - javac would pass and Maven could never build
     * it - and would hide a module cycle behind a green apply.
     */
    record Project(List<Reactor.Module> modules, String appClasspath,
            Map<String, String> compileClasspath, OptionalInt release) {

        String compileClasspath(Reactor.Module module) {
            return compileClasspath.getOrDefault(module.artifactId(),
                    appClasspath);
        }

        Reactor.Module app() {
            return modules.get(0);
        }
    }

    /**
     * Where the daemon keeps its per-app runtime artifacts: the classpath cache
     * and the app log. Under the module's own {@code target/} so a clean wipes
     * them and nothing lands in a source tree.
     */
    static Path workDir(Path appModule) {
        return appModule.resolve("target").resolve("devloop");
    }

    /**
     * The agent jar to load into the app JVM, which is this daemon's own jar.
     * <p>
     * The jar carries {@code Premain-Class} alongside {@code Main-Class}, so
     * there is one artifact to resolve rather than two to keep in step - and
     * nothing for the CLI to compile on demand. Only
     * {@link com.vaadin.flow.devloop.agent.DevLoopAgent} loads in the
     * application JVM; the daemon's own classes are never touched there.
     * <p>
     * {@code vaadin.dev.agentJar} overrides it, which is how a daemon running
     * from an exploded build directory - where there is no jar to point at -
     * still gets an agent.
     */
    Optional<Path> agentJar() {
        String configured = System.getProperty("vaadin.dev.agentJar");
        if (configured != null && !configured.isBlank()) {
            return Optional.of(Path.of(configured));
        }
        try {
            java.security.CodeSource source = Launch.class.getProtectionDomain()
                    .getCodeSource();
            java.net.URL location = source == null ? null
                    : source.getLocation();
            if (location != null) {
                Path own = Path.of(location.toURI());
                if (own.getFileName() != null
                        && own.getFileName().toString().endsWith(".jar")) {
                    return Optional.of(own);
                }
                log.line("the daemon is running from " + own
                        + " rather than from a jar, so it cannot also be the "
                        + "javaagent; pass -Dvaadin.dev.agentJar=<jar> to supply one");
            }
        } catch (java.net.URISyntaxException | RuntimeException e) {
            log.line("could not locate the daemon's own jar: " + e);
        }
        return Optional.empty();
    }

    /**
     * Ensures the HotswapAgent jar is present, downloading it once per machine
     * if it is not; see {@link HotswapAgentJar}.
     */
    Path ensureHotswapAgent() throws IOException {
        return HotswapAgentJar.provision(log::line);
    }

    /**
     * The JVM the application runs on, chosen once against what the project
     * needs; see {@link Jvm}.
     * <p>
     * Decided once and kept: the set of installed JDKs does not change while a
     * daemon is up, and re-deciding would repeat the decision line on every
     * restart.
     */
    Jvm.Jdk appJvm() {
        Jvm.Jdk current = appJvm;
        if (current == null) {
            current = Jvm.select(Jvm.required(reactor), log);
            appJvm = current;
        }
        return current;
    }

    /**
     * What javac compiles to, so a class the daemon writes is one the
     * application's JVM can load.
     * <p>
     * The project's own release when a pom declares one - compiling a 17-target
     * project at 21 would let code through the dev loop that Maven then rejects
     * - and otherwise the level of the JVM the app will run on, which is the
     * constraint that actually has to hold.
     */
    private OptionalInt compileRelease() {
        int release = Jvm.required(reactor).map(Jvm.Requirement::feature)
                .orElseGet(() -> appJvm().feature());
        if (release <= 0) {
            return OptionalInt.empty();
        }
        int daemon = Runtime.version().feature();
        if (release > daemon) {
            // javac cannot target a release newer than itself, and the JVM
            // the daemon happens to run on is not the one chosen for the app.
            log.line("WARNING: the project targets Java " + release
                    + " but the daemon runs on Java " + daemon
                    + "; compiling without --release");
            return OptionalInt.empty();
        }
        return OptionalInt.of(release);
    }

    /**
     * The resolved build, from the cache when every pom in the reactor is older
     * than the stamp, and from Maven when one is not.
     * <p>
     * Never fatal. A Maven failure keeps the last good answer, or falls back to
     * the application module alone, and says so - a project the daemon cannot
     * resolve is still a project it can report on, and {@code status} must
     * never pay for a build.
     */
    Project project() {
        return project(text -> {
        });
    }

    /**
     * As {@link #project()}, with resolution progress copied to a caller's log.
     * <p>
     * Running Maven costs seconds, and an {@code apply} that spends them in
     * silence looks wedged - and then reports "no changes", which reads as
     * though it never noticed the pom at all.
     */
    Project project(Log progress) {
        Log tee = text -> {
            log.line(text);
            progress.line(text);
        };
        Project current = project;
        if (current != null && stampIsCurrent()) {
            return current;
        }
        try {
            if (!stampIsCurrent()) {
                // Before Maven, not after: a pom edit may have added or removed
                // a
                // module, and re-reading here is what puts a newly added pom
                // into
                // the stamp - otherwise it would never be watched at all.
                rereadReactor(tee);
                // Its compile writes target/classes, as an apply's does.
                compileLock.lock();
                try {
                    runMaven(tee);
                } finally {
                    compileLock.unlock();
                }
                writeStamp();
                resolutions.incrementAndGet();
            }
            Project resolved = read();
            project = resolved;
            resolutionError = null;
            classpathUnusable = false;
            return resolved;
        } catch (IOException e) {
            tee.line("classpath resolution failed: " + e.getMessage());
            // Recorded either way. Keeping the last good classpath is what lets
            // status keep answering, but it must not let an apply claim
            // success: a
            // project that cannot resolve is not a project with no changes.
            resolutionError = e.getMessage();
            if (current != null) {
                tee.line("keeping the last classpath that resolved");
                return current;
            }
            classpathUnusable = true;
            Project fallback = new Project(List.of(reactor.app()),
                    reactor.app().classesDir().toString(), Map.of(),
                    compileRelease());
            project = fallback;
            return fallback;
        }
    }

    /**
     * The resolved project if a sound one is already in hand, and never a
     * resolution.
     * <p>
     * For callers on a path that must not block: {@link #project()} runs Maven
     * when the stamp has moved, which is seconds, and the registration
     * connection is being answered on the thread that would wait for it.
     * <p>
     * The fallback does not count. A resolution that wrote a current stamp and
     * then failed to be read back leaves the application module alone standing
     * in for the project, and a caller that builds on that builds on the wrong
     * module set - which the next apply then reports as "module set changed"
     * with no pom edit behind it. Such a caller is better off waiting for the
     * apply that can resolve properly.
     *
     * @return the current project, or empty if resolving - or resolving again -
     *         is what it would take to have a sound one
     */
    Optional<Project> projectIfResolved() {
        Project current = project;
        return current != null && !classpathUnusable && stampIsCurrent()
                ? Optional.of(current)
                : Optional.empty();
    }

    /** See {@link #compileLock}. */
    ReentrantLock compileLock() {
        return compileLock;
    }

    /**
     * The daemon's own sink, for a caller that has nobody else to report to.
     * <p>
     * Work triggered by an application registering has no client waiting on it,
     * and what it has to say belongs in {@code daemon.log} rather than nowhere.
     */
    Log log() {
        return log;
    }

    /**
     * Set when {@link #project()} last had to fall back; empty when it is
     * sound.
     */
    Optional<String> resolutionError() {
        return Optional.ofNullable(resolutionError);
    }

    /**
     * How the build's classpath now differs from the one the running app was
     * launched with, in words; empty when they still agree or when nothing has
     * been launched.
     * <p>
     * This is the observable consequence of a pom edit. Names what moved rather
     * than only that something did, because "restarting" without a reason is
     * indistinguishable from the daemon deciding to restart on a whim.
     */
    Optional<String> classpathDrift() {
        String launched = launchedClasspath;
        if (launched == null) {
            return Optional.empty();
        }
        String current = project().appClasspath();
        Set<String> before = new LinkedHashSet<>(split(launched));
        Set<String> after = new LinkedHashSet<>(split(current));
        if (before.equals(after)) {
            // Membership, not order. Maven reorders a classpath for edits that
            // change nothing about what is on it, and restarting an app to hand
            // it the same jars in a different sequence is noise - the developer
            // cannot tell it from the daemon restarting on a whim.
            return Optional.empty();
        }
        List<String> added = after.stream().filter(e -> !before.contains(e))
                .map(Launch::entryName).toList();
        List<String> removed = before.stream().filter(e -> !after.contains(e))
                .map(Launch::entryName).toList();
        List<String> parts = new ArrayList<>();
        if (!added.isEmpty()) {
            parts.add("added " + summarise(added));
        }
        if (!removed.isEmpty()) {
            parts.add("removed " + summarise(removed));
        }
        return Optional.of(String.join(", ", parts));
    }

    /**
     * A classpath reduced to what is on it, so two resolutions that differ only
     * in order compare equal. Used wherever the question is "is this still the
     * same classpath?" rather than "in what order will it be searched?".
     */
    static String membership(String classpath) {
        return String.join(File.pathSeparator,
                split(classpath).stream().distinct().sorted().toList());
    }

    private static List<String> split(String classpath) {
        return List.of(classpath.split(Pattern.quote(File.pathSeparator)));
    }

    /** A jar or a module output directory, as a developer would name it. */
    private static String entryName(String entry) {
        Path path = Path.of(entry);
        Path name = path.getFileName();
        if (name == null) {
            return entry;
        }
        if (!"classes".equals(name.toString())) {
            return name.toString();
        }
        // <module>/target/classes reads as nothing on its own.
        Path module = path.getParent() == null ? null
                : path.getParent().getParent();
        return module == null || module.getFileName() == null ? entry
                : module.getFileName() + "/target/classes";
    }

    /** Enough names to recognise the change by, then a count for the rest. */
    private static String summarise(List<String> names) {
        if (names.size() <= 3) {
            return String.join(", ", names);
        }
        return String.join(", ", names.subList(0, 3)) + " and "
                + (names.size() - 3) + " more";
    }

    /**
     * Re-reads the aggregation graph, and with it how the application starts.
     * <p>
     * The second half is the point: {@link #runtime()} holds its answer against
     * the reactor it was read out of, so replacing the reactor is what makes
     * the next launch ask again. A pom edit that changes the server plugin's
     * version or EE level, or that turns a WAR into an application with an
     * entry point of its own, would otherwise go on being started the way the
     * poms read when the daemon came up.
     *
     * @param tee
     *            where discovery reports what it found
     */
    void rereadReactor(Log tee) {
        reactor = Reactor.discover(root, tee);
    }

    /** The aggregation graph as last read; refreshed whenever a pom changes. */
    Reactor reactor() {
        return reactor;
    }

    /**
     * What has been resolved so far, without resolving: {@code status} must not
     * build.
     */
    Optional<Project> resolved() {
        return Optional.ofNullable(project);
    }

    /**
     * Builds the project model from what Maven left on disk: the app module's
     * classpath file, plus one file per module in the {@code -am} closure.
     */
    private Project read() throws IOException {
        Path cache = workDir(root).resolve("cp.txt");
        if (!Files.isRegularFile(cache)) {
            throw new IOException("no classpath file at " + cache);
        }
        List<String> entries = entriesOf(cache);
        List<Reactor.Module> modules = selectModules(entries);
        Map<String, String> compile = new LinkedHashMap<>();
        for (Reactor.Module module : modules) {
            Path own = workDir(module.dir()).resolve("cp.txt");
            List<String> ownEntries = Files.isRegularFile(own) ? entriesOf(own)
                    : entries;
            compile.put(module.artifactId(),
                    assemble(List.of(module), modules, ownEntries));
        }
        return new Project(modules, assemble(modules, modules, entries),
                compile, compileRelease());
    }

    private static List<String> entriesOf(Path file) throws IOException {
        String raw = Files.readString(file).trim();
        return raw.isEmpty() ? List.of()
                : List.of(raw.split(Pattern.quote(File.pathSeparator)));
    }

    /**
     * Which modules are in the edit loop.
     * <p>
     * Read off the resolved classpath rather than reconstructed from poms: the
     * <em>directory</em> entries Maven emits are module output directories, so
     * this is the set of modules the application depends on - transitively,
     * after profiles and dependency management, and correct even for a module
     * that overrides {@code <outputDirectory>}. It also means the loop cannot
     * contain a module the application does not actually use. Not every such
     * directory belongs to this reactor, though; {@link #moduleDirOf} decides
     * which do.
     */
    List<Reactor.Module> selectModules(List<String> entries) {
        List<Reactor.Module> modules = new ArrayList<>();
        modules.add(reactor.app());
        Optional<List<Path>> forced = forcedModuleDirs();
        if (forced.isPresent()) {
            for (Path dir : forced.get()) {
                addModule(modules, dir, null);
            }
            return List.copyOf(modules);
        }
        for (String entry : entries) {
            Path path = Path.of(entry);
            if (!Files.isDirectory(path)) {
                continue;
            }
            Path owner = moduleDirOf(path);
            if (owner != null) {
                addModule(modules, owner, path);
            }
        }
        return List.copyOf(modules);
    }

    /**
     * {@code vaadin.dev.modules}: unset means auto; {@code .} or empty means
     * the application alone, which is the daemon's pre-reactor behaviour and
     * the escape hatch when discovery gets it wrong; anything else is a list of
     * directories, absolute or relative to the application.
     */
    private Optional<List<Path>> forcedModuleDirs() {
        String configured = System.getProperty("vaadin.dev.modules");
        if (configured == null) {
            return Optional.empty();
        }
        List<Path> dirs = new ArrayList<>();
        for (String value : configured.split(",")) {
            String trimmed = value.trim();
            if (trimmed.isEmpty() || ".".equals(trimmed)) {
                continue;
            }
            Path dir = Reactor.real(root.resolve(trimmed));
            if (Files.isRegularFile(dir.resolve("pom.xml"))) {
                dirs.add(dir);
            } else {
                log.line("vaadin.dev.modules: skipping " + trimmed
                        + " - no pom.xml there");
            }
        }
        return Optional.of(dirs);
    }

    private void addModule(List<Reactor.Module> into, Path dir,
            Path classesDir) {
        Path owner = Reactor.real(dir);
        if (into.stream().anyMatch(module -> module.dir().equals(owner))) {
            return;
        }
        String artifactId = reactor.candidates().stream()
                .filter(candidate -> candidate.dir().equals(owner)).findFirst()
                .map(Reactor.Module::artifactId)
                .orElse(owner.getFileName() == null ? owner.toString()
                        : owner.getFileName().toString());
        Reactor.Module module = classesDir == null
                ? Reactor.Module.of(owner, artifactId)
                : Reactor.Module.of(owner, artifactId, classesDir);
        if (!module.hasSources()) {
            return;
        }
        if (!Files.isDirectory(module.classesDir())) {
            // Then the JVM will load those classes from the installed jar until
            // the first apply writes here, which mixes two builds. It still
            // works - a redefine acts on the loaded Class, whatever it came
            // from
            // - but it is not something to discover from behaviour.
            log.line("module " + module.name() + " has no "
                    + module.classesDir().getFileName()
                    + " yet; build it once for a clean baseline");
        }
        into.add(module);
    }

    /**
     * The nearest ancestor that is a Maven module, never above the reactor
     * root, and only when that module is part of this reactor: under its root,
     * or one of its candidates.
     * <p>
     * Containment alone is not enough in either direction. A reactor may
     * aggregate a sibling of its root, which only the candidates know about.
     * And a directory on the classpath may belong to a module the reactor does
     * not aggregate at all: Maven 4 resolves a module of an enclosing build -
     * one aggregating this reactor from above - to that module's
     * {@code target/classes} rather than to its installed jar, and taking such
     * a module into the loop would treat whatever writes to its sources as an
     * edit of the application. Under the root, the candidates are not required,
     * so a module the structural pom walk failed to enumerate stays in the
     * loop. Nor are they for a reactor of one: discovery falls back to that
     * whenever it cannot see the aggregation - an unreadable aggregator, a root
     * that is not an ancestor - and its candidates then hold the application
     * alone, so requiring them would quietly drop every sibling module the
     * build did put on the classpath.
     * <p>
     * A rejected module still loads from its directory, but edits to it are not
     * reloaded, so that is logged rather than left to be discovered.
     * <p>
     * Resolved first, because the candidates and the root are: a classpath
     * entry spelled through a symlink would otherwise match neither.
     */
    private Path moduleDirOf(Path classesDir) {
        Path root = reactor.root();
        Path real = Reactor.real(classesDir);
        boolean underRoot = real.startsWith(root);
        for (Path dir = real.getParent(); dir != null; dir = dir.getParent()) {
            if (Files.isRegularFile(dir.resolve("pom.xml"))) {
                Path owner = dir;
                if (underRoot || !reactor.isMultiModule()
                        || reactor.candidates().stream().anyMatch(
                                candidate -> candidate.dir().equals(owner))) {
                    return owner;
                }
                log.line("module " + owner
                        + " is on the classpath but not part of reactor " + root
                        + "; edits to it will not be reloaded");
                return null;
            }
            if (dir.equals(root)) {
                return null;
            }
        }
        return null;
    }

    /**
     * The classpath the JVM (or javac) is given: the named modules' output
     * first, then Maven's answer with every in-loop module's own installed jar
     * removed.
     * <p>
     * Both halves are needed. Maven substitutes a module's
     * {@code target/classes} only for modules that took part in the reactor
     * build, so a jar can still appear - and then it is not enough to merely
     * put the directory first: {@code getResources()} returns <em>both</em>
     * copies, and Spring's component scanning, {@code META-INF/services} and
     * Flow's class finder all iterate rather than take the first. So the stale
     * copy is dropped, not shadowed.
     */
    private String assemble(List<Reactor.Module> first,
            List<Reactor.Module> inLoop, List<String> entries) {
        Set<String> out = new LinkedHashSet<>();
        first.forEach(module -> out.add(module.classesDir().toString()));
        for (String entry : entries) {
            if (!isSupersededJar(entry, inLoop)) {
                out.add(entry);
            }
        }
        return String.join(File.pathSeparator, out);
    }

    /**
     * Whether a classpath entry is the installed jar of a module that is in the
     * loop. Matched on the local repository's own layout
     * ({@code .../<artifactId>/<version>/<file>}) rather than on the file name:
     * {@code <finalName>}, classifiers and {@code ${revision}} versions all
     * make {@code artifactId-version.jar} the wrong thing to compare.
     */
    private boolean isSupersededJar(String entry,
            List<Reactor.Module> modules) {
        Path path = Path.of(entry);
        if (Files.isDirectory(path)) {
            // A directory entry is a module's output, not a copy of one. It
            // also
            // sits under <module>/target/classes, whose grandparent is the
            // module
            // directory - which the repository-layout test below would read as
            // an
            // artifactId and drop, taking the sibling off its own classpath.
            return false;
        }
        Path versionDir = path.getParent();
        Path artifactDir = versionDir == null ? null : versionDir.getParent();
        if (artifactDir == null || artifactDir.getFileName() == null) {
            return false;
        }
        String artifactId = artifactDir.getFileName().toString();
        return modules.stream()
                .anyMatch(module -> module.artifactId().equals(artifactId));
    }

    /**
     * Resolves the classpath through Maven.
     * <p>
     * Two parts of this command line are load-bearing. {@code -pl :app -am} is
     * what gives the reactor a chance to answer at all: run from the
     * application module alone there is no reactor, and a sibling resolves to
     * whatever jar happens to be installed - measured, and the reason an edit
     * in a sibling module used to be invisible. And {@code compile} is what
     * makes the answer be {@code target/classes}: Maven's reactor reader
     * substitutes a module's output directory only when that module's
     * {@code compile} phase actually ran in the same session, so the goal on
     * its own hands back a stale jar. It also means a fresh clone resolves
     * without anything having been installed first.
     * <p>
     * {@code build-frontend} is bound to {@code prepare-package}, so this stops
     * well short of a frontend build.
     */
    long resolutions() {
        return resolutions.get();
    }

    /** The poms that changed the last time this daemon re-resolved. */
    List<String> changedPoms() {
        return changedPoms;
    }

    private void runMaven(Log progress) throws IOException {
        runMaven(progress, true);
    }

    /**
     * @param retryOnline
     *            whether an offline run that fails is tried again online -
     *            which is what lets a cold local repository resolve, and only
     *            costs a second build where the resolve already fetched
     *            everything
     */
    private void runMaven(Log progress, boolean retryOnline)
            throws IOException {
        Path maven = mavenCommand();
        List<String> base = new ArrayList<>(
                List.of(maven.toString(), "-B", "-ntp"));
        if (reactor.isMultiModule()) {
            base.addAll(
                    List.of("-f", reactor.root().resolve("pom.xml").toString(),
                            "-pl", ":" + reactor.app().artifactId(), "-am"));
        }
        base.addAll(buildExtension());
        base.addAll(extraMavenArguments());
        base.addAll(List.of("compile", "dependency:build-classpath",
                "-Dmdep.outputFile=" + CLASSPATH_FILE,
                // Off by default, and then an unchanged classpath is not
                // rewritten at all - which made every apply after a pom edit
                // re-run Maven, because the file it compares against never got
                // any newer.
                "-Dmdep.regenerateFile=true", "-Dmaven.test.skip=true"));

        progress.line("resolving classpath and building " + reactor.app().name()
                + (reactor.isMultiModule() ? " and the modules it depends on"
                        : ""));
        warnAboutIgnoredMavenConfig();

        // Offline first: it is the fast path and the air-gapped one. But a cold
        // local repository fails while building the model - a parent pom it has
        // never seen - long before it gets to dependencies, so a single retry
        // online is the difference between a working first run and a dead end.
        Attempt offline = attempt(base, true);
        if (offline.ok()) {
            return;
        }
        if (!retryOnline) {
            throw new IOException(
                    maven + ": " + failureReason(offline.output()));
        }
        log.line("offline resolution failed; retrying online");
        Attempt online = attempt(base, false);
        if (online.ok()) {
            return;
        }
        throw new IOException(maven + ": " + failureReason(online.output()));
    }

    /**
     * Extra arguments for the resolve, from {@code vaadin.dev.mavenArgs}.
     * <p>
     * Driving the build from the reactor root rather than from the application
     * changes what Maven sees: a profile activated by a file next to
     * {@code maven.multiModuleProjectDirectory}, or a plugin bound with a path
     * relative to it, can behave differently or fail outright. Rather than
     * guess at those cases, the project gets to say what the resolve needs -
     * most often a profile to switch off, as in {@code -P!install-git-hooks}.
     * <p>
     * Split on whitespace, so an argument containing a space cannot be passed.
     * That is the trade for a single-property knob, and every argument this is
     * for is a flag.
     */
    /**
     * Loads this daemon's own jar into the build as a Maven extension.
     * <p>
     * It is already on the run invocation, where
     * {@link com.vaadin.flow.devloop.mavenext.DevLoopBuildExtension} rewrites
     * the server plugin's configuration. On the resolve it earns its place
     * differently: the extension writes out the model Maven built - the active
     * profiles applied, every parent resolved, {@code <pluginManagement>} kept
     * apart from what the build runs - and that is the answer the pom reader
     * here can only approximate. The resolve runs on every pom change anyway,
     * so this costs nothing but the property.
     * <p>
     * Empty for a daemon running from an exploded build directory, which has no
     * jar to point Maven at - the same daemon that has no javaagent either, and
     * is warned about on that far larger count.
     *
     * @return the argument, or nothing when there is no jar
     */
    List<String> buildExtension() {
        return agentJar().filter(Files::isRegularFile)
                .map(jar -> List.of("-Dmaven.ext.class.path=" + jar))
                .orElseGet(List::of);
    }

    static List<String> extraMavenArguments() {
        String configured = System.getProperty("vaadin.dev.mavenArgs");
        if (configured == null || configured.isBlank()) {
            return List.of();
        }
        return List.of(configured.trim().split("\\s+"));
    }

    /** How one Maven run ended, and everything it printed. */
    record Attempt(boolean ok, String output) {
    }

    private Attempt attempt(List<String> base, boolean offline)
            throws IOException {
        List<String> command = new ArrayList<>(base);
        // After the wrapper, before the goals: Maven accepts options anywhere,
        // and inserting here keeps the goals last where a reader expects them.
        command.addAll(1, offline ? List.of("-o") : List.of("-nsu"));
        return runMavenCommand(command, reactor.root());
    }

    /**
     * Runs one Maven command from the reactor root and waits for it.
     * <p>
     * Shared by the resolve and by the compile leg's Maven backend (see
     * {@link MavenCompile}), which need the same process set-up for the same
     * reasons.
     *
     * @param command
     *            the command line, Maven itself first
     * @param directory
     *            the reactor root
     * @return how the run ended, with its merged output
     * @throws IOException
     *             if Maven could not be started, or the wait was interrupted
     */
    static Attempt runMavenCommand(List<String> command, Path directory)
            throws IOException {
        ProcessBuilder builder = new ProcessBuilder(command)
                .directory(directory.toFile()).redirectErrorStream(true);
        // The distribution's launcher derives maven.multiModuleProjectDirectory
        // by walking up from the working directory looking for .mvn - which
        // this
        // repository has in the application module, not at the root. Setting it
        // explicitly takes that guess out of the picture.
        builder.environment().put("MAVEN_BASEDIR", directory.toString());
        Process process = builder.start();
        String output;
        try (InputStream in = process.getInputStream()) {
            output = new String(in.readAllBytes());
        }
        try {
            return new Attempt(process.waitFor() == 0, output);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Maven run interrupted", e);
        }
    }

    /**
     * The Maven to run: an explicit override, then the wrapper nearest the
     * reactor root (the version the reactor was written for), then any wrapper
     * between the application and the root, then Maven on the PATH.
     * <p>
     * The wrapper script reads {@code .mvn/wrapper/maven-wrapper.properties}
     * relative to <em>itself</em>, not to the working directory, so an absolute
     * path to it works from anywhere. Chosen by platform, not by which file
     * happens to exist: a project generated on Windows ships both wrappers, and
     * {@code mvnw.cmd} is a batch file no Linux or macOS shell can run.
     */
    Path mavenCommand() throws IOException {
        String override = System.getProperty("vaadin.dev.maven");
        if (override != null && !override.isBlank()) {
            return Path.of(override);
        }
        String wrapper = WINDOWS ? "mvnw.cmd" : "mvnw";
        List<Path> searched = new ArrayList<>();
        List<Path> candidates = new ArrayList<>();
        candidates.add(reactor.root());
        for (Path dir = root; dir != null
                && !dir.equals(reactor.root()); dir = dir.getParent()) {
            candidates.add(dir);
        }
        for (Path dir : candidates) {
            Path candidate = dir.resolve(wrapper);
            searched.add(candidate);
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        Optional<Path> onPath = mavenOnPath();
        if (onPath.isPresent()) {
            log.line("no Maven wrapper found; using " + onPath.get());
            return onPath.get();
        }
        throw new IOException("no Maven wrapper and no mvn on PATH; looked for "
                + searched.stream().map(Path::toString).toList());
    }

    /**
     * Maven on the PATH, resolved by hand because {@code ProcessBuilder} does
     * not apply {@code PATHEXT}: handed the literal "mvn" on Windows it would
     * never find {@code mvn.cmd}.
     */
    Optional<Path> mavenOnPath() {
        List<String> names = WINDOWS
                ? List.of("mvn.cmd", "mvn.bat", "mvn.exe", "mvn")
                : List.of("mvn");
        List<String> homes = new ArrayList<>();
        for (String variable : List.of("MAVEN_HOME", "M2_HOME")) {
            String value = System.getenv(variable);
            if (value != null && !value.isBlank()) {
                homes.add(value + File.separator + "bin");
            }
        }
        String path = System.getenv("PATH");
        if (path != null) {
            homes.addAll(List.of(path.split(File.pathSeparator)));
        }
        for (String dir : homes) {
            for (String name : names) {
                Path candidate = Path.of(dir).resolve(name);
                if (Files.isRegularFile(candidate)) {
                    return Optional.of(candidate);
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Driving the build from the reactor root means Maven looks for
     * {@code .mvn/maven.config} there, so a config kept in the application
     * module stops being applied. Silently changing which arguments a build
     * gets is not something to leave for someone to discover.
     */
    private void warnAboutIgnoredMavenConfig() {
        if (!reactor.isMultiModule()) {
            return;
        }
        Path config = root.resolve(".mvn").resolve("maven.config");
        if (Files.isRegularFile(config) && !Files.isRegularFile(
                reactor.root().resolve(".mvn").resolve("maven.config"))) {
            log.line("WARNING: " + config + " is not read when the build runs "
                    + "from " + reactor.root()
                    + "; move it to the reactor root");
        }
    }

    /**
     * The cache stamp: every pom in the reactor, by modification time and size.
     * <p>
     * A stamp rather than a comparison against {@code cp.txt}'s own timestamp,
     * for two reasons. The plugin does not rewrite the file when the classpath
     * is unchanged, so its timestamp stops moving while poms keep changing; and
     * in a reactor any pom can change what the application resolves, including
     * one in a module that is not in the loop.
     */
    private Path stampFile() {
        return workDir(root).resolve("cp.stamp");
    }

    private String currentStamp() {
        StringBuilder sb = new StringBuilder();
        for (Path pom : reactor.poms()) {
            sb.append(pom);
            try {
                sb.append('\t')
                        .append(Files.getLastModifiedTime(pom).toMillis())
                        .append('\t').append(Files.size(pom));
            } catch (IOException e) {
                sb.append("\tmissing");
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    private boolean stampIsCurrent() {
        Path stamp = stampFile();
        if (!Files.isRegularFile(stamp)
                || !Files.isRegularFile(workDir(root).resolve("cp.txt"))) {
            return false;
        }
        try {
            return Files.readString(stamp).equals(currentStamp());
        } catch (IOException e) {
            return false;
        }
    }

    private void writeStamp() throws IOException {
        Path stamp = stampFile();
        String next = currentStamp();
        changedPoms = changedSince(stamp, next);
        Files.createDirectories(stamp.getParent());
        Files.writeString(stamp, next);
    }

    /**
     * Which poms differ between the stored stamp and the one about to replace
     * it. Named because "a pom changed" in a reactor of ten is not an answer.
     */
    private List<String> changedSince(Path stamp, String next) {
        Map<String, String> before = stampLines(readOrEmpty(stamp));
        Map<String, String> after = stampLines(next);
        List<String> changed = new ArrayList<>();
        after.forEach((path, fingerprint) -> {
            if (!fingerprint.equals(before.get(path))) {
                changed.add(relative(Path.of(path)));
            }
        });
        before.keySet().stream().filter(path -> !after.containsKey(path))
                .forEach(path -> changed.add(relative(Path.of(path))));
        return List.copyOf(changed);
    }

    private static String readOrEmpty(Path file) {
        try {
            return Files.isRegularFile(file) ? Files.readString(file) : "";
        } catch (IOException e) {
            return "";
        }
    }

    private static Map<String, String> stampLines(String stamp) {
        Map<String, String> lines = new LinkedHashMap<>();
        stamp.lines().filter(line -> !line.isBlank()).forEach(line -> {
            int at = line.indexOf('	');
            if (at > 0) {
                lines.put(line.substring(0, at), line.substring(at + 1));
            }
        });
        return lines;
    }

    /** A path as the developer would type it, relative to the application. */
    private String relative(Path path) {
        try {
            return root.relativize(path).toString().replace(File.separatorChar,
                    '/');
        } catch (IllegalArgumentException e) {
            return path.toString();
        }
    }

    /**
     * Maven's own words for why it failed - the first real {@code [ERROR]}
     * line.
     * <p>
     * Not the tail of the output: Maven ends every failure with eight lines of
     * "re-run with -e", "[Help 1]" and "you can resume the build with", so a
     * tail reports the epilogue and never the cause.
     * <p>
     * The first few error lines rather than only the first, because Maven
     * splits the answer: line one says which goal failed on which project, and
     * the line after it is the one that names the artifact it could not
     * resolve.
     */
    static String failureReason(String output) {
        List<String> errors = output.lines().map(String::strip)
                .filter(line -> line.startsWith("[ERROR]"))
                .map(line -> line.substring("[ERROR]".length()).strip())
                .filter(line -> !line.isEmpty())
                .filter(line -> !BOILERPLATE.matcher(line).find())
                .map(line -> HELP_TAIL.matcher(line).replaceAll("")).limit(3)
                .toList();
        if (errors.isEmpty()) {
            return lastLines(output, 10);
        }
        String reason = String.join(" | ", errors);
        return reason.length() <= 400 ? reason
                : reason.substring(0, 397) + "...";
    }

    private static String lastLines(String output, int count) {
        List<String> lines = output.strip().lines().toList();
        return String.join(" | ",
                lines.subList(Math.max(0, lines.size() - count), lines.size()));
    }

    /**
     * How this project's application is started, decided once; see
     * {@link AppRuntime#of}.
     * <p>
     * Answered from what the last resolve left behind and never by resolving: a
     * WAR is recognised by the plugin the model names, so before the first
     * resolve there is nothing to recognise it by and this throws. A caller
     * that has to have an answer composes first - {@link #invocation} resolves
     * and then asks this - and {@code status} is the one caller that takes no
     * answer for one.
     *
     * @return the runtime
     * @throws IOException
     *             if the project looks like neither shape of application
     */
    AppRuntime runtime() throws IOException {
        Decided current = runtime.get();
        Reactor against = reactor;
        long resolution = resolutions.get();
        if (current == null || current.reactor() != against
                || current.resolution() != resolution) {
            current = new Decided(against, resolution,
                    AppRuntime.of(this, log));
            runtime.set(current);
        }
        return current.runtime();
    }

    /**
     * A launch decision, and what it was read out of.
     * <p>
     * The resolution counts as much as the reactor does: before the first one,
     * the decision comes from reading the poms, and afterwards from the model
     * Maven itself wrote (see {@link EffectiveModel}). A {@code status} asked
     * before anything was built must not be what pins the answer.
     *
     * @param reactor
     *            the aggregation graph the decision was made against
     * @param resolution
     *            how many times Maven had run when it was made
     * @param runtime
     *            what that said starts this application
     */
    private record Decided(Reactor reactor, long resolution,
            AppRuntime runtime) {
    }

    /**
     * The launch, composed for whichever runtime this project needs.
     * <p>
     * The options are split in two, and the split is not cosmetic. JVM flags -
     * the agents, the opens, the redefinition switch - can only ever be given
     * to a JVM as it starts, which for a build-plugin runtime means the
     * environment rather than a command line. The {@code -D} settings the
     * application reads can go on either, and for that runtime they are better
     * off on the Maven command line, where each one is its own argument and so
     * a value containing a space survives.
     * <p>
     * {@code hotswapagent.disablePlugin} is the exception that proves the rule:
     * HotswapAgent reads it in {@code premain}, before Maven has set a single
     * command-line property, so it has to be a real JVM flag wherever it runs.
     *
     * @param daemonPort
     *            the port the daemon listens on
     * @param token
     *            the handshake token the app registers with
     * @param launchKind
     *            why the app is being launched - {@code start}, {@code restart}
     *            or {@code apply}. The three produce a process that is
     *            otherwise identical, so the app can only tell them apart if
     *            the daemon says which it is.
     * @return the invocation, ready for a {@link ProcessBuilder}, and the
     *         resolved build it runs
     * @throws IOException
     *             if the launch cannot be composed
     */
    Composed invocation(int daemonPort, String token, String launchKind,
            Log progress) throws IOException {
        // Teed, for the same reason project(Log) is: every warning below is
        // one only the developer can act on - a pom setting the daemon cannot
        // override, a path it cannot unbreak, a missing agent jar - and a
        // warning that reaches daemon.log alone reaches nobody.
        Log tee = text -> {
            log.line(text);
            progress.line(text);
        };
        Project resolved = project();
        if (classpathUnusable) {
            // Launching against the app-only fallback would fail inside the app
            // with a stack trace instead of here with the reason.
            throw new IOException("classpath: " + resolutionError);
        }
        if (resolutionError != null) {
            tee.line(
                    "WARNING: launching with the last classpath that resolved; "
                            + "the build does not currently resolve: "
                            + resolutionError);
        }
        catchUpSources(resolved, "start".equals(launchKind), tee);
        AppRuntime appRuntime = runtime();
        List<String> jvmFlags = composeJvmFlags(tee,
                appRuntime.extraJvmFlags());
        // Only a runtime that hands these to a string something else splits
        // can be defeated by a space in one of them, and only it knows which
        // string that is; see MavenGoalRuntime.unsplittable.
        appRuntime.warnings(jvmFlags).forEach(tee::line);
        AppRuntime.Invocation invocation = appRuntime.invocation(resolved,
                jvmFlags,
                systemProperties(daemonPort, token, launchKind, resolved));
        // Recorded here rather than in AppProcess: this is the last point at
        // which what the application will run is still in one place. It is
        // recorded even for a runtime that is never handed a classpath,
        // because the question it answers - is the running app still the app
        // the poms describe? - is the same either way.
        launchedClasspath = resolved.appClasspath();
        return new Composed(invocation, resolved);
    }

    /**
     * Builds the loop's modules when {@code target/classes} is behind their
     * sources, so that a launch runs the code on disk.
     * <p>
     * The cache stamp only covers the poms, so sources changed while no daemon
     * was watching - a {@code git checkout}, a pull, a revert - would otherwise
     * be launched from the classes of an earlier build. An apply afterwards
     * catches up with an edited file, as its class is older than it, but not
     * with a deleted one: the launch snapshot that apply's deletion inventory
     * is seeded from never saw that source, so its class, and the route or bean
     * it declares, would stay until {@code mvn clean}.
     * <p>
     * The build is Maven's own {@code compile}, which recompiles a module whose
     * sources were added or removed and deletes the classes its previous
     * compile wrote. A class an apply wrote is not in that record, so the
     * classes of a deleted source that are still there after the build are
     * removed the way an apply removes them.
     * <p>
     * A build that fails is reported and the launch goes ahead on the classes
     * there are, as before; it is not a resolution failure, so it does not
     * block the applies that will compile the fixed source. It runs offline
     * only, as the resolve that came before it has fetched what the build needs
     * and going online cannot fix a compile error, and it is not run again
     * until a source or a pom moves: a compile error in a file nobody is
     * working on would otherwise cost a Maven run before every restart. A
     * {@code start} tries it again regardless, as a build can also fail for a
     * reason that is gone by then - an interrupted run, a locked local
     * repository. Nor is it run while the poms do not resolve, as a build of
     * those fails too.
     * <p>
     * Runs under {@link #compileLock()}, so a launch waits for an apply's
     * compile to finish, and an apply waits for this build.
     *
     * @param project
     *            the resolved build about to be launched
     * @param retryFailedBuild
     *            whether to build even when the last build of the same sources
     *            and poms failed
     * @param progress
     *            where to say that a build is needed, and why
     */
    void catchUpSources(Project project, boolean retryFailedBuild,
            Log progress) {
        // Under the apply's compile lock: a restart is not serialized with an
        // apply, and two compiles writing one target/classes leave it holding
        // a mix of both.
        compileLock.lock();
        try {
            catchUpSourcesLocked(project, retryFailedBuild, progress);
        } finally {
            compileLock.unlock();
        }
    }

    private void catchUpSourcesLocked(Project project, boolean retryFailedBuild,
            Log progress) {
        if (resolutionError != null) {
            progress.line("WARNING: not checking the sources against "
                    + "target/classes while the build does not resolve");
            return;
        }
        Map<Path, Long> sources = javaSources(project);
        Map<Path, Long> recorded = readSourceInventory();
        List<Path> behind = sourcesAheadOfClasses(project, sources, recorded);
        if (!behind.isEmpty()) {
            String attempt = inventoryText(sources) + currentStamp();
            if (!retryFailedBuild
                    && attempt.equals(readOrEmpty(failedCatchUpFile()))) {
                progress.line("WARNING: target/classes is behind the sources ("
                        + summarise(
                                behind.stream().map(this::relative).toList())
                        + "), and the last build of them failed; launching "
                        + "with the classes from the last build until a "
                        + "source or pom changes, or the next start");
                return;
            }
            progress.line("target/classes is behind the sources ("
                    + summarise(behind.stream().map(this::relative).toList())
                    + "); building before the launch");
            // Whole seconds, as some file systems keep no finer: a class the
            // build writes within the second it started must still count as
            // the build's own.
            long buildStarted = System.currentTimeMillis() / 1000 * 1000;
            try {
                runMaven(progress, false);
            } catch (IOException e) {
                progress.line("WARNING: building the sources failed, launching "
                        + "with the classes from the last build: "
                        + e.getMessage());
                // The inventory is kept as it was, so the next launch still
                // knows which sources it has to catch up with once they move.
                writeQuietly(failedCatchUpFile(), attempt);
                return;
            }
            deleteQuietly(failedCatchUpFile());
            List<Path> deleted = recorded.keySet().stream()
                    .filter(source -> isDeleted(source, sources)).toList();
            try {
                Compile.removeClassArtifacts(project.modules(), deleted,
                        buildStarted);
            } catch (IOException e) {
                // Recorded as caught up all the same: building again would not
                // remove them either.
                progress.line("WARNING: could not remove the classes of "
                        + "deleted sources (" + e.getMessage()
                        + "); they stay until a clean build");
            }
        }
        writeLaunchInventory(sources, recorded);
    }

    /**
     * The sources whose classes in {@code target/classes} are not the ones a
     * build of the sources on disk would produce; empty when the two agree.
     * <p>
     * A source is behind when its class is missing or older than it, and a
     * deleted source is behind while its class is still there. Both are read
     * against the inventory the last launch recorded. A deletion has to be, as
     * a file that is gone cannot be found by walking the tree; an apply that
     * removed the class of a deleted source has already caught up with it, so
     * that one does not count. And a source that has not moved since the last
     * launch is not built for again, as that launch already ran or skipped the
     * build for it - which is what keeps a source that never yields a class of
     * its own name, or one dated in the future, from setting off a build on
     * every launch. {@code package-info.java} is skipped outright, as javac
     * writes no class for a package without annotations.
     */
    private static List<Path> sourcesAheadOfClasses(Project project,
            Map<Path, Long> sources, Map<Path, Long> recorded) {
        Set<Path> behind = new TreeSet<>();
        sources.forEach((source, modified) -> {
            if (!modified.equals(recorded.get(source))
                    && !source.getFileName().toString()
                            .equals("package-info.java")
                    && classIsOlder(ownerOf(project, source), source,
                            modified)) {
                behind.add(source);
            }
        });
        recorded.keySet().stream().filter(source -> isDeleted(source, sources))
                .forEach(source -> {
                    Reactor.Module owner = ownerOf(project, source);
                    if (owner != null
                            && Files.isRegularFile(owner.artifactFor(source))) {
                        behind.add(source);
                    }
                });
        return List.copyOf(behind);
    }

    /**
     * Whether a recorded source is gone - asked of the disk too, as a walk that
     * failed part way, or a file replaced under it, leaves a source out of the
     * walk that is still there, and its classes must not be removed.
     */
    private static boolean isDeleted(Path source, Map<Path, Long> sources) {
        return !sources.containsKey(source) && Files.notExists(source);
    }

    private static Reactor.Module ownerOf(Project project, Path source) {
        return project.modules().stream()
                .filter(module -> source.startsWith(module.sourceDir()))
                .findFirst().orElse(null);
    }

    private static boolean classIsOlder(Reactor.Module module, Path source,
            long sourceModified) {
        Path artifact = module.artifactFor(source);
        return Compile.stampOf(artifact)
                .map(stamp -> stamp.modified() < sourceModified).orElse(true);
    }

    /** Every Java source of the loop, with when it was last modified. */
    private Map<Path, Long> javaSources(Project project) {
        Map<Path, Long> sources = new LinkedHashMap<>();
        for (Reactor.Module module : project.modules()) {
            if (!Files.isDirectory(module.sourceDir())) {
                continue;
            }
            try (Stream<Path> walk = Files.walk(module.sourceDir())) {
                walk.filter(Files::isRegularFile)
                        .filter(path -> path.toString().endsWith(".java"))
                        .forEach(path -> Compile.stampOf(path).ifPresent(
                                stamp -> sources.put(path, stamp.modified())));
            } catch (IOException | UncheckedIOException e) {
                // An unreadable tree is one nothing can be built from either,
                // so the launch goes on; the reason is still worth keeping.
                log.line("could not read the sources of " + module.sourceDir()
                        + ": " + e.getMessage());
            }
        }
        return sources;
    }

    /**
     * Every Java source of the loop as of the last launch, one per line with
     * its modification time - what {@link #sourcesAheadOfClasses} reads against
     * - and every source an apply has compiled since.
     * <p>
     * Under {@code target/} with the classes it describes, so that a clean
     * wipes both together. A source neither a launch nor an apply saw is never
     * in it - one whose class came from a build outside the loop, an IDE's, and
     * that was deleted before the next launch - and a class it left behind
     * waits for the next full build.
     */
    private Path sourceInventoryFile() {
        return workDir(root).resolve("sources.txt");
    }

    /**
     * What the last catch-up build that failed was run against - the sources
     * and the poms - so that it is not run again until one of them moves.
     */
    private Path failedCatchUpFile() {
        return workDir(root).resolve("sources-failed.txt");
    }

    private Map<Path, Long> readSourceInventory() {
        Map<Path, Long> recorded = new LinkedHashMap<>();
        stampLines(readOrEmpty(sourceInventoryFile()))
                .forEach((path, modified) -> {
                    try {
                        recorded.put(Path.of(path), Long.parseLong(modified));
                    } catch (NumberFormatException e) {
                        // A line this version did not write; dropping it costs
                        // at most one build.
                    }
                });
        return recorded;
    }

    /**
     * Records the sources a launch found, keeping any an apply recorded while
     * the launch was building: a restart is not serialized with an apply, and
     * the walk the launch took before its build cannot have seen them.
     */
    private synchronized void writeLaunchInventory(Map<Path, Long> sources,
            Map<Path, Long> recordedBefore) {
        Map<Path, Long> next = new LinkedHashMap<>(sources);
        readSourceInventory().forEach((source, modified) -> {
            if (!recordedBefore.containsKey(source) && !next.containsKey(source)
                    && Files.exists(source)) {
                next.put(source, modified);
            }
        });
        writeQuietly(sourceInventoryFile(), inventoryText(next));
    }

    /**
     * Adds sources an apply has compiled to the inventory of the last launch.
     * <p>
     * A source added while the app runs is compiled by an apply and, unless
     * something else about it needs one, goes live without a restart - so no
     * launch records it. Were it then deleted while no daemon runs, by a switch
     * to a branch without it, the next launch would not know to remove its
     * class, nor would Maven, which did not write it, and its route would stay.
     * A source already recorded keeps the time recorded for it: the class the
     * apply wrote is newer than it, so it is not behind either way.
     *
     * @param sources
     *            the sources the apply compiled
     */
    synchronized void recordCompiledSources(List<Path> sources) {
        Map<Path, Long> recorded = readSourceInventory();
        boolean added = false;
        for (Path source : sources) {
            if (!recorded.containsKey(source)) {
                Optional<Compile.Stamp> stamp = Compile.stampOf(source);
                if (stamp.isPresent()) {
                    recorded.put(source, stamp.get().modified());
                    added = true;
                }
            }
        }
        if (added) {
            writeQuietly(sourceInventoryFile(), inventoryText(recorded));
        }
    }

    private static String inventoryText(Map<Path, Long> sources) {
        StringBuilder sb = new StringBuilder();
        sources.forEach((source, modified) -> sb.append(source).append('\t')
                .append(modified).append('\n'));
        return sb.toString();
    }

    private void writeQuietly(Path file, String text) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, text);
        } catch (IOException e) {
            log.line("could not write " + relative(file) + ": "
                    + e.getMessage());
        }
    }

    private void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            log.line("could not delete " + relative(file) + ": "
                    + e.getMessage());
        }
    }

    /**
     * A composed launch: what to spawn, and the resolved build it runs - the
     * module set whose files {@link Compile.Snapshot} stamps as it is spawned.
     *
     * @param invocation
     *            the invocation, ready for a {@link ProcessBuilder}
     * @param project
     *            the resolved build the invocation runs
     */
    record Composed(AppRuntime.Invocation invocation, Project project) {
    }

    /**
     * Every flag the app JVM starts with, in the order it gets them: the loop's
     * own, then the runtime's, then the developer's from
     * {@link #readConfiguredJvmFlags()} and from {@code --jvm-args}. The
     * developer's are last so that where the JVM takes the last value of a
     * repeated flag theirs wins - and of theirs, the command line's.
     *
     * @param tee
     *            where a warning about the loop's own flags goes
     * @param runtimeFlags
     *            what the runtime adds, see {@link AppRuntime#extraJvmFlags()}
     * @return the flags
     * @throws IOException
     *             if the loop's own flags cannot be composed
     */
    List<String> composeJvmFlags(Log tee, List<String> runtimeFlags)
            throws IOException {
        List<String> flags = new ArrayList<>(jvmFlags(tee));
        flags.addAll(runtimeFlags);
        flags.addAll(readConfiguredJvmFlags());
        flags.addAll(requestedJvmFlags.get());
        return flags;
    }

    /**
     * The flags that only a starting JVM can be given.
     */
    List<String> jvmFlags(Log tee) throws IOException {
        Jvm.Jdk java = appJvm();
        Path haJar = ensureHotswapAgent();
        Optional<Path> connectorAgent = agentJar();
        List<String> flags = new ArrayList<>();
        flags.add("-javaagent:" + haJar);
        Optional<Path> presentAgent = connectorAgent
                .filter(Files::isRegularFile);
        if (presentAgent.isPresent()) {
            flags.add("-javaagent:" + presentAgent.get());
        } else {
            // Without it there is no Instrumentation, so the runtime leg can
            // only ever escalate to a restart. Say so rather than degrading
            // quietly.
            tee.line("WARNING: no dev-loop agent jar"
                    + connectorAgent.map(path -> " at " + path).orElse("")
                    + " - every apply will restart instead of hot reloading");
        }
        if (java.jbr()) {
            flags.add("-XX:+AllowEnhancedClassRedefinition");
        }
        // Vaadin: the plugin declares itself for Vaadin 23-24, though the
        // pinned release does look for the 25 Hotswapper as well - so the
        // reason it stays off
        // is not that it would fail. It is that it would work: a second driver
        // of onHotswap and BrowserLiveReload, on its own file-watch schedule
        // and outside this transaction, so an apply could no longer say what it
        // did.
        // Spring/SpringBoot: measured to corrupt the context under repeated
        // redefinitions on this stack - HA's scanner loses the Spring Data
        // repository bean ("basePackage not associated with any scannerAgent"),
        // after which the app throws NoSuchBeanDefinitionException while the
        // redefine still reported success. A structural change to a bean is
        // escalated to a restart instead, which is slower but deterministic.
        // Jetty: belt and braces rather than a fix for anything observed. On
        // Jetty 12 the plugin cannot fire at all - its hooks name
        // org.eclipse.jetty.webapp and org.mortbay.jetty classes, and Jetty 12
        // moved the webapp to org.eclipse.jetty.ee10.webapp and
        // org.eclipse.jetty.ee11.webapp and deleted FileResource and
        // ResourceCollection outright; its tested versions stop at 9.1. Neither
        // EE level has a class it could match, and measured on ee10 with it
        // enabled it never initialises and changes nothing. It stays off
        // because what it does when it does fire
        // is watch webappDir and re-run the web.xml configuration on a schedule
        // of its own, which is a second driver of what the transaction model
        // owns - so if HotswapAgent ever grows ee10 hooks, the loop should not
        // acquire a competitor by surprise.
        // JacksonPlugin: deadlocks a container's boot. It patches Jackson's
        // caches as they are defined - including the container's own copy of
        // Jackson, in the container's own loader - and compiles the patch while
        // the JVM holds that loader's lock, resolving types through the thread
        // context class loader first: HotswapAgent's PluginClassFileTransformer
        // builds the pool with ClassPool.appendSystemPath(), which on Java 9+
        // is the context loader. Measured on Payara Micro: Jackson defined in
        // its boot loader while the patch waited on the API class loader - the
        // context loader during boot - and Hazelcast's bootstrap holding the
        // API loader while it waited on the boot loader. The odd start never
        // got past "Registered ...HazelcastBackingStoreFactoryProxy", with no
        // error and no exit, until the start timeout. A stopgap: the cause is
        // HotswapAgent's, not the plugin's. The fix -
        // https://github.com/HotswapProjects/HotswapAgent/pull/681 - ships in
        // 2.0.4, which HotswapAgentJar now pins, so this entry should go once
        // the Payara Micro boot is measured again without it. Until then, what
        // the plugin buys - clearing Jackson's caches after a redefine - is not
        // worth a start that may never end.
        // The key is "hotswapagent.disablePlugin", read in premain into a set
        // every class loader's configuration consults. "disabledPlugins", the
        // key hotswap-agent.properties uses, reaches the system class loader
        // only: every other loader re-reads the properties file bundled in
        // HotswapAgent's own jar, whose empty "disabledPlugins=" shadows the
        // system property, so a container's own loaders kept every plugin.
        // A wrong name is accepted silently and disables nothing, which is how
        // the Vaadin plugin kept firing its own full page reload on top of
        // Flow's soft refresh.
        flags.add("-Dhotswapagent.disablePlugin=" + DISABLED_HOTSWAP_PLUGINS);
        ADD_OPENS.forEach(target -> {
            flags.add("--add-opens");
            flags.add(target + "=ALL-UNNAMED");
        });
        return flags;
    }

    /**
     * The developer's own flags for the app JVM, from
     * {@value #JVM_ARGS_PROPERTY}: {@code --add-exports}, {@code -Xmx},
     * {@code -XX:...} and the like, which the {@code -D} forwarding of
     * {@link #forwardedToApp} cannot carry. They reach the app JVM alone,
     * unlike {@code JDK_JAVA_OPTIONS}, which also reaches the daemon and every
     * Maven run.
     * <p>
     * Split on whitespace and on {@code |}. Whitespace matches
     * {@code vaadin.dev.mavenArgs}; the {@code |} is there because the CLI
     * splits {@code VAADIN_DEV_DAEMON_OPTS} on whitespace itself, without
     * honouring quotes, so a value that comes that way can hold several flags
     * only as {@code -Xmx2g|--add-exports=java.base/x=ALL-UNNAMED}. A comma
     * would not do, being part of {@code --add-exports} targets. Either way an
     * argument cannot contain a space, and no flag this is for does. A flag
     * that needs a literal {@code |} has to come through {@code --jvm-args},
     * which carries each flag as given.
     * <p>
     * Nothing stops these from overriding a flag the loop needs; they are
     * applied as given.
     *
     * @return the flags, empty when the property is not set
     */
    static List<String> readConfiguredJvmFlags() {
        String configured = System.getProperty(JVM_ARGS_PROPERTY);
        if (configured == null || configured.isBlank()) {
            return List.of();
        }
        return JVM_ARGS_SEPARATOR.splitAsStream(configured)
                .filter(flag -> !flag.isEmpty()).toList();
    }

    /**
     * Sets the flags a {@code start} or {@code restart} asked for with
     * {@code --jvm-args}. They are added after
     * {@link #readConfiguredJvmFlags()} and kept for every later launch - a
     * plain {@code restart}, and an apply that escalates to one - until another
     * {@code --jvm-args} replaces them or the daemon shuts down. An app that
     * lost its {@code --add-exports} on the first escalated apply would fail in
     * a way that has nothing to do with the change being applied.
     *
     * @param flags
     *            the flags, empty to clear them
     */
    void requestJvmFlags(List<String> flags) {
        requestedJvmFlags.set(List.copyOf(flags));
    }

    /**
     * The flags last set by {@link #requestJvmFlags}.
     *
     * @return the flags, empty when none were asked for
     */
    List<String> requestedJvmFlags() {
        return requestedJvmFlags.get();
    }

    /**
     * The {@code -D} settings the application itself reads.
     */
    private List<String> systemProperties(int daemonPort, String token,
            String launchKind, Project resolved) {
        List<String> properties = new ArrayList<>();
        properties.add("-Dspring.devtools.restart.enabled=false");
        properties.add("-Dvaadin.launch-browser=false");
        properties.addAll(System.getProperties().stringPropertyNames().stream()
                .filter(Launch::forwardedToApp).sorted()
                .map(name -> "-D" + name + "=" + System.getProperty(name))
                .toList());
        properties.add("-Dvaadin.devloop.daemonPort=" + daemonPort);
        properties.add("-Dvaadin.devloop.token=" + token);
        // Why this JVM exists, for the usage statistics the app reports. Only
        // the daemon knows: a restart and an escalated apply are both just a
        // new process with the same three properties from inside the app.
        properties.add("-Dvaadin.devloop.launch=" + launchKind);
        // Where the connector reads the bytes of a class it is asked to
        // redefine. A list, in classpath order, because a change can land in
        // any in-loop module's output and the REDEFINE request carries only
        // binary names.
        properties.add(
                "-Dvaadin.devloop.classes=" + String.join(File.pathSeparator,
                        resolved.modules().stream()
                                .map(module -> module.classesDir().toString())
                                .toList()));
        return properties;
    }

    /**
     * Whether a property the daemon itself was started with is passed on to the
     * app JVM.
     * <p>
     * The point is that a developer can steer the app through
     * {@code VAADIN_DEV_DAEMON_OPTS} without the daemon needing to know each
     * option - {@code -Dvaadin.frontend.hotdeploy=true} to run Vite rather than
     * build a bundle, say. It is an allowlist rather than "forward everything"
     * because the daemon's own JVM carries a hundred properties of its own, and
     * handing the app {@code user.dir} or {@code java.class.path} from another
     * process would be actively wrong.
     * <p>
     * {@code spring.*} is forwarded whole rather than one key at a time. The
     * profile is the case that forces it - an application that only runs under
     * one is otherwise outside the loop entirely - but a datasource, a port or
     * a banner mode are the same kind of thing, and an allowlist that has to
     * grow a name per option is one that is always missing the option someone
     * needs. A property set this way lives as long as the daemon and appears in
     * no file, so it is for steering a local run; anything the project always
     * needs belongs in its own properties files.
     * <p>
     * {@link #LOOP_OWNED} is what cannot be forwarded, because those are put on
     * the app's command line above with the value the loop requires and the
     * forwarding runs after them - and for a repeated {@code -D} the last one
     * wins, so a forwarded copy overrides rather than duplicates. Spring's own
     * devtools restart is the one that matters: two things restarting the
     * application on their own schedules is what the transaction model exists
     * to prevent.
     * <p>
     * {@value #JVM_ARGS_PROPERTY} is held back as well: the app gets those
     * flags themselves, and a copy of the raw value would only carry its
     * {@code |} separators into {@code MAVEN_OPTS}, where {@code mvn.cmd} reads
     * them as pipes.
     *
     * @param name
     *            a system property name
     * @return {@code true} if the app JVM is given it too
     */
    static boolean forwardedToApp(String name) {
        if (LOOP_OWNED.contains(name) || JVM_ARGS_PROPERTY.equals(name)) {
            return false;
        }
        return name.startsWith("vaadin.") || name.startsWith("spring.");
    }

    /**
     * Properties the loop sets on the app itself, so a forwarded copy would
     * override the value it needs rather than merely repeat it. See
     * {@link #forwardedToApp}.
     */
    private static final Set<String> LOOP_OWNED = Set.of(
            "spring.devtools.restart.enabled", "vaadin.launch-browser",
            "vaadin.devloop.classes", "vaadin.devloop.launch");

    /** Minimal sink so provisioning progress reaches the client that asked. */
    interface Log {
        void line(String text);
    }
}
