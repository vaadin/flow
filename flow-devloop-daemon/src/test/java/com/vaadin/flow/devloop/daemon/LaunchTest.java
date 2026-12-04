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
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * Classpath membership is what decides whether a pom edit restarts the app.
 * Maven reorders a classpath for edits that change nothing about what is on it,
 * and restarting an app to hand it the same jars in a different sequence is
 * noise a developer cannot tell from a whim.
 */
class LaunchTest {

    private final List<String> properties = new ArrayList<>();

    @AfterEach
    void clearProperties() {
        properties.forEach(System::clearProperty);
    }

    @Test
    void membership_ignoresOrder() {
        assertEquals(Launch.membership(classpath("b.jar", "a.jar")),
                Launch.membership(classpath("a.jar", "b.jar")));
    }

    @Test
    void membership_ignoresDuplicates() {
        assertEquals(Launch.membership(classpath("a.jar")),
                Launch.membership(classpath("a.jar", "a.jar")));
    }

    @Test
    void membership_seesAnAddedEntry() {
        assertNotEquals(Launch.membership(classpath("a.jar")),
                Launch.membership(classpath("a.jar", "b.jar")));
    }

    @Test
    void forwardedToApp_carriesTheVaadinAndSpringNamespaces() {
        // VAADIN_DEV_DAEMON_OPTS is the only channel there is - the app is
        // launched with no program arguments - so anything a developer has to
        // set on the application has to come through here.
        assertTrue(Launch.forwardedToApp("spring.profiles.active"));
        assertTrue(Launch.forwardedToApp("spring.datasource.url"));
        assertTrue(Launch.forwardedToApp("spring.main.banner-mode"));
        // The steering case this allowlist already existed for.
        assertTrue(Launch.forwardedToApp("vaadin.frontend.hotdeploy"));
    }

    @Test
    void forwardedToApp_holdsBackWhatTheLoopItselfSets() {
        // These four are put on the app's command line with the value the loop
        // requires. The forwarding runs after them and a later -D wins, so a
        // forwarded copy does not merely duplicate - it overrides. For
        // devtools that would put Spring's own restart back in the ring
        // against the daemon, which is the one thing the loop cannot share.
        assertFalse(Launch.forwardedToApp("spring.devtools.restart.enabled"));
        assertFalse(Launch.forwardedToApp("vaadin.launch-browser"));
        assertFalse(Launch.forwardedToApp("vaadin.devloop.classes"));
        // And without this one, a developer who happened to set
        // VAADIN_DEV_DAEMON_OPTS="-Dvaadin.devloop.launch=apply" would have
        // every launch reported as an escalated apply.
        assertFalse(Launch.forwardedToApp("vaadin.devloop.launch"));
    }

    @Test
    void forwardedToApp_leavesTheDaemonsOwnJvmPropertiesBehind() {
        // Not "forward everything": these describe the daemon's process, and
        // another process's answers are worse than none.
        assertFalse(Launch.forwardedToApp("user.dir"));
        assertFalse(Launch.forwardedToApp("java.class.path"));
        assertFalse(Launch.forwardedToApp("os.name"));
    }

    @Test
    void forwardedToApp_holdsBackTheJvmArgsProperty() {
        // The app gets the flags themselves; a -D copy of the raw value would
        // only carry its | separators into MAVEN_OPTS.
        assertFalse(Launch.forwardedToApp(Launch.JVM_ARGS_PROPERTY));
    }

    @Test
    void configuredJvmFlags_isEmptyWhenUnset() {
        assertEquals(List.of(), Launch.readConfiguredJvmFlags());
        setProperty(Launch.JVM_ARGS_PROPERTY, "  ");
        assertEquals(List.of(), Launch.readConfiguredJvmFlags());
    }

