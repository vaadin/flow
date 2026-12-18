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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Choosing the app JVM by name, as the daemon once did, gets both halves wrong:
 * a JBR too old for the project cannot run the application at all, and
 * {@code jbr-9} sorts above {@code jbr-21}. Every case here is one of those two
 * mistakes.
 */
class JvmTest {

    /**
     * The machine the tests pretend to run on, spelled as a JVM reports it so
     * that a {@code release} file's spelling has to be normalized to match.
     */
    private static final Jvm.Platform HOST = Jvm.Platform.of("Linux", "amd64",
            "glibc");

    @TempDir
    private Path jdks;

    @TempDir
    private Path userHome;

    private final List<String> logged = new ArrayList<>();

    @Test
    void featureOf_readsEveryShapeAVersionComesIn() {
        assertEquals(8, Jvm.featureOf("1.8.0_442").getAsInt());
        assertEquals(21, Jvm.featureOf("21.0.5").getAsInt());
        assertEquals(25, Jvm.featureOf("25").getAsInt());
        assertEquals(17, Jvm.featureOf("17-ea").getAsInt());
        // A directory name is the fallback for a home with no release file.
        assertEquals(21, Jvm.featureOf("jbr-21.0.5").getAsInt());
    }

    @Test
    void aJbrIsIdentifiedByItsImplementorRatherThanItsPath()
            throws IOException {
        Path jbr = jdk("some-runtime", "21.0.5", "JetBrains s.r.o.");
        Path plain = jdk("jbr-lookalike", "21.0.5", "Eclipse Adoptium");

        assertTrue(Jvm.describe(jbr).jbr());
        assertFalse(Jvm.describe(plain).jbr());
    }

    @Test
    void belowTheFloorIsNeverACandidate() throws IOException {
        jdk("jbr-17", "17.0.13", "JetBrains s.r.o.");
        jdk("corretto-8", "1.8.0_442", "Amazon.com Inc.");
        Path usable = jdk("temurin-21", "21.0.10", "Eclipse Adoptium");

        List<Jvm.Jdk> candidates = Jvm.candidates(homes(), HOST, logged::add);

        // A JBR that cannot load a class Flow compiled is worse than no JBR.
        assertEquals(List.of(usable),
                candidates.stream().map(Jvm.Jdk::home).toList());
    }

    @Test
    void aJbrAboveTheRequirementBeatsAnExactlyMatchingPlainJdk()
            throws IOException {
        Path jbr = jdk("jbr-25", "25.0.2", "JetBrains s.r.o.");
        jdk("temurin-21", "21.0.10", "Eclipse Adoptium");

        assertEquals(jbr, chosen(21).home());
    }

    @Test
    void aRequirementBelowTheFloorIsRaisedToIt() throws IOException {
        jdk("corretto-17", "17.0.13", "Amazon.com Inc.");
        Path jbr = jdk("jbr-25", "25.0.2", "JetBrains s.r.o.");

        // Flow needs 21 whatever a 17-target project's poms say.
        assertEquals(jbr, chosen(17).home());
    }

    @Test
    void aJbrBelowTheRequirementLosesToAJdkThatCanRunIt() throws IOException {
        jdk("jbr-21", "21.0.5", "JetBrains s.r.o.");
        Path temurin = jdk("temurin-25", "25.0.2", "Eclipse Adoptium");

        Jvm.Jdk pick = chosen(25);

        assertEquals(temurin, pick.home());
        assertFalse(pick.jbr());
    }

    @Test
    void withNothingDeclared_theNewestJbrWinsByVersionRatherThanByName()
            throws IOException {
        Path newest = jdk("jbr-21.0.10", "21.0.10", "JetBrains s.r.o.");
        jdk("jbr-21.0.6", "21.0.6", "JetBrains s.r.o.");

        // Sorted by name, 21.0.6 would come out above 21.0.10.
        assertEquals(newest, chosen(0).home());
    }

