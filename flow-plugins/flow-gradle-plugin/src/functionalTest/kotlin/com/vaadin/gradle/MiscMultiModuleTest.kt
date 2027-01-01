/**
 *    Copyright 2000-2026 Vaadin Ltd
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.vaadin.flow.gradle

import com.vaadin.flow.internal.JacksonUtils
import com.vaadin.flow.internal.StringUtil
import com.vaadin.flow.server.InitParameters
import com.vaadin.flow.server.frontend.TaskUpdateSettingsFile
import org.gradle.testkit.runner.BuildResult
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.io.path.createTempDirectory
import kotlin.io.path.writeText
import kotlin.test.assertContains
import kotlin.test.expect
import org.gradle.testkit.runner.TaskOutcome

class MiscMultiModuleTest : AbstractGradleTest() {
    /**
     * Tests https://github.com/vaadin/vaadin-gradle-plugin/issues/38
     */
    @Test
    fun `vaadinPrepareFrontend waits for artifacts from dependent projects`() {
        testProject.settingsFile.writeText("include 'lib', 'web'")
        testProject.buildFile.writeText("""
            plugins {
                id 'java'
                id 'com.vaadin.flow' apply false
            }
            allprojects {
                repositories {
                    mavenLocal()
                    mavenCentral()
                    maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
                }
            }
            project(':lib') {
                apply plugin: 'java'
            }
            project(':web') {
                apply plugin: 'war'
                apply plugin: 'com.vaadin.flow'
                
                dependencies {
                    implementation project(':lib')
                    implementation("com.vaadin:flow:$flowVersion")
                    implementation("com.vaadin:flow-client:$flowVersion")
                }

                vaadin {
                    eagerServerLoad = false // test the vaadin{} block by changing some innocent property with limited side-effect
                }
            }
        """.trimIndent())
        testProject.newFolder("lib")
        testProject.newFolder("web")

        // the vaadinPrepareFrontend task would work erratically because of dependent jars not yet produced,
        // or it would blow up with FileNotFoundException straight away.
        testProject.build("web:vaadinPrepareFrontend")
    }

    /**
     * Tests that `vaadinPrepareFrontend` and `vaadinBuildFrontend` tasks are run only
     * on the `web` project.
     */
    @Test
    fun `vaadinBuildFrontend only runs on the web project`() {
        testProject.settingsFile.writeText("include 'lib', 'web'")
        testProject.buildFile.writeText("""
            plugins {
                id 'java'
                id 'com.vaadin.flow' apply false
            }
            allprojects {
                repositories {
                    mavenLocal()
                    mavenCentral()
                    maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
                }
            }
            project(':lib') {
                apply plugin: 'java'
            }
            project(':web') {
                apply plugin: 'war'
                apply plugin: 'com.vaadin.flow'
                
                dependencies {
                    implementation project(':lib')
                    implementation("com.vaadin:flow:$flowVersion")
                    implementation("com.vaadin:flow-client:$flowVersion")
                }

                vaadin {
                    eagerServerLoad = false // test the vaadin{} block by changing some innocent property with limited side-effect
                }
            }
        """.trimIndent())
        testProject.newFolder("lib")
        testProject.newFolder("web")

        val b: BuildResult = testProject.build("-Pvaadin.productionMode", "vaadinBuildFrontend", checkTasksSuccessful = false)
        b.expectTaskNotRan("web:vaadinPrepareFrontend")
        b.expectTaskSucceded("web:vaadinBuildFrontend")
        expect(null) { b.task(":lib:vaadinPrepareFrontend") }
        expect(null) { b.task(":lib:vaadinBuildFrontend") }
        expect(null) { b.task(":vaadinPrepareFrontend") }
        expect(null) { b.task(":vaadinBuildFrontend") }

        val tokenFile = File(testProject.dir, "web/build/${VaadinBuildFrontendTask.CACHED_BUILD_INFO_FILE}")
        val tokenFileContent = JacksonUtils.readTree(tokenFile.readText())
        expect("app-" + StringUtil.getHash("web",
            java.nio.charset.StandardCharsets.UTF_8
        )) { tokenFileContent.get(InitParameters.APPLICATION_IDENTIFIER).stringValue() }
    }

    @Test
    fun projectDependency_coldAndRelocatedBuilds_remainIncremental() {
        val buildCacheDir = createTempDirectory("junit-vaadin-gradle-buildcache").toFile()
        val buildCachePath = buildCacheDir.absolutePath.replace('\\', '/')

        testProject.settingsFile.writeText(
            """
            rootProject.name = 'multi-project-cache-test'
            include 'lib', 'web'
            buildCache {
                local {
                    directory = '$buildCachePath'
                }
            }
            """.trimIndent()
        )
        testProject.buildFile.writeText(
            """
            plugins {
                id 'java'
                id 'com.vaadin.flow' apply false
            }
            allprojects {
                repositories {
                    mavenLocal()
                    mavenCentral()
                    maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
                }
            }
            project(':lib') {
                apply plugin: 'java'
            }
            project(':web') {
                apply plugin: 'java'
                apply plugin: 'com.vaadin.flow'

                dependencies {
                    implementation project(':lib')
                    implementation("com.vaadin:flow:$flowVersion")
                    implementation("com.vaadin:flow-client:$flowVersion")
                }

                vaadin {
                    eagerServerLoad = false
                }
            }
            """.trimIndent()
        )
        testProject.newFile(
            "lib/src/main/java/example/Library.java",
            """
            package example;

            public class Library {
            }
            """.trimIndent()
        )
        testProject.newFolder("web/src/main/frontend")

        var relocated: TestProject? = null
        try {
            var result = testProject.build(
                "--build-cache", "--configuration-cache",
                "-Pvaadin.productionMode", "web:vaadinBuildFrontend"
            )
            assertContains(result.output, "Configuration cache entry stored")

            result = testProject.build(
                "--build-cache", "--configuration-cache",
                "-Pvaadin.productionMode", "web:vaadinBuildFrontend",
                checkTasksSuccessful = false
            )
            result.expectTaskOutcome(
                "web:vaadinBuildFrontend", TaskOutcome.UP_TO_DATE
            )
            assertContains(result.output, "Reusing configuration cache")

            relocated = TestProject()
            val excludedDirs = setOf("build", ".gradle", "node_modules")
            testProject.dir.walkTopDown()
                .onEnter { it.name !in excludedDirs }
                .filter { it.isFile }
                .forEach { source ->
                    val target = File(
                        relocated.dir,
                        source.relativeTo(testProject.dir).path
                    )
                    target.parentFile.mkdirs()
                    source.copyTo(target, overwrite = true)
                }

            result = relocated.build(
                "--build-cache", "--configuration-cache",
                "-Pvaadin.productionMode", "web:vaadinBuildFrontend",
                checkTasksSuccessful = false
            )
            result.expectTaskOutcome(
                "web:vaadinBuildFrontend", TaskOutcome.FROM_CACHE
            )
            assertContains(result.output, "Configuration cache entry stored")

            result = relocated.build(
                "--build-cache", "--configuration-cache",
                "-Pvaadin.productionMode", "web:vaadinBuildFrontend",
                checkTasksSuccessful = false
            )
            result.expectTaskOutcome(
                "web:vaadinBuildFrontend", TaskOutcome.UP_TO_DATE
            )
            assertContains(result.output, "Reusing configuration cache")
        } finally {
            relocated?.delete()
            buildCacheDir.deleteRecursively()
        }
    }

    /**
     * A sibling project's jar keeps its name when rebuilt, and a change to
     * its bytecode may keep its size too, yet the JavaScript of its
     * `@JsDefinition` classes goes into the bundle.
     */
    @Test
    fun `vaadinBuildFrontend reruns when sibling project jar content changes with the same size`() {
        testProject.settingsFile.writeText("include 'lib', 'web'")
        testProject.buildFile.writeText(
            """
            plugins {
                id 'java'
                id 'com.vaadin.flow' apply false
            }
            allprojects {
                repositories {
                    mavenLocal()
                    mavenCentral()
                    maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
                }
            }
            project(':lib') {
                apply plugin: 'java'
                dependencies {
                    compileOnly("com.vaadin:flow-server:$flowVersion")
                }
                // uncompressed entries, so that the jar size depends only on
                // the length of the content
                tasks.withType(Jar).configureEach {
                    entryCompression = ZipEntryCompression.STORED
                }
            }
            project(':web') {
                apply plugin: 'java'
                apply plugin: 'com.vaadin.flow'

                dependencies {
                    implementation project(':lib')
                    implementation("com.vaadin:flow:$flowVersion")
                }

                vaadin {
                    eagerServerLoad = false
                    // with the default off, the bundle may leave out
                    // JavaScript that the server can send as a string
                    contentSecurityPolicy = "strict"
                }
            }
            """.trimIndent()
        )
        val painter = testProject.newFile(
            "lib/src/main/java/example/Painter.java",
            painterSource("MARK-red")
        )
        // an optimized bundle only carries the definitions a route reaches
        testProject.newFile(
            "web/src/main/java/example/MainView.java",
            """
            package example;

            import com.vaadin.flow.component.html.Div;
            import com.vaadin.flow.router.Route;

            @Route("")
            public class MainView extends Div {
                void paint(Painter painter) {
                    painter.paint();
                }
            }
            """.trimIndent()
        )
        testProject.newFolder("web/src/main/frontend")
        val libJar = File(testProject.dir, "lib/build/libs/lib.jar")

        var result = testProject.build("-Pvaadin.productionMode", "web:vaadinBuildFrontend")
        result.expectTaskSucceded("web:vaadinBuildFrontend")
        expect(true) { bundleContains("web", "MARK-red") }
        val jarSize = libJar.length()

        painter.writeText(painterSource("MARK-tan"))
        result = testProject.build(
            "-Pvaadin.productionMode", "web:vaadinBuildFrontend",
            checkTasksSuccessful = false
        )
        expect(jarSize, "lib.jar size must not change") { libJar.length() }
        result.expectTaskSucceded("web:vaadinBuildFrontend")
        expect(true) { bundleContains("web", "MARK-tan") }
        expect(false) { bundleContains("web", "MARK-red") }
    }

    private fun painterSource(marker: String): String = """
        package example;

        import com.vaadin.flow.js.JsDefinition;
        import com.vaadin.flow.js.JsExpression;
        import com.vaadin.flow.js.JsInvokers;

        @JsDefinition
        public interface Painter extends JsInvokers {
            @JsExpression("window.__painterMarker = '$marker';")
            void paint();
        }
        """.trimIndent()

    private fun bundleContains(module: String, text: String): Boolean =
        File(testProject.dir, "$module/build/vaadin-build-frontend/META-INF/VAADIN/webapp/VAADIN/build")
            .walkTopDown()
            .filter { it.isFile && it.name.endsWith(".js") }
            .any { it.readText().contains(text) }

    @Test
    fun `vaadinBuildFrontend application identifier from custom project name`() {
        testProject.settingsFile.writeText("""
            include 'lib', 'web'
            project(':web').name = 'MY_APP_ID'
        """.trimIndent())
        testProject.buildFile.writeText("""
            plugins {
                id 'java'
                id 'com.vaadin.flow' apply false
            }
            allprojects {
                repositories {
                    mavenLocal()
                    mavenCentral()
                    maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
                }
            }
            project(':lib') {
                apply plugin: 'java'
            }
        """.trimIndent())
        testProject.newFolder("lib")
        val webFolder = testProject.newFolder("web")
        val webBuildFile = Files.createFile(webFolder.toPath().resolve("build.gradle"))
        webBuildFile.writeText("""
            apply plugin: 'war'
            apply plugin: 'com.vaadin.flow'
            
            dependencies {
                implementation project(':lib')
                implementation("com.vaadin:flow:$flowVersion")
                implementation("com.vaadin:flow-client:$flowVersion")
            }

            vaadin {
                eagerServerLoad = false // test the vaadin{} block by changing some innocent property with limited side-effect
            }
        """.trimIndent())

        val b: BuildResult = testProject.build("-Pvaadin.productionMode", "vaadinBuildFrontend", checkTasksSuccessful = false)
        b.expectTaskNotRan("MY_APP_ID:vaadinPrepareFrontend")
        b.expectTaskSucceded("MY_APP_ID:vaadinBuildFrontend")
        expect(null) { b.task(":lib:vaadinPrepareFrontend") }
        expect(null) { b.task(":lib:vaadinBuildFrontend") }
        expect(null) { b.task(":vaadinPrepareFrontend") }
        expect(null) { b.task(":vaadinBuildFrontend") }

        val tokenFile = File(testProject.dir, "web/build/${VaadinBuildFrontendTask.CACHED_BUILD_INFO_FILE}")
        val tokenFileContent = JacksonUtils.readTree(tokenFile.readText())
        expect("app-" + StringUtil.getHash("MY_APP_ID",
            java.nio.charset.StandardCharsets.UTF_8
        )) { tokenFileContent.get(InitParameters.APPLICATION_IDENTIFIER).stringValue() }
    }

    @Test
    fun `vaadinBuildFrontend application identifier from plugin configuration`() {
        testProject.settingsFile.writeText("include 'lib', 'web'")
        testProject.buildFile.writeText("""
            plugins {
                id 'java'
                id 'com.vaadin.flow' apply false
            }
            allprojects {
                repositories {
                    mavenLocal()
                    mavenCentral()
                    maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
                }
            }
            project(':lib') {
                apply plugin: 'java'
            }
        """.trimIndent())
        testProject.newFolder("lib")
        val webFolder = testProject.newFolder("web")
        val webBuildFile = Files.createFile(webFolder.toPath().resolve("build.gradle"))
        webBuildFile.writeText("""
            apply plugin: 'war'
            apply plugin: 'com.vaadin.flow'
            
            dependencies {
                implementation project(':lib')
                implementation("com.vaadin:flow:$flowVersion")
                implementation("com.vaadin:flow-client:$flowVersion")
            }

            vaadin {
                eagerServerLoad = false // test the vaadin{} block by changing some innocent property with limited side-effect
                applicationIdentifier = 'MY_APP_ID'
            }
        """.trimIndent())

        val b: BuildResult = testProject.build("-Pvaadin.productionMode", "vaadinBuildFrontend", checkTasksSuccessful = false)
        b.expectTaskNotRan("web:vaadinPrepareFrontend")
        b.expectTaskSucceded("web:vaadinBuildFrontend")
        expect(null) { b.task(":lib:vaadinPrepareFrontend") }
        expect(null) { b.task(":lib:vaadinBuildFrontend") }
        expect(null) { b.task(":vaadinPrepareFrontend") }
        expect(null) { b.task(":vaadinBuildFrontend") }

        val tokenFile = File(testProject.dir, "web/build/${VaadinBuildFrontendTask.CACHED_BUILD_INFO_FILE}")
        val tokenFileContent = JacksonUtils.readTree(tokenFile.readText())
        expect("MY_APP_ID") { tokenFileContent.get(InitParameters.APPLICATION_IDENTIFIER).stringValue() }
    }

    @Test
    fun testPrepareFrontend_configurationCache() {
        testProject.settingsFile.writeText("include 'lib', 'web'")
        testProject.buildFile.writeText("""
            plugins {
                id 'java'
                id 'com.vaadin.flow' apply false
            }
            allprojects {
                repositories {
                    mavenLocal()
                    mavenCentral()
                    maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
                }
            }
            project(':lib') {
                apply plugin: 'java'
            }
        """.trimIndent())
        testProject.newFolder("lib")
        val webFolder = testProject.newFolder("web")
        // Create frontend folder, that will otherwise be created by the first
        // execution of vaadinPrepareFrontend, invalidating the cache on the
        // second run
        webFolder.resolve("src/main/frontend").mkdirs()
        val webBuildFile = Files.createFile(webFolder.toPath().resolve("build.gradle"))
        webBuildFile.writeText("""
            apply plugin: 'war'
            apply plugin: 'com.vaadin.flow'
            
            dependencies {
                implementation project(':lib')
                implementation("com.vaadin:flow:$flowVersion")
                implementation("com.vaadin:flow-client:$flowVersion")
            }

            vaadin {
                eagerServerLoad = false // test the vaadin{} block by changing some innocent property with limited side-effect
                applicationIdentifier = 'MY_APP_ID'
            }
        """.trimIndent())

        val result = testProject.build("--configuration-cache", "vaadinPrepareFrontend", checkTasksSuccessful = false)
        result.expectTaskSucceded("web:vaadinPrepareFrontend")
        assertContains(result.output, "Calculating task graph as no cached configuration is available for tasks: vaadinPrepareFrontend")
        assertContains(result.output, "Configuration cache entry stored")

        val result2 = testProject.build("--configuration-cache", "vaadinPrepareFrontend", checkTasksSuccessful = false)
        result2.expectTaskOutcome("web:vaadinPrepareFrontend", TaskOutcome.UP_TO_DATE)
        assertContains(result2.output, "Reusing configuration cache")
    }

    /**
     * When the build directory is relocated outside the module project directory, the plugin must still write
     * vaadin-dev-server-settings.json into that build directory.
     */
    @Test
    fun `build dir relocated outside project dir writes settings into build dir`() {
        testProject.settingsFile.writeText("include 'web'")
        testProject.buildFile.writeText("""
            plugins {
                id 'java'
                id 'com.vaadin.flow' apply false
            }
            allprojects {
                repositories {
                    mavenLocal()
                    mavenCentral()
                    maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
                }
            }
            project(':web') {
                apply plugin: 'war'
                apply plugin: 'com.vaadin.flow'

                dependencies {
                    implementation("com.vaadin:flow:$flowVersion")
                    implementation("com.vaadin:flow-client:$flowVersion")
                }

                // Relocate the build dir outside the :web project dir (here a sibling of
                // the module, like builds that share one top-level build/ folder). The
                // resulting value is absolute and is not a sub-directory of projectDir.
                layout.buildDirectory = file("${'$'}{rootDir}/custom-build")

                vaadin {
                    eagerServerLoad = false
                }
            }
        """.trimIndent())
        testProject.newFolder("web")

        testProject.build("web:vaadinPrepareFrontend")

        // The settings file must be written into the relocated build dir...
        val settingsInBuildDir = File(testProject.dir,
                "custom-build/${TaskUpdateSettingsFile.DEV_SETTINGS_FILE}")
        expect(true, "$settingsInBuildDir should exist") { settingsInBuildDir.exists() }

        // ...and must not leak into a junk tree under the :web source directory.
        val leaked = File(testProject.dir, "web").walkTopDown()
                .filter { it.name == TaskUpdateSettingsFile.DEV_SETTINGS_FILE }
                .toList()
        expect(emptyList<File>(),
                "vaadin-dev-server-settings.json leaked under the web source dir: $leaked") { leaked }
    }

    /**
     * In development mode `vaadinPrepareFrontend` does not run, so there is no
     * `flow-build-info.json` telling the runtime where the project is and it
     * has to determine that from the classpath. The working directory of the
     * process must not be what decides it: an application started with the root
     * of the build as its working directory - what a run configuration in an
     * IDE typically does - has to prepare its frontend in the module being run
     * and not in the root project.
     *
     * https://github.com/vaadin/flow/issues/25630
     */
    @Test
    fun `dev mode project folder is the module folder, not the working directory`() {
        // The :web module is configured from the root project, so it has
        // no build script of its own
        testProject.settingsFile.writeText("include 'web'")
        testProject.buildFile.writeText("""
            plugins {
                id 'java'
                id 'com.vaadin.flow' apply false
            }
            allprojects {
                repositories {
                    mavenLocal()
                    mavenCentral()
                    maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
                }
            }
            project(':web') {
                apply plugin: 'java'
                apply plugin: 'com.vaadin.flow'

                dependencies {
                    implementation("com.vaadin:flow:$flowVersion")
                    implementation("com.vaadin:flow-client:$flowVersion")
                }

                tasks.register('printProjectFolder', JavaExec) {
                    classpath = sourceSets.main.runtimeClasspath
                    mainClass = 'example.PrintProjectFolder'
                    // Run from the root of the build instead of from the module
                    workingDir = rootProject.projectDir
                }
            }
        """.trimIndent())
        testProject.newFile("web/src/main/java/example/PrintProjectFolder.java", """
            package example;

            import com.vaadin.flow.server.AbstractConfiguration;

            public class PrintProjectFolder {
                public static void main(String[] args) throws Exception {
                    AbstractConfiguration configuration = new AbstractConfiguration() {
                        @Override
                        public boolean isProductionMode() {
                            return false;
                        }

                        @Override
                        public String getStringProperty(String name,
                                String defaultValue) {
                            return defaultValue;
                        }

                        @Override
                        public boolean getBooleanProperty(String name,
                                boolean defaultValue) {
                            return defaultValue;
                        }
                    };
                    System.out.println("PROJECT_FOLDER="
                            + configuration.getProjectFolder().getCanonicalPath());
                    System.out.println("FRONTEND_FOLDER="
                            + configuration.getFrontendFolder().getCanonicalPath());
                }
            }
        """.trimIndent())

        val result: BuildResult = testProject.build("web:printProjectFolder")

        val webFolder = File(testProject.dir, "web").canonicalFile
        assertContains(result.output, "PROJECT_FOLDER=$webFolder")
        assertContains(result.output,
                "FRONTEND_FOLDER=${File(webFolder, "src/main/frontend")}")
    }

}