    @Test
    void configuredJvmFlags_splitsOnWhitespace() {
        setProperty(Launch.JVM_ARGS_PROPERTY,
                " --add-exports java.base/jdk.internal.misc=ALL-UNNAMED\t-Xmx2g ");
        assertEquals(
                List.of("--add-exports",
                        "java.base/jdk.internal.misc=ALL-UNNAMED", "-Xmx2g"),
                Launch.readConfiguredJvmFlags());
    }

    @Test
    void configuredJvmFlags_splitsOnPipe() {
        // The CLI splits VAADIN_DEV_DAEMON_OPTS on whitespace without honouring
        // quotes, so through it several flags can only be joined with |. A
        // comma has to survive: it separates --add-exports targets.
        setProperty(Launch.JVM_ARGS_PROPERTY,
                "-Xmx2g|--add-exports=java.base/jdk.internal.misc=a,b||-XX:+UseZGC|");
        assertEquals(List.of("-Xmx2g",
                "--add-exports=java.base/jdk.internal.misc=a,b", "-XX:+UseZGC"),
                Launch.readConfiguredJvmFlags());
    }

    private static String classpath(String... entries) {
        return String.join(File.pathSeparator, entries);
    }

    @Test
    void projectIfResolved_isEmptyUntilOneHasBeenResolved(@TempDir Path repo)
            throws IOException {
        // The baseline an application's registration builds is taken from this,
        // on the thread answering that registration - so "nothing resolved
        // yet" has to be an answer it can give rather than a Maven run it
        // sets off. A caller that gets nothing here leaves the baseline to the
        // first apply, which is where resolving belongs.
        Files.createDirectories(
                repo.resolve("src").resolve("main").resolve("java"));
        Files.writeString(repo.resolve("pom.xml"), """
                <project>
                  <artifactId>app</artifactId>
                  <packaging>jar</packaging>
                </project>
                """);
        Launch launch = new Launch(Reactor.discover(repo, text -> {
        }), text -> {
        });

        assertTrue(launch.projectIfResolved().isEmpty());
        // Nor is anything launched, which leaves a classpath nothing can have
        // drifted from - answered without resolving either.
        assertTrue(launch.classpathDrift().isEmpty());
    }

    /**
     * Maven 4 resolves a module of a build aggregating the reactor from above
     * to its {@code target/classes}, so a directory on the classpath is not
     * necessarily one of the reactor's own modules - while a module the reactor
     * aggregates from beside its root still is, and so is one under the root
     * that the pom walk did not enumerate.
     */
    @Test
    void selectModules_takesOnlyTheReactorsOwnModules(@TempDir Path workspace)
            throws IOException {
        Path root = reactorFixture(workspace);
        List<String> log = new ArrayList<>();

        assertEquals(List.of("app", "lib", "unlisted", "shared"),
                selectedFromFixture(root.resolve("app"), workspace, log));
        assertEquals(1, log.size(), log::toString);
        assertTrue(
                log.get(0).startsWith("module "
                        + Reactor.real(workspace.resolve("outside"))
                        + " is on the classpath but not part of reactor"),
                log::toString);
    }

    /**
     * When discovery finds no aggregator the reactor is the application alone,
     * which says nothing about which classpath modules belong to the build, so
     * every one Maven put there stays in the loop.
     */
    @Test
    void selectModules_reactorOfOne_keepsEveryClasspathModule(
            @TempDir Path workspace) throws IOException {
        reactorFixture(workspace);
        Path app = module(workspace.resolve("standalone"), "standalone");

        assertEquals(
                List.of("standalone", "lib", "unlisted", "shared", "outside"),
                selectedFromFixture(app, workspace, new ArrayList<>()));
    }

    /**
     * The candidates and the root are resolved paths, so a classpath entry
     * spelled through a symlink must be resolved before it is matched.
     */
    @Test
    void selectModules_resolvesSymlinkedClasspathEntries(
            @TempDir Path workspace) throws IOException {
        Path root = reactorFixture(workspace);
        Path alias = Files.createSymbolicLink(workspace.resolve("alias"),
                workspace);

        assertEquals(List.of("app", "lib", "unlisted", "shared"),
                selectedFromFixture(root.resolve("app"), alias,
                        new ArrayList<>()));
    }