    @Test
    void aJdkBuiltForAnotherPlatformIsSkippedAndSaidSo() throws IOException {
        // From a macOS host or an x64 machine sharing its home directory.
        Path otherOs = jdk("jbrsdk-21.0.8-osx-x64", "21.0.8",
                "JetBrains s.r.o.", "Darwin", "x86_64");
        Path otherArch = jdk("jbrsdk-21.0.9-linux-aarch64", "21.0.9",
                "JetBrains s.r.o.", "Linux", "aarch64");
        // Spelled as the release file has it, not as the JVM reports it.
        Path linux = jdk("jbrsdk-25.0.1-linux-x64", "25.0.1",
                "JetBrains s.r.o.", "Linux", "x86_64");
        // An Alpine build cannot find its dynamic loader on a glibc system.
        Path otherLibc = jdk("temurin-24-alpine", "24.0.1", "Eclipse Adoptium",
                "Linux", "x86_64", "musl");
        Path sameLibc = jdk("temurin-22", "22.0.2", "Eclipse Adoptium", "Linux",
                "x86_64", "gnu");
        // A release file that does not say is no reason to drop a JDK.
        Path unknown = jdk("temurin-23", "23.0.2", "Eclipse Adoptium");

        List<Jvm.Jdk> candidates = Jvm.candidates(homes(), HOST, logged::add);

        assertEquals(
                List.of(linux, sameLibc, unknown).stream().sorted().toList(),
                candidates.stream().map(Jvm.Jdk::home).sorted().toList());
        for (String skipped : List.of(otherOs + ": built for macos x86_64",
                otherArch + ": built for linux aarch64",
                otherLibc + ": built for linux x86_64 musl")) {
            assertTrue(logged.stream().anyMatch(line -> line.contains(skipped)),
                    () -> "expected " + skipped + " in " + logged);
        }
    }

    @Test
    void onlyAnArchitectureTheHardwareEmulatesStillRuns() {
        // Rosetta 2 on Apple silicon, and x64 emulation on Windows on Arm.
        assertTrue(Jvm.Platform.of("Darwin", "x86_64")
                .runsOn(Jvm.Platform.of("Mac OS X", "aarch64")));
        assertTrue(Jvm.Platform.of("Windows", "x86_64")
                .runsOn(Jvm.Platform.of("Windows 11", "aarch64")));
        assertTrue(Jvm.Platform.of("Windows", "i686")
                .runsOn(Jvm.Platform.of("Windows 11", "amd64")));
        assertTrue(Jvm.Platform.of("Windows", "i686")
                .runsOn(Jvm.Platform.of("Windows 11", "aarch64")));
        // Linux emulates nothing.
        assertFalse(Jvm.Platform.of("Linux", "x86_64")
                .runsOn(Jvm.Platform.of("Linux", "aarch64")));
        // x86_64 hardware runs no arm64 code.
        assertFalse(Jvm.Platform.of("Darwin", "aarch64")
                .runsOn(Jvm.Platform.of("Mac OS X", "x86_64")));
        assertFalse(Jvm.Platform.of("Windows", "aarch64")
                .runsOn(Jvm.Platform.of("Windows 11", "amd64")));
    }

    @Test
    void theHostArchitectureIsTheHardwaresNotTheEmulatedDaemons() {
        Map<String, String> none = Map.of();
        // A daemon under Rosetta 2 reports x86_64.
        assertEquals("aarch64", Jvm.Platform.hardwareArch(
                Jvm.Platform.of("Mac OS X", "x86_64"), none::get, () -> true));
        assertEquals("x86_64", Jvm.Platform.hardwareArch(
                Jvm.Platform.of("Mac OS X", "x86_64"), none::get, () -> false));
        // An emulated x64 process on Windows on Arm.
        Map<String, String> armWindows = Map.of("PROCESSOR_IDENTIFIER",
                "ARMv8 (64-bit) Family 8 Model D4B Revision 0, Qualcomm");
        assertEquals("aarch64",
                Jvm.Platform.hardwareArch(
                        Jvm.Platform.of("Windows 11", "amd64"), armWindows::get,
                        () -> false));
        // A 32-bit process on 64-bit Windows.
        Map<String, String> wow64 = Map.of("PROCESSOR_ARCHITEW6432", "AMD64",
                "PROCESSOR_IDENTIFIER", "Intel64 Family 6 Model 154");
        assertEquals("x86_64", Jvm.Platform.hardwareArch(
                Jvm.Platform.of("Windows 11", "x86"), wow64::get, () -> false));
        // Native x64 Windows; the Mac check is asked on macOS only.
        Map<String, String> intelWindows = Map.of("PROCESSOR_IDENTIFIER",
                "Intel64 Family 6 Model 154");
        assertEquals("x86_64",
                Jvm.Platform.hardwareArch(
                        Jvm.Platform.of("Windows 11", "amd64"),
                        intelWindows::get, () -> true));
        assertEquals("x86_64", Jvm.Platform.hardwareArch(
                Jvm.Platform.of("Linux", "amd64"), none::get, () -> true));
    }