    /**
     * A reactor aggregating {@code app}, {@code lib} and {@code ../shared},
     * plus {@code unlisted} under its root but in no {@code <modules>}, and
     * {@code outside} beside it and aggregated by nothing.
     */
    private static Path reactorFixture(Path workspace) throws IOException {
        Path root = workspace.resolve("fixture");
        Files.createDirectories(root);
        Files.writeString(root.resolve("pom.xml"), """
                <project>
                  <artifactId>fixture</artifactId>
                  <packaging>pom</packaging>
                  <modules>
                    <module>app</module>
                    <module>lib</module>
                    <module>../shared</module>
                  </modules>
                </project>
                """);
        module(root.resolve("app"), "app");
        module(root.resolve("lib"), "lib");
        module(root.resolve("unlisted"), "unlisted");
        module(workspace.resolve("shared"), "shared");
        module(workspace.resolve("outside"), "outside");
        return root;
    }

    /**
     * The modules selected for {@code app} from the fixture's output
     * directories, with the classpath entries spelled under {@code entryBase}
     * instead of the real workspace and the launch's log lines added to
     * {@code log}.
     */
    private static List<String> selectedFromFixture(Path app, Path entryBase,
            List<String> log) {
        Launch launch = new Launch(Reactor.discover(app, text -> {
        }), log::add);
        List<String> entries = Stream
                .of("fixture/lib", "fixture/unlisted", "shared", "outside")
                .map(dir -> entryBase.resolve(dir).resolve("target")
                        .resolve("classes").toString())
                .toList();
        return launch.selectModules(entries).stream()
                .map(Reactor.Module::artifactId).toList();
    }

    private static Path module(Path dir, String artifactId) throws IOException {
        Files.createDirectories(
                dir.resolve("src").resolve("main").resolve("java"));
        Files.createDirectories(dir.resolve("target").resolve("classes"));
        Files.writeString(dir.resolve("pom.xml"), """
                <project>
                  <artifactId>%s</artifactId>
                  <packaging>jar</packaging>
                </project>
                """.formatted(artifactId));
        return dir;
    }

    /**
     * {@code disabledPlugins} only ever reached the system class loader: every
     * other loader's configuration re-reads the empty {@code disabledPlugins=}
     * bundled in HotswapAgent's jar, which shadows the system property. So a
     * container's own loaders kept JacksonPlugin, and its patch deadlocked
     * Payara Micro's boot against Hazelcast's bootstrap. The global key is the
     * one every loader consults.
     */
    @Test
    void jvmFlags_disableHotswapAgentPluginsForEveryClassLoader(
            @TempDir Path repo) throws IOException {
        List<String> flags = launchWithAgents(repo).jvmFlags(text -> {
        });

        String prefix = "-Dhotswapagent.disablePlugin=";
        List<String> disabled = flags.stream()
                .filter(flag -> flag.startsWith(prefix))
                .flatMap(flag -> Stream
                        .of(flag.substring(prefix.length()).split(",")))
                .toList();
        assertTrue(disabled.contains("JacksonPlugin"), flags.toString());
        assertTrue(disabled.contains("Vaadin"), flags.toString());
        assertTrue(
                flags.stream().noneMatch(
                        flag -> flag.startsWith("-DdisabledPlugins=")),
                flags.toString());
    }