    @Test
    void theHostCLibraryFromTheReleaseFileWinsOverTheLoader(@TempDir Path root)
            throws IOException {
        Files.createDirectories(root.resolve("lib"));
        Files.writeString(root.resolve("lib").resolve("ld-musl-x86_64.so.1"),
                "");
        Map<String, String> none = Map.of();
        assertEquals(Jvm.Platform.of("Linux", "x86_64", "gnu"),
                Jvm.Platform.host(Jvm.Platform.of("Linux", "amd64", "gnu"),
                        none::get, () -> false, root));
        assertEquals(Jvm.Platform.of("Linux", "x86_64", "musl"),
                Jvm.Platform.host(Jvm.Platform.of("Linux", "amd64"), none::get,
                        () -> false, root));
    }

    @Test
    void theHostCLibraryIsKnownOnlyFromAnUnambiguousLoader(@TempDir Path root)
            throws IOException {
        assertNull(Jvm.Platform.loaderLibc("linux", root));
        Files.createDirectories(root.resolve("lib"));
        Files.writeString(root.resolve("lib").resolve("ld-musl-x86_64.so.1"),
                "");
        assertEquals("musl", Jvm.Platform.loaderLibc("linux", root));
        assertNull(Jvm.Platform.loaderLibc("macos", root));
        // A glibc system with the musl package installed.
        Files.createDirectories(root.resolve("lib64"));
        Files.writeString(root.resolve("lib64").resolve("ld-linux-x86-64.so.2"),
                "");
        assertNull(Jvm.Platform.loaderLibc("linux", root));
        Files.delete(root.resolve("lib").resolve("ld-musl-x86_64.so.1"));
        assertEquals("gnu", Jvm.Platform.loaderLibc("linux", root));
    }

    @Test
    void anOverriddenHomeForAnotherPlatformIsKeptButWarnedAbout()
            throws IOException {
        Path home = jdk("jbr-sparc", "21.0.4", "JetBrains s.r.o.", "SunOS",
                "sparcv9");
        String original = System.getProperty("vaadin.dev.javaHome");
        System.setProperty("vaadin.dev.javaHome", home.toString());
        try {
            // The developer asked for it, so it is launched regardless.
            assertEquals(home, chosen(21).home());
        } finally {
            if (original == null) {
                System.clearProperty("vaadin.dev.javaHome");
            } else {
                System.setProperty("vaadin.dev.javaHome", original);
            }
        }
        assertTrue(
                logged.stream()
                        .anyMatch(line -> line.startsWith("WARNING")
                                && line.contains("sunos sparcv9")),
                () -> "expected a platform warning: " + logged);
    }

    @Test
    void aJdkInstalledAsAMacOsBundleIsFoundThroughItsHome() throws IOException {
        Path home = jdk("jbrsdk-21.0.11.jdk/Contents/Home", "21.0.11",
                "JetBrains s.r.o.");

        List<Jvm.Jdk> candidates = Jvm.candidates(homes(), HOST, logged::add);

        // homes() lists the bundle root, which has neither the launcher nor the
        // release file - so the JBR a JetBrains IDE downloaded is only a
        // candidate if the home inside it is resolved.
        assertEquals(List.of(home),
                candidates.stream().map(Jvm.Jdk::home).toList());
        assertTrue(candidates.get(0).jbr());
    }

    @Test
    void aRuntimeTheVaadinIdePluginsInstalledIsLookedFor() throws IOException {
        Path fromJetBrains = Files
                .createDirectories(userHome.resolve(".jdks").resolve("jbr-25"));
        Path fromVaadin = Files.createDirectories(userHome.resolve(".vaadin")
                .resolve("jdk").resolve("jbr-25.0.2-osx-aarch64"));

        List<Path> homes = Jvm.homes(userHome);

        assertTrue(homes.contains(fromJetBrains),
                () -> "~/.jdks is what a JetBrains IDE downloads into: "
                        + homes);
        // The Vaadin plugins for IntelliJ IDEA, VS Code and Eclipse install
        // the JBR they offer to download here, so a developer who took that
        // offer has one and the loop must not run on a stock JDK anyway.
        assertTrue(homes.contains(fromVaadin),
                () -> "~/.vaadin/jdk is where Vaadin's own tooling installs a "
                        + "JetBrains Runtime: " + homes);
    }

    @Test
    void withNeitherInstallDirectory_nothingIsInvented() {
        // A machine with no ~/.jdks and no ~/.vaadin/jdk is the common case on
        // CI, and a missing directory must read as "no candidates here" rather
        // than fail the launch that is about to happen.
        List<Path> homes = Jvm.homes(userHome.resolve("no-such-home"));

        assertTrue(homes.stream().noneMatch(home -> home.startsWith(userHome)),
                () -> "only the environment should have contributed: " + homes);
    }

    @Test
    void theDefaultIsTheHomeTheJvmReports() throws IOException {
        // The no-argument overload is the one the daemon calls, so the
        // directories have to be resolved against the user's home rather than
        // against the working directory, which is wherever the CLI was run
        // from.
        Path planted = Files.createDirectories(
                userHome.resolve(".vaadin").resolve("jdk").resolve("jbr-25"));
        String original = System.getProperty("user.home");
        System.setProperty("user.home", userHome.toString());
        try {
            assertTrue(Jvm.homes().contains(planted),
                    () -> "expected " + planted + " among " + Jvm.homes());
        } finally {
            System.setProperty("user.home", original);
        }
    }

    /**
     * The chosen JVM for a requirement, or for none when {@code required} is 0,
     * over the temporary JDKs alone.
     */
    private Jvm.Jdk chosen(int required) throws IOException {
        Optional<Jvm.Requirement> requirement = required == 0 ? Optional.empty()
                : Optional.of(new Jvm.Requirement(required, "a test"));
        return Jvm.select(requirement,
                Jvm.candidates(homes(), HOST, logged::add), logged::add);
    }

    private List<Path> homes() throws IOException {
        try (var stream = Files.list(jdks)) {
            return stream.toList();
        }
    }

    /**
     * A JDK home as an installer leaves it: a launcher and a release file.
     * <p>
     * Returned canonical, because that is the spelling {@code candidates()}
     * reports: on macOS the temporary directory is reached through a symlink,
     * so comparing against the path as built here would compare
     * {@code /var/folders/...} with {@code /private/var/folders/...}.
     */
    private Path jdk(String name, String version, String implementor)
            throws IOException {
        return jdk(name, version, implementor, null, null, null);
    }

    /**
     * As {@link #jdk(String, String, String)}, with the platform the release
     * file names, which a {@code null} leaves out.
     */
    private Path jdk(String name, String version, String implementor,
            String osName, String osArch) throws IOException {
        return jdk(name, version, implementor, osName, osArch, null);
    }

    /**
     * As {@link #jdk(String, String, String, String, String)}, with the C
     * library the release file names, which a {@code null} leaves out.
     */
    private Path jdk(String name, String version, String implementor,
            String osName, String osArch, String libc) throws IOException {
        Path home = jdks.resolve(name);
        Files.createDirectories(home.resolve("bin"));
        Files.writeString(home.resolve("bin").resolve("java"), "");
        Files.writeString(home.resolve("bin").resolve("java.exe"), "");
        String release = "JAVA_VERSION=\"" + version + "\"\nIMPLEMENTOR=\""
                + implementor + "\"\n";
        if (osName != null) {
            release += "OS_NAME=\"" + osName + "\"\nOS_ARCH=\"" + osArch
                    + "\"\n";
        }
        if (libc != null) {
            release += "LIBC=\"" + libc + "\"\n";
        }
        Files.writeString(home.resolve("release"), release);
        return Reactor.real(home);
    }
}