    /**
     * The app JVM gets every package the IntelliJ and VS Code plugins open for
     * a HotswapAgent launch, so code that hot reloads from the IDE also hot
     * reloads under the dev loop. jdk.internal.loader is the one a failure was
     * traced to: HotswapAgent's ProxyPlugin regenerates the JDK proxy class of
     * a redefined interface through it. Without it, a method added to such an
     * interface by an apply --no-restart throws AbstractMethodError on the
     * proxy until a manual restart; a plain apply restarts the app instead.
     */
    @ParameterizedTest
    @ValueSource(strings = { "java.base/sun.nio.ch", "java.base/java.lang",
            "java.base/java.lang.reflect", "java.base/java.io",
            "java.base/sun.security.action", "java.desktop/java.beans",
            "java.desktop/com.sun.beans",
            "java.desktop/com.sun.beans.introspect",
            "java.desktop/com.sun.beans.util",
            "java.base/jdk.internal.loader" })
    void jvmFlags_openWhatTheIdePluginsOpen(String target, @TempDir Path repo)
            throws IOException {
        List<String> flags = launchWithAgents(repo).jvmFlags(text -> {
        });

        int open = flags.indexOf(target + "=ALL-UNNAMED");
        assertTrue(open > 0, flags.toString());
        assertEquals("--add-opens", flags.get(open - 1), flags.toString());
    }

    /**
     * java.net stays out of the flags every launch gets, forked servers
     * included: with it, HotswapAgent swaps URLClassLoader.ucp, which breaks a
     * WildFly boot. Only the embedded runtime adds it, in its own extra flags.
     */
    @Test
    void jvmFlags_doNotOpenJavaNet(@TempDir Path repo) throws IOException {
        List<String> flags = launchWithAgents(repo).jvmFlags(text -> {
        });

        assertFalse(
                flags.stream().anyMatch(
                        flag -> flag.startsWith("java.base/java.net=")),
                flags.toString());
    }

    /**
     * The developer's flags come after the loop's and the runtime's, the
     * property's before those of {@code --jvm-args}, because the JVM lets the
     * last of a repeated flag win.
     */
    @Test
    void composeJvmFlags_putsTheDevelopersFlagsLast(@TempDir Path repo)
            throws IOException {
        Launch launch = launchWithAgents(repo);
        setProperty(Launch.JVM_ARGS_PROPERTY, "-Xmx1g|-Dfrom=property");
        launch.requestJvmFlags(List.of("-Xmx2g", "-Dfrom=command-line"));

        List<String> flags = launch.composeJvmFlags(text -> {
        }, List.of("-Druntime=extra"));

        List<String> own = launch.jvmFlags(text -> {
        });
        assertEquals(own, flags.subList(0, own.size()), flags.toString());
        assertEquals(
                List.of("-Druntime=extra", "-Xmx1g", "-Dfrom=property",
                        "-Xmx2g", "-Dfrom=command-line"),
                flags.subList(own.size(), flags.size()));
    }

    private Launch launchWithAgents(Path repo) throws IOException {
        Files.writeString(repo.resolve("pom.xml"), """
                <project>
                  <artifactId>app</artifactId>
                  <packaging>jar</packaging>
                </project>
                """);
        Path jar = Files.writeString(repo.resolve("ha.jar"), "");
        setProperty(HotswapAgentJar.OVERRIDE_PROPERTY, jar.toString());
        setProperty("vaadin.dev.agentJar", jar.toString());
        setProperty("vaadin.dev.javaHome", System.getProperty("java.home"));
        return new Launch(Reactor.discover(repo, text -> {
        }), text -> {
        });
    }

    /**
     * Sources changed while no daemon was watching - a checkout, a pull - have
     * to be built before a launch, or the application runs the classes of an
     * earlier build.
     */
    @Test
    @DisabledOnOs(OS.WINDOWS)
    void catchUpSources_buildsOnceForAnEditedOrAddedSource(@TempDir Path repo)
            throws IOException {
        Launch launch = appWithSources(repo);
        Path runs = fakeMaven(repo, 0);
        Reactor.Module app = Reactor.Module.of(repo, "app");
        writeSource(app, "Current", 1_000);
        writeClass(app, "Current", 2_000);
        writeSource(app, "Same", 2_000);
        writeClass(app, "Same", 2_000);
        // javac writes no class for a package without annotations.
        writeSource(app, "package-info", 1_000);
        Launch.Project project = project(app);

        launch.catchUpSources(project, false, text -> {
        });
        assertEquals(0, runs(runs), "nothing was behind, so no build");

        writeSource(app, "Edited", 3_000);
        writeClass(app, "Edited", 2_000);
        List<String> progress = new ArrayList<>();
        launch.catchUpSources(project, false, progress::add);
        assertEquals(1, runs(runs));
        assertTrue(progress.get(0).contains("src/main/java/app/Edited.java"),
                () -> "progress: " + progress);

        // The class is still older, as a build may leave it - for a source
        // dated in the future, or one that declares no class of its name.
        launch.catchUpSources(project, false, text -> {
        });
        assertEquals(1, runs(runs), "a source built for once is not again");

        writeSource(app, "Added", 4_000);
        launch.catchUpSources(project, false, text -> {
        });
        assertEquals(2, runs(runs));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void catchUpSources_sourceDeletedSinceTheLastLaunch_buildsAndRemovesItsClasses(
            @TempDir Path repo) throws IOException {
        Launch launch = appWithSources(repo);
        Path runs = fakeMaven(repo, 0);
        Reactor.Module app = Reactor.Module.of(repo, "app");
        writeSource(app, "About", 1_000);
        writeClass(app, "About", 2_000);
        writeClass(app, "About$Content", 2_000);
        writeSource(app, "Kept", 1_000);
        writeClass(app, "Kept", 2_000);
        Launch.Project project = project(app);
        launch.catchUpSources(project, false, text -> {
        });

        Files.delete(sourceOf(app, "About"));
        launch.catchUpSources(project, false, text -> {
        });

        // A class an apply wrote is not one Maven's incremental build knows
        // to delete, so the launch removes what the build left.
        assertEquals(1, runs(runs));
        assertFalse(Files.exists(app.artifactFor(sourceOf(app, "About"))));
        assertFalse(
                Files.exists(app.artifactFor(sourceOf(app, "About$Content"))));
        assertTrue(Files.exists(app.artifactFor(sourceOf(app, "Kept"))));

        launch.catchUpSources(project, false, text -> {
        });
        assertEquals(1, runs(runs));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void catchUpSources_deletedSource_keepsAClassTheBuildWroteUnderItsName(
            @TempDir Path repo) throws IOException {
        // Another source of the package may declare the class the deleted one
        // did, and then the class file is the build's own, not a leftover.
        Launch launch = appWithSources(repo);
        Reactor.Module app = Reactor.Module.of(repo, "app");
        writeSource(app, "About", 1_000);
        writeClass(app, "About", 2_000);
        Path about = app.artifactFor(sourceOf(app, "About"));
        Launch.Project project = project(app);
        launch.catchUpSources(project, false, text -> {
        });
        Files.delete(sourceOf(app, "About"));
        fakeMaven(repo, 0, "touch '" + about + "'");

        launch.catchUpSources(project, false, text -> {
        });

        assertTrue(Files.exists(about));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void catchUpSources_deletedSourceWhoseClassIsGone_doesNotBuild(
            @TempDir Path repo) throws IOException {
        // What an apply leaves behind when it removed the class of a deleted
        // source; building again for it would only slow the next restart.
        Launch launch = appWithSources(repo);
        Path runs = fakeMaven(repo, 0);
        Reactor.Module app = Reactor.Module.of(repo, "app");
        writeSource(app, "About", 1_000);
        writeClass(app, "About", 2_000);
        Launch.Project project = project(app);
        launch.catchUpSources(project, false, text -> {
        });

        Files.delete(app.artifactFor(sourceOf(app, "About")));
        Files.delete(sourceOf(app, "About"));
        launch.catchUpSources(project, false, text -> {
        });

        assertEquals(0, runs(runs));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void catchUpSources_failedBuild_triesAgainOnStartOrOnceASourceOrPomMoves(
            @TempDir Path repo) throws IOException {
        Launch launch = appWithSources(repo);
        Reactor.Module app = Reactor.Module.of(repo, "app");
        writeSource(app, "About", 1_000);
        writeClass(app, "About", 2_000);
        Launch.Project project = project(app);
        launch.catchUpSources(project, false, text -> {
        });
        Files.delete(sourceOf(app, "About"));
        Path runs = fakeMaven(repo, 1);

        List<String> progress = new ArrayList<>();
        launch.catchUpSources(project, false, progress::add);
        assertTrue(
                progress.stream()
                        .anyMatch(line -> line.startsWith(
                                "WARNING: building the sources failed")),
                () -> "progress: " + progress);
        assertTrue(Files.exists(app.artifactFor(sourceOf(app, "About"))),
                "nothing is removed on the strength of a failed build");
        // Offline only: going online cannot fix a compile error.
        assertEquals(1, runs(runs));

        // Nothing moved, so a restart does not run the build that failed.
        launch.catchUpSources(project, false, text -> {
        });
        assertEquals(1, runs(runs));

        // A start does: the failure may have had a cause that is gone now.
        launch.catchUpSources(project, true, text -> {
        });
        assertEquals(2, runs(runs));

        Files.setLastModifiedTime(repo.resolve("pom.xml"),
                FileTime.fromMillis(5_000));
        launch.catchUpSources(project, false, text -> {
        });
        assertEquals(3, runs(runs));

        fakeMaven(repo, 0);
        writeSource(app, "Fixed", 3_000);
        launch.catchUpSources(project, false, text -> {
        });
        assertEquals(4, runs(runs));
        assertFalse(Files.exists(app.artifactFor(sourceOf(app, "About"))));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void catchUpSources_classesThatCannotBeRemoved_recordsTheLaunchAnyway(
            @TempDir Path repo) throws IOException {
        Launch launch = appWithSources(repo);
        Path runs = fakeMaven(repo, 0);
        Reactor.Module app = Reactor.Module.of(repo, "app");
        writeSource(app, "About", 1_000);
        writeClass(app, "About", 2_000);
        Launch.Project project = project(app);
        launch.catchUpSources(project, false, text -> {
        });
        Files.delete(sourceOf(app, "About"));
        Path classes = app.artifactFor(sourceOf(app, "About")).getParent();
        assertTrue(classes.toFile().setWritable(false));
        try {
            // Root deletes from a read-only directory all the same.
            assumeFalse(Files.isWritable(classes));
            List<String> progress = new ArrayList<>();
            launch.catchUpSources(project, false, progress::add);
            assertTrue(
                    progress.stream()
                            .anyMatch(line -> line.startsWith(
                                    "WARNING: could not remove the classes")),
                    () -> "progress: " + progress);
            assertFalse(
                    progress.stream()
                            .anyMatch(line -> line
                                    .contains("building the sources failed")),
                    () -> "progress: " + progress);

            // Building again would not remove them either.
            launch.catchUpSources(project, false, text -> {
            });
            assertEquals(1, runs(runs));
        } finally {
            classes.toFile().setWritable(true);
        }
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void catchUpSources_sourceAnApplyCompiledThenDeleted_removesItsClass(
            @TempDir Path repo) throws IOException {
        // A view added during a session goes live without a restart, so no
        // launch records it; a later branch switch that drops it must still
        // take its route away.
        Launch launch = appWithSources(repo);
        Path runs = fakeMaven(repo, 0);
        Reactor.Module app = Reactor.Module.of(repo, "app");
        writeSource(app, "Kept", 1_000);
        writeClass(app, "Kept", 2_000);
        Launch.Project project = project(app);
        launch.catchUpSources(project, false, text -> {
        });

        writeSource(app, "About", 3_000);
        writeClass(app, "About", 4_000);
        launch.recordCompiledSources(List.of(sourceOf(app, "About")));
        Files.delete(sourceOf(app, "About"));
        launch.catchUpSources(project, false, text -> {
        });

        assertEquals(1, runs(runs));
        assertFalse(Files.exists(app.artifactFor(sourceOf(app, "About"))));
        assertTrue(Files.exists(app.artifactFor(sourceOf(app, "Kept"))));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void catchUpSources_keepsASourceAnApplyRecordedDuringTheBuild(
            @TempDir Path repo) throws IOException {
        // A restart is not serialized with an apply, so one can record a new
        // source while the launch is building from a walk that predates it.
        Launch launch = appWithSources(repo);
        Reactor.Module app = Reactor.Module.of(repo, "app");
        writeSource(app, "Kept", 1_000);
        writeClass(app, "Kept", 2_000);
        Launch.Project project = project(app);
        launch.catchUpSources(project, false, text -> {
        });
        Path about = sourceOf(app, "About");
        Path runs = fakeMaven(repo, 0,
                "printf 'package app;' > '" + about + "'\n"
                        + "printf '%s\\t1000\\n' '" + about + "' >> '"
                        + repo.resolve("target/devloop/sources.txt") + "'");
        writeSource(app, "Kept", 3_000);

        launch.catchUpSources(project, false, text -> {
        });
        assertEquals(1, runs(runs));
        fakeMaven(repo, 0);
        writeClass(app, "About", 4_000);
        Files.delete(about);
        launch.catchUpSources(project, false, text -> {
        });

        assertEquals(2, runs(runs));
        assertFalse(Files.exists(app.artifactFor(about)));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void catchUpSources_waitsForTheCompileLock(@TempDir Path repo)
            throws Throwable {
        // An apply compiling into target/classes holds it; a restart's build
        // must not write the same class files at the same time.
        Launch launch = appWithSources(repo);
        Path runs = fakeMaven(repo, 0);
        Reactor.Module app = Reactor.Module.of(repo, "app");
        writeSource(app, "Edited", 3_000);
        writeClass(app, "Edited", 2_000);
        Launch.Project project = project(app);

        whileQueuedOn(launch.compileLock(),
                () -> launch.catchUpSources(project, false, text -> {
                }), () -> assertEquals(0, runs(runs)));

        assertEquals(1, runs(runs));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void project_resolvesUnderTheCompileLock(@TempDir Path repo)
            throws Throwable {
        // The resolve compiles into target/classes too.
        Launch launch = appWithSources(repo);
        Reactor.Module app = Reactor.Module.of(repo, "app");
        Path runs = fakeMaven(repo, 0, "mkdir -p target/devloop && echo '"
                + app.classesDir() + "' > target/devloop/cp.txt");

        whileQueuedOn(launch.compileLock(), () -> launch.project(text -> {
        }), () -> assertEquals(0, runs(runs)));

        assertEquals(1, runs(runs));
    }

    /**
     * Runs the call on another thread while holding the lock, checks once it
     * waits for it, then lets it go and rethrows whatever it threw.
     */
    static void whileQueuedOn(ReentrantLock lock, Runnable call,
            Executable whileQueued) throws Throwable {
        FutureTask<Void> task = new FutureTask<>(call, null);
        lock.lock();
        try {
            Thread thread = Thread.ofVirtual().start(task);
            long deadline = System.nanoTime() + 10_000_000_000L;
            while (!lock.hasQueuedThread(thread)) {
                assertFalse(task.isDone(), "the call never took the lock");
                assertTrue(System.nanoTime() < deadline,
                        "the call never waited for the lock");
                Thread.onSpinWait();
            }
            whileQueued.execute();
        } finally {
            lock.unlock();
        }
        task.get(30, TimeUnit.SECONDS);
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void catchUpSources_buildDoesNotResolve_doesNotBuild(@TempDir Path repo)
            throws IOException {
        Launch launch = appWithSources(repo);
        Reactor.Module app = Reactor.Module.of(repo, "app");
        fakeMaven(repo, 0, "mkdir -p target/devloop && echo '"
                + app.classesDir() + "' > target/devloop/cp.txt");
        Launch.Project project = launch.project(text -> {
        });
        Files.setLastModifiedTime(repo.resolve("pom.xml"),
                FileTime.fromMillis(System.currentTimeMillis() + 10_000));
        Path runs = fakeMaven(repo, 1);
        launch.project(text -> {
        });
        assertTrue(launch.resolutionError().isPresent());
        long resolveRuns = runs(runs);
        writeSource(app, "Edited", 3_000);
        writeClass(app, "Edited", 2_000);

        launch.catchUpSources(project, false, text -> {
        });

        assertEquals(resolveRuns, runs(runs),
                "a build of poms that do not resolve fails too");
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void invocation_buildsSourcesThatAreAheadOfTheirClasses(@TempDir Path repo)
            throws IOException {
        Launch launch = appWithSources(repo);
        Reactor.Module app = Reactor.Module.of(repo, "app");
        Path runs = fakeMaven(repo, 0, "mkdir -p target/devloop && echo '"
                + app.classesDir() + "' > target/devloop/cp.txt");
        writeSource(app, "Edited", 3_000);
        writeClass(app, "Edited", 2_000);

        // The fake Maven writes no model to tell how this project starts, so
        // the launch fails once the build has run - which is all this checks.
        assertThrows(IOException.class,
                () -> launch.invocation(0, "token", "start", text -> {
                }));

        // Once to resolve, once to catch up with the edited source.
        assertEquals(2, runs(runs));
    }

    private Launch appWithSources(Path repo) throws IOException {
        Files.writeString(repo.resolve("pom.xml"), """
                <project>
                  <artifactId>app</artifactId>
                  <packaging>jar</packaging>
                </project>
                """);
        return new Launch(Reactor.discover(repo, text -> {
        }), text -> {
        });
    }

    private Path fakeMaven(Path repo, int exitCode) throws IOException {
        return fakeMaven(repo, exitCode, "");
    }

    /**
     * A Maven that records each run, runs the given shell command and exits
     * with the given code.
     */
    private Path fakeMaven(Path repo, int exitCode, String command)
            throws IOException {
        Path runs = repo.resolve("maven-runs");
        Path script = repo.resolve("fake-mvn-" + exitCode);
        Files.writeString(script, "#!/bin/sh\necho run >> '" + runs + "'\n"
                + command + "\nexit " + exitCode + "\n");
        assertTrue(script.toFile().setExecutable(true));
        setProperty("vaadin.dev.maven", script.toString());
        return runs;
    }

    private static long runs(Path runs) throws IOException {
        return Files.exists(runs) ? Files.readAllLines(runs).size() : 0;
    }

    private static Path sourceOf(Reactor.Module app, String name) {
        return app.sourceDir().resolve("app").resolve(name + ".java");
    }

    private static Launch.Project project(Reactor.Module app) {
        return new Launch.Project(List.of(app), app.classesDir().toString(),
                Map.of(app.artifactId(), app.classesDir().toString()),
                OptionalInt.empty());
    }

    private static void writeSource(Reactor.Module app, String name,
            long modified) throws IOException {
        Path source = sourceOf(app, name);
        Files.createDirectories(source.getParent());
        Files.writeString(source, "package app;");
        Files.setLastModifiedTime(source, FileTime.fromMillis(modified));
    }

    private static void writeClass(Reactor.Module app, String name,
            long modified) throws IOException {
        Path artifact = app.artifactFor(sourceOf(app, name));
        Files.createDirectories(artifact.getParent());
        Files.write(artifact, new byte[0]);
        Files.setLastModifiedTime(artifact, FileTime.fromMillis(modified));
    }

    private void setProperty(String name, String value) {
        properties.add(name);
        System.setProperty(name, value);
    }
}
