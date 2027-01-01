/**
 *    Copyright 2000-2026 Vaadin Ltd.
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
import com.vaadin.flow.server.BuildTimeProperties
import com.vaadin.flow.server.InitParameters
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.expect
import org.junit.Ignore

class MiscSingleModuleTest : AbstractGradleTest() {

    /**
     * This test covers the [Base Starter Gradle](https://github.com/vaadin/base-starter-gradle)
     * example project.
     */
    @Test
    fun testWarProjectDevelopmentMode() {
        testProject.buildFile.writeText(
                """
            plugins {
                id 'war'
                id 'org.gretty' version '4.0.3'
                id("com.vaadin.flow")
            }
            repositories {
                mavenLocal()
                mavenCentral()
                maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
            }
            dependencies {
                implementation("com.vaadin:flow:$flowVersion")
                implementation("com.vaadin:flow-client:$flowVersion")
                providedCompile("jakarta.servlet:jakarta.servlet-api:6.0.0")
                implementation("org.slf4j:slf4j-simple:$slf4jVersion")
            }
        """.trimIndent()
        )

        val build: BuildResult = testProject.build("build")
        // vaadinBuildFrontend should NOT have been executed automatically
        build.expectTaskNotRan("vaadinBuildFrontend")

        val war: File = testProject.builtWar
        expectArchiveDoesntContainVaadinBundle(war, false)
    }

    /**
     * This test covers the [Base Starter Gradle](https://github.com/vaadin/base-starter-gradle)
     * example project.
     */
    @Test
    fun testWarProjectProductionMode() {
        doTestWarProjectProductionMode()
        // Read from archive since the token file is deleted from the
        // filesystem after packaging to avoid stale production tokens
        val tokenJson = testProject.builtWar.zipReadEntry("WEB-INF/classes/META-INF/VAADIN/config/flow-build-info.json")
        val tokenFileContent = JacksonUtils.readTree(tokenJson!!)
        expect("app-" + StringUtil.getHash(testProject.dir.name,
            java.nio.charset.StandardCharsets.UTF_8
        )) { tokenFileContent.get(InitParameters.APPLICATION_IDENTIFIER).stringValue() }
    }

    @Test
    fun testWarProjectProductionModeWithCustomName() {
        testProject.settingsFile.writeText("rootProject.name = 'my-test-project'")
        doTestWarProjectProductionMode()
        val tokenJson = testProject.builtWar.zipReadEntry("WEB-INF/classes/META-INF/VAADIN/config/flow-build-info.json")
        val tokenFileContent = JacksonUtils.readTree(tokenJson!!)
        expect("app-" + StringUtil.getHash("my-test-project",
            java.nio.charset.StandardCharsets.UTF_8
        )) { tokenFileContent.get(InitParameters.APPLICATION_IDENTIFIER).stringValue() }
    }

    /**
     * This test covers the [Base Starter Gradle](https://github.com/vaadin/base-starter-gradle)
     * example project.
     */
    @Ignore("Webpack uses gzip compression")
    @Test
    fun testWarProjectProductionModeWebpack() {
        doTestWarProjectProductionMode("*.gz")
    }

    @Test
    fun testWarProjectProductionModeWithContentSecurityPolicyProperty() {
        doTestWarProjectProductionMode(
            extraArgs = arrayOf("-Pvaadin.${BuildTimeProperties.CONTENT_SECURITY_POLICY}=strict")
        )
        val tokenJson = testProject.builtWar.zipReadEntry("WEB-INF/classes/META-INF/VAADIN/config/flow-build-info.json")
        val tokenFileContent = JacksonUtils.readTree(tokenJson!!)
        expect("strict") {
            tokenFileContent.get(BuildTimeProperties.CONTENT_SECURITY_POLICY).stringValue()
        }
    }

    fun doTestWarProjectProductionMode(
        compressedExtension: String = "*.br",
        extraArgs: Array<String> = arrayOf()
    ) {
        testProject.buildFile.writeText(
                """
            plugins {
                id 'war'
                id 'org.gretty' version '4.0.3'
                id("com.vaadin.flow")
            }
            repositories {
                mavenLocal()
                mavenCentral()
                maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
            }
            dependencies {
                implementation("com.vaadin:flow:$flowVersion")
                implementation("com.vaadin:flow-client:$flowVersion")
                providedCompile("jakarta.servlet:jakarta.servlet-api:6.0.0")
                implementation("org.slf4j:slf4j-simple:$slf4jVersion")
            }
        """.trimIndent()
        )

        val build: BuildResult =
                testProject.build("-Pvaadin.productionMode", *extraArgs, "build")
        // vaadinBuildFrontend should have been executed automatically
        build.expectTaskSucceded("vaadinBuildFrontend")

        val war: File = testProject.builtWar
        expectArchiveContainsVaadinBundle(war, false, compressedExtension)
    }

    /**
     * This test covers the https://github.com/mvysny/vaadin14-embedded-jetty-gradle example.
     */
    @Test
    fun testJarProjectDevelopmentMode() {
        testProject.buildFile.writeText(
                """
            plugins {
                id 'java'
                id("com.vaadin.flow")
            }
            repositories {
                mavenLocal()
                mavenCentral()
                maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
            }
            def jettyVersion = "11.0.12"
            dependencies {
                implementation("com.vaadin:flow:$flowVersion")
                implementation("com.vaadin:flow-client:$flowVersion")
                implementation("org.slf4j:slf4j-simple:$slf4jVersion")
                implementation("jakarta.servlet:jakarta.servlet-api:6.0.0")

                implementation("org.eclipse.jetty:jetty-server:${"$"}{jettyVersion}")
                implementation("org.eclipse.jetty.websocket:websocket-jetty-server:${"$"}{jettyVersion}")
            }
        """.trimIndent()
        )

        val build: BuildResult = testProject.build("build")
        // vaadinBuildFrontend should NOT have been executed automatically
        expect(null) { build.task(":vaadinBuildFrontend") }

        val jar: File = testProject.builtJar
        expectArchiveDoesntContainVaadinBundle(jar, false)
    }

    /**
     * This test covers the https://github.com/mvysny/vaadin14-embedded-jetty-gradle example.
     */
    @Test
    fun testJarProjectProductionMode() {
        doTestJarProjectProductionMode()
    }

    /**
     * This test covers the https://github.com/mvysny/vaadin14-embedded-jetty-gradle example.
     */
    @Ignore("Webpack uses gzip compression")
    @Test
    fun testJarProjectProductionModeWebpack() {
        doTestJarProjectProductionMode("*.gz")
    }

    private fun doTestJarProjectProductionMode(compressedExtension: String = "*.br") {
        testProject.buildFile.writeText(
                """
            plugins {
                id 'java'
                id("com.vaadin.flow")
            }
            repositories {
                mavenLocal()
                mavenCentral()
                maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
            }
            def jettyVersion = "11.0.12"
            vaadin {
                eagerServerLoad = false // test the vaadin{} block by changing some innocent property with limited side-effect
            }
            dependencies {
                implementation("com.vaadin:flow:$flowVersion")
                implementation("com.vaadin:flow-client:$flowVersion")
                implementation("org.slf4j:slf4j-simple:$slf4jVersion")
                implementation("jakarta.servlet:jakarta.servlet-api:6.0.0")

                implementation("org.eclipse.jetty:jetty-server:${"$"}{jettyVersion}")
                implementation("org.eclipse.jetty.websocket:websocket-jakarta-server:${"$"}{jettyVersion}")
            }
        """.trimIndent()
        )

        val build: BuildResult =
                testProject.build("-Pvaadin.productionMode", "build")
        build.expectTaskNotRan("vaadinPrepareFrontend")
        build.expectTaskSucceded("vaadinBuildFrontend")

        val jar: File = testProject.builtJar
        expectArchiveContainsVaadinBundle(jar, false, compressedExtension)
    }

    /**
     * Tests https://github.com/vaadin/vaadin-gradle-plugin/issues/24
     *
     * The `implementation()` dependency type would cause incorrect jar list computation,
     * which would then not populate the `node_modules/@vaadin/flow-frontend` folder,
     * which would cause webpack to fail during vaadinBuildFrontend.
     *
     * This build script covers the [Spring Boot example](https://github.com/vaadin/base-starter-spring-gradle)
     */
    @Test
    fun testSpringProjectProductionMode() {
        doTestSpringProjectProductionMode();
    }

    @Test
    fun testSpringProjectAutoProductionMode() {
        doTestSpringProjectAutoProductionMode();
    }

    /**
     * Test Spring boot project build with 'bootJar' task (production), but forced in dev mode.
     */
    @Test
    fun testSpringProjectForcedDevelopmentMode() {
        doTestSpringProjectForcedDevelopmentMode();
    }

    @Ignore("Webpack uses gzip compression")
    @Test
    fun testSpringProjectProductionModeWebpack() {
        doTestSpringProjectProductionMode("*.gz")
    }

    private fun doTestSpringProjectProductionMode(compressedExtension: String = "*.br") {

        doTestSpringProject()

        val build: BuildResult =
                testProject.build("-Pvaadin.productionMode", "build")
        build.expectTaskNotRan("vaadinPrepareFrontend")
        build.expectTaskSucceded("vaadinBuildFrontend")

        val jar: File = testProject.builtJar
        expectArchiveContainsVaadinBundle(jar, true, compressedExtension)
    }

    private fun doTestSpringProjectAutoProductionMode(compressedExtension: String = "*.br") {

        doTestSpringProject()

        val build: BuildResult =
            testProject.build("bootJar")
        build.expectTaskNotRan("vaadinPrepareFrontend")
        build.expectTaskSucceded("vaadinBuildFrontend")

        val jar: File = testProject.builtJar
        expectArchiveContainsVaadinBundle(jar, true, compressedExtension)
    }

    private fun doTestSpringProjectForcedDevelopmentMode(compressedExtension: String = "*.br") {

        doTestSpringProject()

        val build: BuildResult =
            testProject.build("-Pvaadin.productionMode=false", "bootJar")
        build.expectTaskNotRan("vaadinPrepareFrontend")
        build.expectTaskNotRan("vaadinBuildFrontend")

        val jar: File = testProject.builtJar
        expectArchiveDoesntContainVaadinBundle(jar, false)
    }

    private fun doTestSpringProject() {
        val springBootVersion = "4.0.5"

        testProject.settingsFile.writeText(
            """
            pluginManagement {
                repositories {
                  gradlePluginPortal()
                }
              }
            """
        )
        testProject.buildFile.writeText(
            """
            plugins {
                id 'org.springframework.boot' version '$springBootVersion'
                id 'io.spring.dependency-management' version '1.1.7'
                id 'java'
                id("com.vaadin.flow")
            }

            repositories {
                mavenLocal()
                mavenCentral()
                maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
            }

            dependencies {
                implementation('com.vaadin:flow:$flowVersion')
                implementation('com.vaadin:flow-client:$flowVersion')
                implementation('com.vaadin:vaadin-spring:$flowVersion')
                implementation('org.springframework.boot:spring-boot-starter-webmvc:$springBootVersion')
                developmentOnly 'org.springframework.boot:spring-boot-devtools'
                testImplementation('org.springframework.boot:spring-boot-starter-test') {
                    exclude group: 'org.junit.vintage', module: 'junit-vintage-engine'
                }
            }

            dependencyManagement {
                imports {
                    mavenBom "com.vaadin:flow:$flowVersion"
                }
            }

            jar {
                enabled = false // Do not build a separate "plain" jar, see https://docs.spring.io/spring-boot/docs/current/gradle-plugin/reference/htmlsingle/#packaging-executable.and-plain-archives
            }

            """
        )

        // need to create the Application.java file otherwise bootJar will fail
        testProject.newFile(
            "src/main/java/com/example/demo/DemoApplication.java", """
            package com.example.demo;
            
            import org.springframework.boot.SpringApplication;
            import org.springframework.boot.autoconfigure.SpringBootApplication;
            
            @SpringBootApplication
            public class DemoApplication {
            
                public static void main(String[] args) {
                    SpringApplication.run(DemoApplication.class, args);
                }
            
            }
        """.trimIndent()
        )

        // AppShell.java file creation
        testProject.newFile(
            "src/main/java/com/example/demo/AppShell.java", """
            package com.example.demo;
            
            import com.vaadin.flow.component.page.AppShellConfigurator;
            import com.vaadin.flow.server.PWA;

            @PWA(name = "Demo application", shortName = "Demo")
            public class AppShell implements AppShellConfigurator {
            }
        """.trimIndent()
        )
    }

    /**
     * Tests https://github.com/vaadin/vaadin-gradle-plugin/issues/42
     */
    @Test
    fun testCircularDepsBug() {
        doTestCircularDepsBug()
    }

    /**
     * Tests https://github.com/vaadin/vaadin-gradle-plugin/issues/42
     */
    @Ignore("Webpack uses gzip compression")
    @Test
    fun testCircularDepsBugWebpack() {
        doTestCircularDepsBug("*.gz")
    }

    private fun doTestCircularDepsBug(compressedExtension: String = "*.br") {

        testProject.buildFile.writeText(
                """
            plugins {
                id 'war'
                id 'org.gretty' version '4.0.3'
                id("com.vaadin.flow")
            }
            repositories {
                mavenLocal()
                mavenCentral()
                maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
            }
            dependencies {
                implementation("com.vaadin:flow:$flowVersion")
                implementation("com.vaadin:flow-client:$flowVersion")
                providedCompile("jakarta.servlet:jakarta.servlet-api:6.0.0")
                implementation("org.slf4j:slf4j-simple:$slf4jVersion")
            }
            
            sourceSets {
              guiceConfig
            }

            configurations {
              guiceConfigCompile.extendsFrom implementation
            }

            dependencies {
              // This seems to be a problem with the vaadin-gradle-plugin, but we need this
              // to have access to classes of the main sourceSet in the guice sourceSet.
              guiceConfigCompile sourceSets.main.output
            }

            compileGuiceConfigJava {
              options.compilerArgs << "-Xlint:all"
              options.compilerArgs << "-Xlint:-serial"
            }

            jar {
              from sourceSets.guiceConfig.output
            }
        """.trimIndent()
        )

        val build: BuildResult =
                testProject.build("-Pvaadin.productionMode", "build")
        build.expectTaskNotRan("vaadinPrepareFrontend")
        build.expectTaskSucceded("vaadinBuildFrontend")

        val war: File = testProject.builtWar
        expectArchiveContainsVaadinBundle(war, false, compressedExtension)
    }

    /**
     * Tests https://github.com/vaadin/vaadin-gradle-plugin/issues/99
     */
    @Test
    fun testReflectionsException() {
        testProject.buildFile.writeText(
                """
            plugins {
                id 'com.vaadin.flow'
            }
            repositories {
                mavenLocal()
                mavenCentral()
                maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
            }
            dependencies {
                implementation("com.vaadin:flow:$flowVersion")
                implementation("com.vaadin:flow-client:$flowVersion")
            }
        """
        )
        val result = testProject.build("vaadinPrepareFrontend", debug = true)
        expect(false) { result.output.contains("org.reflections.ReflectionsException") }
    }

    @Test
    fun prepareFrontendIncrementalBuilds_featureEnabled() {
        testProject.buildFile.writeText("""
            plugins {
                id 'war'
                id 'com.vaadin.flow'
            }
            repositories {
                mavenLocal()
                mavenCentral()
                maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
            }
            dependencies {
                implementation("com.vaadin:flow:$flowVersion")
                implementation("com.vaadin:flow-client:$flowVersion")
                providedCompile("jakarta.servlet:jakarta.servlet-api:6.0.0")
                implementation("org.slf4j:slf4j-simple:$slf4jVersion")
            }
        """)
        var result = testProject.build("vaadinPrepareFrontend", debug = true)
        expect(true) { result.output.contains(
            "Task ':vaadinPrepareFrontend' is not up-to-date") }

        result = testProject.build("vaadinPrepareFrontend", debug = true, checkTasksSuccessful = false)
        result.expectTaskOutcome("vaadinPrepareFrontend", TaskOutcome.UP_TO_DATE)
        println("Caching: " + result.output)
        expect(true) { result.output.contains(
            "Skipping task ':vaadinPrepareFrontend' as it is up-to-date") }

        testProject.buildFile.writeText("""
            plugins {
                id 'war'
                id 'com.vaadin.flow'
            }
            repositories {
                mavenLocal()
                mavenCentral()
                maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
            }
            dependencies {
                implementation("com.vaadin:flow:$flowVersion")
                implementation("com.vaadin:flow-client:$flowVersion")
                providedCompile("jakarta.servlet:jakarta.servlet-api:6.0.0")
                implementation("org.slf4j:slf4j-simple:$slf4jVersion")
            }
            vaadin {
                frontendHotdeploy = true
            }
        """)
        result = testProject.build("vaadinPrepareFrontend", debug = true)
        println("Caching: " + result.output)
        expect(true) { result.output.contains(
            "Task ':vaadinPrepareFrontend' is not up-to-date") }
    }

    @Test
    fun prepareFrontendIncrementalBuilds_disableWithProperty() {
        testProject.buildFile.writeText(
            """
            plugins {
                id 'war'
                id 'com.vaadin.flow'
            }
            repositories {
                mavenLocal()
                mavenCentral()
                maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
            }
            dependencies {
                implementation("com.vaadin:flow:$flowVersion")
                implementation("com.vaadin:flow-client:$flowVersion")
                providedCompile("jakarta.servlet:jakarta.servlet-api:6.0.0")
                implementation("org.slf4j:slf4j-simple:$slf4jVersion")
            }
            vaadin {
                alwaysExecutePrepareFrontend = true
            }
        """
        )
        repeat(5) {
            val result = testProject.build("vaadinPrepareFrontend", debug = true)
            expect(true) {
                result.output.contains(
                    "Task ':vaadinPrepareFrontend' is not up-to-date"
                )
            }
        }
    }

    @Test
    fun alwaysExecutePrepareFrontend_chainsToProcessResources() {
        testProject.buildFile.writeText(
            """
            plugins {
                id 'war'
                id 'com.vaadin.flow'
            }
            repositories {
                mavenLocal()
                mavenCentral()
                maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
            }
            dependencies {
                implementation("com.vaadin:flow:$flowVersion")
                implementation("com.vaadin:flow-client:$flowVersion")
                providedCompile("jakarta.servlet:jakarta.servlet-api:6.0.0")
                implementation("org.slf4j:slf4j-simple:$slf4jVersion")
            }
            vaadin {
                alwaysExecutePrepareFrontend = true
            }
        """
        )
        val build: BuildResult = testProject.build("build")
        build.expectTaskSucceded("vaadinPrepareFrontend")
        build.expectTaskNotRan("vaadinBuildFrontend")
    }

    /**
     * `vaadinPrepareFrontend` writes the development token into
     * `resourceOutputDirectory`, which is registered as a resources source
     * folder, so `processResources` consumes its output. Invoking the task
     * directly together with `build` must not fail on a missing task
     * dependency.
     */
    @Test
    fun prepareFrontend_developmentMode_invokedWithBuild_succeeds() {
        testProject.buildFile.writeText(vaadinWarProject())

        val build: BuildResult =
            testProject.build("vaadinPrepareFrontend", "build")

        build.expectTaskSucceded("vaadinPrepareFrontend")
        // the development token must still reach the classpath
        expectArchiveContains("WEB-INF/classes/META-INF/VAADIN/config/flow-build-info.json") {
            testProject.builtWar
        }
    }

    /**
     * `vaadinPrepareFrontend` is not needed in a production build - since Vaadin
     * 25 `vaadinBuildFrontend` performs the frontend preparation itself - but
     * pipelines carried over from earlier versions still invoke it. Doing so
     * must not corrupt the archive: the production token written by
     * `vaadinBuildFrontend` has to be the only one packaged, even though
     * `vaadinPrepareFrontend` also generates one.
     */
    @Test
    fun prepareFrontend_productionMode_invokedWithBuild_keepsProductionToken() {
        testProject.buildFile.writeText(vaadinWarProject())

        val build: BuildResult = testProject.build(
            "-Pvaadin.productionMode", "vaadinPrepareFrontend", "build"
        )

        build.expectTaskSucceded("vaadinPrepareFrontend")
        build.expectTaskSucceded("vaadinBuildFrontend")
        val war: File = testProject.builtWar
        // asserts, among others, that there is exactly one flow-build-info.json
        expectArchiveContainsVaadinBundle(war, false)
        expectProductionToken(war, "WEB-INF/classes/")
    }

    /**
     * A `resourceOutputDirectory` left behind by an earlier development-mode
     * `vaadinPrepareFrontend` execution must not be packaged by a later
     * production build: the token it holds always has `productionMode=false`,
     * and `vaadinBuildFrontend` contributes its own token, so the archive
     * would end up with two conflicting copies.
     */
    @Test
    fun prepareFrontend_staleGeneratedResources_productionArchiveKeepsProductionToken() {
        testProject.buildFile.writeText(vaadinWarProject())

        // development mode run, leaves the token in build/vaadin-generated
        testProject.build("vaadinPrepareFrontend")

        val build: BuildResult =
            testProject.build("-Pvaadin.productionMode", "build")

        build.expectTaskSucceded("vaadinBuildFrontend")
        val war: File = testProject.builtWar
        expectArchiveContainsVaadinBundle(war, false)
        expectProductionToken(war, "WEB-INF/classes/")
    }

    /**
     * Same as
     * [prepareFrontend_staleGeneratedResources_productionArchiveKeepsProductionToken],
     * for Spring Boot packaging: an executable jar keeps the production bundle
     * at the archive root instead of under `WEB-INF/classes`, so the two source
     * set contributions are merged differently there.
     */
    @Test
    fun prepareFrontend_staleGeneratedResources_springBootArchiveKeepsProductionToken() {
        doTestSpringProject()

        // Development mode run, leaves the token in build/vaadin-generated.
        // Spring Boot projects default to production mode - the convention keys
        // on the presence of a bootJar task - so development mode is forced.
        testProject.build("-Pvaadin.productionMode=false", "vaadinPrepareFrontend")

        val build: BuildResult =
            testProject.build("-Pvaadin.productionMode", "build")

        build.expectTaskSucceded("vaadinBuildFrontend")
        val jar: File = testProject.builtJar
        expectArchiveContainsVaadinBundle(jar, true)
        expectProductionToken(jar, "")
    }

    private fun vaadinWarProject(): String = """
            plugins {
                id 'war'
                id 'com.vaadin.flow'
            }
            repositories {
                mavenLocal()
                mavenCentral()
                maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
            }
            dependencies {
                implementation("com.vaadin:flow:$flowVersion")
                implementation("com.vaadin:flow-client:$flowVersion")
                providedCompile("jakarta.servlet:jakarta.servlet-api:6.0.0")
                implementation("org.slf4j:slf4j-simple:$slf4jVersion")
            }
        """

    /**
     * @param resourcePackaging archive prefix the source set resources end up
     *      under: `WEB-INF/classes/` for a War, empty for a Spring Boot jar.
     */
    private fun expectProductionToken(archive: File, resourcePackaging: String) {
        val token: String? = archive.zipReadEntry(
            "${resourcePackaging}META-INF/VAADIN/config/flow-build-info.json"
        )
        expect(true, "flow-build-info.json missing from $archive") {
            token != null
        }
        expect(true, "expected a production token, was:\n$token") {
            token!!.contains("\"productionMode\" : true")
        }
    }

    @Test
    fun testIncludeExclude() {
        testProject.buildFile.writeText("""
            plugins {
                id 'com.vaadin.flow'
            }
            repositories {
                mavenLocal()
                mavenCentral()
                maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
            }
            dependencies {
                implementation("com.vaadin:flow:$flowVersion")
                implementation("com.vaadin:flow-client:$flowVersion")
            }
            vaadin {
                filterClasspath {
                    include("com.vaadin:flow-*")
                    exclude("com.vaadin:flow-data")
                    exclude("com.vaadin:flow-dnd")
                }
            }
        """)

        val output = testProject.build("vaadinPrepareFrontend").output
        val classpathLines = output.lines().filter { it.startsWith("Passing this classpath to NodeTasks.Builder") }
        expect(1, output) { classpathLines.size }
        // parse the list of jars out of the classpath line
        val classpath = classpathLines[0].dropWhile { it != '[' } .trim('[', ']') .split(',')
            .map { it.trim() } .sorted()
        // remove version numbers to make the test more stable: drop -2.7.4.jar from flow-dnd-2.7.4.jar
        expect(listOf("flow-client-", "flow-html-components-", "flow-lit-template-", "flow-push-", "flow-react-", "flow-server-", "flow-webpush-")) {
            classpath.map { it.removeSuffix("-SNAPSHOT.jar").dropLastWhile { it != '-' } }
        }
    }

    @Test
    fun testUsingNonMainSourceSet() {
        testProject.settingsFile.writeText(
            """
            pluginManagement {
                repositories {
                  gradlePluginPortal()
                }
              }
            """
        )
        testProject.buildFile.writeText(
            """
            plugins {
                id 'java'
                id 'org.springframework.boot' version '4.0.5'
                id 'io.spring.dependency-management' version '1.1.7'
                id("com.vaadin.flow")
            }

            repositories {
                mavenLocal()
                mavenCentral()
                maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
            }

            sourceSets {
                ui {
                    java
                }
                main {
                    java {
                        compileClasspath += ui.output
                        runtimeClasspath += ui.output + ui.runtimeClasspath
                    }
                }
            }

            vaadin {
                productionMode = true
                sourceSetName = 'ui'
            }

            dependencies {
                uiImplementation('com.vaadin:flow:$flowVersion')
                uiImplementation('com.vaadin:flow-client:$flowVersion')
                implementation('org.springframework.boot:spring-boot-starter-webmvc')
            }
            
            jar {
                enabled = false
            }
            """
        )

        testProject.newFile(
            "src/main/java/com/example/demo/DemoApplication.java", """
            package com.example.demo;
            
            import org.springframework.boot.SpringApplication;
            import org.springframework.boot.autoconfigure.SpringBootApplication;
            
            @SpringBootApplication
            public class DemoApplication {
            
                public static void main(String[] args) {
                    SpringApplication.run(DemoApplication.class, args);
                }
            
            }
        """.trimIndent()
        )

        testProject.newFile(
            "src/ui/java/com/example/demo/AppShell.java", """
            package com.example.demo;
            
            import com.vaadin.flow.component.page.AppShellConfigurator;
            import com.vaadin.flow.server.PWA;

            @PWA(name = "Demo application", shortName = "Demo")
            public class AppShell implements AppShellConfigurator {
            }
        """.trimIndent()
        )

        val build: BuildResult = testProject.build("build")
        build.expectTaskNotRan("vaadinPrepareFrontend")
        build.expectTaskSucceded("vaadinBuildFrontend")

        val jar: File = testProject.builtJar
        expectArchiveContainsVaadinBundle(jar, true)
    }

    /**
     * Tests https://github.com/vaadin/flow/issues/17665
     */
    @Test
    fun testEagerTaskInstantiationWontFail() {
        testProject.buildFile.writeText(
            """
            plugins {
                id 'java'
                id 'com.vaadin.flow'
            }
            repositories {
                mavenLocal()
                mavenCentral()
                maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
            }
            dependencies {
                implementation("com.vaadin:flow:$flowVersion")
                implementation("com.vaadin:flow-client:$flowVersion")
                implementation("jakarta.servlet:jakarta.servlet-api:6.0.0")
            }
            tasks.whenTaskAdded {} // reproduces #17665
        """.trimIndent()
        )

        testProject.build("build")
    }

    /**
     * Tests https://github.com/vaadin/flow/issues/18572
     */
    @Test
    fun testPluginEffectiveConfiguration() {
        testProject.buildFile.writeText(
            """
            plugins {
                id 'java'
                id 'com.vaadin.flow'
            }
            repositories {
                mavenLocal()
                mavenCentral()
                maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
            }
            dependencies {
                implementation("com.vaadin:flow:$flowVersion") {
                    println("!!!effective1.productionMode=" + vaadin.effective.productionMode.get() + "!!!")
                    afterEvaluate {
                        println("!!!cfg2.productionMode=" + vaadin.productionMode.get() + "!!!")
                        println("!!!effective2.productionMode=" + vaadin.effective.productionMode.get() + "!!!")
                    }
                }
                implementation("com.vaadin:flow-client:$flowVersion")
            }
        """.trimIndent()
        )

        val buildResult = testProject.build("assemble", "-Pvaadin.productionMode")
        expect(true, buildResult.output) { buildResult.output.contains("!!!cfg2.productionMode=false!!!") }
        expect(true, buildResult.output) { buildResult.output.contains("!!!effective1.productionMode=true!!!") }
        expect(true, buildResult.output) { buildResult.output.contains("!!!effective2.productionMode=true!!!") }
    }

    @Test
    fun testPluginEffectiveConfiguration_nodeFolderSystemPropertyOverridesBuildScript() {
        testProject.buildFile.writeText(
            """
            plugins {
                id 'java'
                id 'com.vaadin.flow'
            }
            vaadin {
                nodeFolder = '/from/build/script'
            }
            afterEvaluate {
                println("!!!effective.nodeFolder=" + vaadin.effective.nodeFolder.getOrNull() + "!!!")
            }
        """.trimIndent()
        )

        val buildResult = testProject.build("help", "-Dvaadin.node.folder=/custom/node/bin")
        expect(true, buildResult.output) { buildResult.output.contains("!!!effective.nodeFolder=/custom/node/bin!!!") }
    }

    /**
     * Tests https://github.com/vaadin/flow/issues/22679
     * Verifies that vaadinBuildFrontend can propagate build info
     * if the token file doesn't exist, making it possible to run
     * without vaadinPrepareFrontend in edge cases.
     */
    @Test
    fun testBuildFrontendPropagatesBuildInfo() {
        testProject.buildFile.writeText(
            """
            plugins {
                id 'war'
                id 'org.gretty' version '4.0.3'
                id("com.vaadin.flow")
            }
            repositories {
                mavenLocal()
                mavenCentral()
                maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
            }
            dependencies {
                implementation("com.vaadin:flow:$flowVersion")
                implementation("com.vaadin:flow-client:$flowVersion")
                providedCompile("jakarta.servlet:jakarta.servlet-api:6.0.0")
                implementation("org.slf4j:slf4j-simple:$slf4jVersion")
            }
        """.trimIndent()
        )

        // First, run build to ensure everything works normally
        val build1: BuildResult = testProject.build("-Pvaadin.productionMode", "build")
        build1.expectTaskNotRan("vaadinPrepareFrontend")
        build1.expectTaskSucceded("vaadinBuildFrontend")

        // Verify token file was packaged in the war archive (the token
        // is deleted from the filesystem after packaging to prevent
        // stale production tokens when running from an IDE)
        val tokenJson = testProject.builtWar.zipReadEntry("WEB-INF/classes/META-INF/VAADIN/config/flow-build-info.json")
        val tokenFileContent = JacksonUtils.readTree(tokenJson!!)
        expect("app-" + StringUtil.getHash(testProject.dir.name,
            java.nio.charset.StandardCharsets.UTF_8
        )) { tokenFileContent.get(InitParameters.APPLICATION_IDENTIFIER).stringValue() }

        // Delete the cached token file so that Gradle's up-to-date check
        // detects a missing output and re-executes vaadinBuildFrontend.
        val markerFile = File(testProject.dir, "build/cached-flow-build-info.json")
        markerFile.delete()

        // Run vaadinBuildFrontend directly (not via build/war) so the
        // token file persists on disk for verification
        val build2: BuildResult = testProject.build("-Pvaadin.productionMode", "vaadinBuildFrontend")
        build2.expectTaskSucceded("vaadinBuildFrontend")

        // Verify token was re-created (read from the cached copy since
        // the build service deletes the original after the build)
        val cachedTokenFile = File(testProject.dir, "build/${VaadinBuildFrontendTask.CACHED_BUILD_INFO_FILE}")
        expect(true) { cachedTokenFile.exists() }
        val newTokenFileContent = JacksonUtils.readTree(cachedTokenFile.readText())
        expect("app-" + StringUtil.getHash(testProject.dir.name,
            java.nio.charset.StandardCharsets.UTF_8
        )) { newTokenFileContent.get(InitParameters.APPLICATION_IDENTIFIER).stringValue() }
    }

    @Test
    fun buildFrontendIncrementalBuilds_featureEnabled() {
        testProject.buildFile.writeText(
            """
            plugins {
                id 'war'
                id 'org.gretty' version '4.0.3'
                id("com.vaadin.flow")
            }
            repositories {
                mavenLocal()
                mavenCentral()
                maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
            }
            dependencies {
                implementation("com.vaadin:flow:$flowVersion")
                implementation("com.vaadin:flow-client:$flowVersion")
//                Uncomment for faster test.
//                implementation("com.vaadin:vaadin-prod-bundle:$flowVersion")
                providedCompile("jakarta.servlet:jakarta.servlet-api:6.0.0")
                implementation("org.slf4j:slf4j-simple:$slf4jVersion")
            }
        """.trimIndent()
        )
        var result = testProject.build("-Pvaadin.productionMode", "vaadinBuildFrontend", debug = true)
        expect(true) { result.output.contains(
            "Task ':vaadinBuildFrontend' is not up-to-date") }

        result = testProject.build("-Pvaadin.productionMode", "vaadinBuildFrontend", debug = true, checkTasksSuccessful = false)
        result.expectTaskOutcome("vaadinBuildFrontend", TaskOutcome.UP_TO_DATE)
        expect(true) { result.output.contains(
            "Skipping task ':vaadinBuildFrontend' as it is up-to-date") }
    }

    @Test
    fun buildFrontendBuildCacheRestoresProductionBundleForWar() {
        testProject.buildFile.writeText(
            """
            plugins {
                id 'war'
                id 'org.gretty' version '4.0.3'
                id("com.vaadin.flow")
            }
            repositories {
                mavenLocal()
                mavenCentral()
                maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
            }
            dependencies {
                implementation("com.vaadin:flow:$flowVersion")
                implementation("com.vaadin:flow-client:$flowVersion")
                providedCompile("jakarta.servlet:jakarta.servlet-api:6.0.0")
                implementation("org.slf4j:slf4j-simple:$slf4jVersion")
            }
            tasks.register('sourcesJar', Jar) {
                archiveClassifier = 'sources'
                from sourceSets.main.allSource
            }
        """.trimIndent()
        )

        var result = testProject.build("--build-cache", "-Pvaadin.productionMode", "build", "sourcesJar")
        result.expectTaskSucceded("vaadinBuildFrontend")
        expectArchiveContainsVaadinBundle(testProject.builtWar, false)
        expectArchiveDoesntContainVaadinBundle(
            testProject.folder("build/libs").find("*-sources.jar").first(),
            false
        )

        File(testProject.dir, "build/vaadin-build-frontend").deleteRecursively()
        File(testProject.dir, "build/cached-flow-build-info.json").delete()
        File(testProject.dir, "build/libs").deleteRecursively()

        result = testProject.build("--build-cache", "-Pvaadin.productionMode", "build")
        result.expectTaskOutcome("vaadinBuildFrontend", TaskOutcome.FROM_CACHE)
        expectArchiveContainsVaadinBundle(testProject.builtWar, false)
    }

    @Test
    fun buildFrontendBuildCacheRestoresProductionBundleForSpringBootJar() {
        doTestSpringProject()

        var result = testProject.build(
            "--build-cache", "-Pvaadin.productionMode", "bootJar"
        )
        result.expectTaskSucceded("vaadinBuildFrontend")
        expectArchiveContainsVaadinBundle(testProject.builtJar, true)

        File(testProject.dir, "build/vaadin-build-frontend").deleteRecursively()
        File(testProject.dir, "build/cached-flow-build-info.json").delete()
        File(testProject.dir, "build/libs").deleteRecursively()

        result = testProject.build(
            "--build-cache", "-Pvaadin.productionMode", "bootJar"
        )
        result.expectTaskOutcome("vaadinBuildFrontend", TaskOutcome.FROM_CACHE)
        expectArchiveContainsVaadinBundle(testProject.builtJar, true)
    }

    @Test
    fun buildFrontendBuildCacheRestoresProductionBundleForJar() {
        testProject.buildFile.writeText(
            """
            plugins {
                id 'java'
                id("com.vaadin.flow")
            }
            repositories {
                mavenLocal()
                mavenCentral()
                maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
            }
            def jettyVersion = "11.0.12"
            dependencies {
                implementation("com.vaadin:flow:$flowVersion")
                implementation("com.vaadin:flow-client:$flowVersion")
                implementation("org.slf4j:slf4j-simple:$slf4jVersion")
                implementation("jakarta.servlet:jakarta.servlet-api:6.0.0")
                implementation("org.eclipse.jetty:jetty-server:${"$"}{jettyVersion}")
                implementation("org.eclipse.jetty.websocket:websocket-jakarta-server:${"$"}{jettyVersion}")
            }
        """.trimIndent()
        )

        var result = testProject.build("--build-cache", "-Pvaadin.productionMode", "build")
        result.expectTaskSucceded("vaadinBuildFrontend")
        expectArchiveContainsVaadinBundle(testProject.builtJar, false)

        File(testProject.dir, "build/vaadin-build-frontend").deleteRecursively()
        File(testProject.dir, "build/cached-flow-build-info.json").delete()
        File(testProject.dir, "build/libs").deleteRecursively()

        result = testProject.build("--build-cache", "-Pvaadin.productionMode", "build")
        result.expectTaskOutcome("vaadinBuildFrontend", TaskOutcome.FROM_CACHE)
        expectArchiveContainsVaadinBundle(testProject.builtJar, false)
    }

    /**
     * The vaadinBuildFrontend cache key must not depend on the project's
     * absolute location, otherwise a shared build cache never hits across
     * checkouts at different paths. Building an identical copy of the project
     * at a different absolute path, against the same cache, must reuse the
     * bundle (FROM_CACHE) rather than re-running the frontend build.
     */
    @Test
    fun buildFrontendBuildCacheIsRelocatable() {
        // A shared local build cache used by both the original and the
        // relocated copy. Declared in settings.gradle so it is independent of
        // each project's own location.
        val buildCacheDir = createTempDirectory("junit-vaadin-gradle-buildcache").toFile()
        val buildCachePath = buildCacheDir.absolutePath.replace('\\', '/')

        // A fixed rootProject.name keeps the generated application identifier
        // (written into the cached token) identical across both locations, so
        // the only difference between them is the absolute project path.
        testProject.settingsFile.writeText(
            """
            rootProject.name = 'reloc-test'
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
                id("com.vaadin.flow")
            }
            repositories {
                mavenLocal()
                mavenCentral()
                maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
            }
            def jettyVersion = "11.0.12"
            dependencies {
                implementation("com.vaadin:flow:$flowVersion")
                implementation("com.vaadin:flow-client:$flowVersion")
                implementation("org.slf4j:slf4j-simple:$slf4jVersion")
                implementation("jakarta.servlet:jakarta.servlet-api:6.0.0")
                implementation("org.eclipse.jetty:jetty-server:${"$"}{jettyVersion}")
                implementation("org.eclipse.jetty.websocket:websocket-jakarta-server:${"$"}{jettyVersion}")
            }
        """.trimIndent()
        )

        // 1. Populate the shared cache at the original location.
        var result = testProject.build("--build-cache", "-Pvaadin.productionMode", "build")
        result.expectTaskSucceded("vaadinBuildFrontend")
        expectArchiveContainsVaadinBundle(testProject.builtJar, false)

        // 2. Copy the project to a different absolute path, excluding build
        //    outputs, Gradle state and node_modules so the relocated copy is a
        //    clean checkout that can only satisfy vaadinBuildFrontend from the
        //    shared cache.
        val relocated = TestProject()
        val excludedDirs = setOf("build", ".gradle", "node_modules")
        testProject.dir.walkTopDown()
            .onEnter { it.name !in excludedDirs }
            .filter { it.isFile }
            .forEach { source ->
                val target =
                    File(relocated.dir, source.relativeTo(testProject.dir).path)
                target.parentFile.mkdirs()
                source.copyTo(target, overwrite = true)
            }

        try {
            // 3. Building at the new location must reuse the cached bundle.
            result = relocated.build(
                "--build-cache", "-Pvaadin.productionMode", "build"
            )
            result.expectTaskOutcome(
                "vaadinBuildFrontend", TaskOutcome.FROM_CACHE
            )
            expectArchiveContainsVaadinBundle(relocated.builtJar, false)
        } finally {
            relocated.delete()
        }
    }

    /**
     * A custom `frontendOutputDirectory` that does not follow the
     * `META-INF/VAADIN/webapp` layout cannot be packaged: the frontend outputs
     * would fall back into the source set resources directory
     * (`build/resources/main`), which drops the bundle from the archive and,
     * on Gradle 9, breaks the build with an implicit task-dependency error.
     * Such a misconfiguration never produced a servable archive, so the plugin
     * rejects it during configuration with an actionable message.
     */
    @Test
    fun buildFrontend_customFlatFrontendOutputDirectory_failsWithClearError() {
        testProject.buildFile.writeText(
            """
            plugins {
                id 'java'
                id("com.vaadin.flow")
            }
            repositories {
                mavenLocal()
                mavenCentral()
                maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
            }
            def jettyVersion = "11.0.12"
            dependencies {
                implementation("com.vaadin:flow:$flowVersion")
                implementation("com.vaadin:flow-client:$flowVersion")
                implementation("org.slf4j:slf4j-simple:$slf4jVersion")
                implementation("jakarta.servlet:jakarta.servlet-api:6.0.0")
                implementation("org.eclipse.jetty:jetty-server:${"$"}{jettyVersion}")
                implementation("org.eclipse.jetty.websocket:websocket-jakarta-server:${"$"}{jettyVersion}")
            }
            vaadin {
                frontendOutputDirectory = layout.buildDirectory.dir("flat-frontend-output").get().asFile
            }
        """.trimIndent()
        )

        // 'help' triggers project configuration (and the production-mode
        // afterEvaluate validation) without running the frontend build.
        val result = testProject.buildAndFail("-Pvaadin.productionMode", "help")
        expect(true, "Build should fail mentioning frontendOutputDirectory, " +
            "was:\n${result.output}") {
            result.output.contains("frontendOutputDirectory") &&
                result.output.contains("META-INF/VAADIN/webapp")
        }
    }

    /**
     * A custom-named archive task that packages the `main` source set output
     * receives the production bundle (registered as an extra source set output
     * directory) and transitively depends on `vaadinBuildFrontend` through the
     * `builtBy` wiring, without any explicit task dependency.
     */
    @Test
    fun buildFrontend_customArchiveTask_containsProductionBundle() {
        testProject.buildFile.writeText(
            """
            plugins {
                id 'java'
                id("com.vaadin.flow")
            }
            repositories {
                mavenLocal()
                mavenCentral()
                maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
            }
            def jettyVersion = "11.0.12"
            dependencies {
                implementation("com.vaadin:flow:$flowVersion")
                implementation("com.vaadin:flow-client:$flowVersion")
                implementation("org.slf4j:slf4j-simple:$slf4jVersion")
                implementation("jakarta.servlet:jakarta.servlet-api:6.0.0")
                implementation("org.eclipse.jetty:jetty-server:${"$"}{jettyVersion}")
                implementation("org.eclipse.jetty.websocket:websocket-jakarta-server:${"$"}{jettyVersion}")
            }
            tasks.register('appJar', Jar) {
                archiveClassifier = 'app'
                from sourceSets.main.output
            }
        """.trimIndent()
        )

        val result = testProject.build("-Pvaadin.productionMode", "appJar")
        result.expectTaskSucceded("vaadinBuildFrontend")

        val appJar = testProject.folder("build/libs").find("*-app.jar").first()
        expectArchiveContainsVaadinBundle(appJar, false)
    }

    /**
     * The production bundle is exposed as an extra `main` source set output
     * directory, so it is packaged only into archives that include the source
     * set output. Source and javadoc jars package `allSource`/javadoc output
     * instead, so they must never carry the production frontend bundle.
     */
    @Test
    fun buildFrontend_sourcesAndJavadocJars_doNotContainProductionBundle() {
        testProject.buildFile.writeText(
            """
            plugins {
                id 'java'
                id("com.vaadin.flow")
            }
            repositories {
                mavenLocal()
                mavenCentral()
                maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
            }
            java {
                withSourcesJar()
                withJavadocJar()
            }
            def jettyVersion = "11.0.12"
            dependencies {
                implementation("com.vaadin:flow:$flowVersion")
                implementation("com.vaadin:flow-client:$flowVersion")
                implementation("org.slf4j:slf4j-simple:$slf4jVersion")
                implementation("jakarta.servlet:jakarta.servlet-api:6.0.0")
                implementation("org.eclipse.jetty:jetty-server:${"$"}{jettyVersion}")
                implementation("org.eclipse.jetty.websocket:websocket-jakarta-server:${"$"}{jettyVersion}")
            }
        """.trimIndent()
        )

        val result = testProject.build("-Pvaadin.productionMode", "build")
        result.expectTaskSucceded("vaadinBuildFrontend")

        val libs = testProject.folder("build/libs")
        val mainJar = libs.find("*.jar", 3..3).first {
            !it.name.endsWith("-sources.jar") &&
                    !it.name.endsWith("-javadoc.jar")
        }
        expectArchiveContainsVaadinBundle(mainJar, false)
        expectArchiveDoesntContainVaadinBundle(
            libs.find("*-sources.jar").first(), false
        )
        expectArchiveDoesntContainVaadinBundle(
            libs.find("*-javadoc.jar").first(), false
        )
    }

    /**
     * The production bundle is registered as an extra `main` source set output
     * directory, so it is on the runtime classpath. This is what lets an
     * application served in place during a production build (e.g. gretty
     * integration tests) run in production mode instead of falling back to the
     * development bundle. Regression test for the bundle being written to a
     * task-owned directory that was not on the runtime classpath.
     *
     * The check uses `stats.json` rather than `flow-build-info.json` because
     * the token is intentionally removed from the bundle directory after the
     * build and only restored while an application archive is being packaged;
     * `stats.json` is a stable marker of the bundle directory's presence on the
     * classpath.
     */
    @Test
    fun buildFrontend_productionBundle_isOnMainRuntimeClasspath() {
        testProject.buildFile.writeText(
            """
            plugins {
                id 'war'
                id 'org.gretty' version '4.0.3'
                id("com.vaadin.flow")
            }
            repositories {
                mavenLocal()
                mavenCentral()
                maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
            }
            dependencies {
                implementation("com.vaadin:flow:$flowVersion")
                implementation("com.vaadin:flow-client:$flowVersion")
                providedCompile("jakarta.servlet:jakarta.servlet-api:6.0.0")
                implementation("org.slf4j:slf4j-simple:$slf4jVersion")
            }
            tasks.register('verifyBundleOnRuntimeClasspath') {
                dependsOn 'vaadinBuildFrontend'
                def runtimeClasspath = sourceSets.main.runtimeClasspath
                doLast {
                    def stats = runtimeClasspath.files.collect {
                        new File(it, 'META-INF/VAADIN/config/stats.json')
                    }.find { it.exists() }
                    if (stats == null) {
                        throw new GradleException(
                            'production bundle (META-INF/VAADIN/config/stats.json) ' +
                            'not found on main runtime classpath')
                    }
                    println 'PRODUCTION_BUNDLE_ON_CLASSPATH=' + stats
                }
            }
        """.trimIndent()
        )

        val result = testProject.build(
            "-Pvaadin.productionMode", "verifyBundleOnRuntimeClasspath")
        result.expectTaskSucceded("vaadinBuildFrontend")
        expect(true) {
            result.output.contains("PRODUCTION_BUNDLE_ON_CLASSPATH=")
        }
    }

    @Test
    fun buildFrontendIncrementalBuilds_rerunsOnInputChange() {
        testProject.buildFile.writeText(
            """
            plugins {
                id 'war'
                id 'org.gretty' version '4.0.3'
                id("com.vaadin.flow")
            }
            repositories {
                mavenLocal()
                mavenCentral()
                maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
            }
            dependencies {
                implementation("com.vaadin:flow:$flowVersion")
                implementation("com.vaadin:flow-client:$flowVersion")
                providedCompile("jakarta.servlet:jakarta.servlet-api:6.0.0")
                implementation("org.slf4j:slf4j-simple:$slf4jVersion")
            }
        """.trimIndent()
        )
        testProject.build("-Pvaadin.productionMode", "vaadinBuildFrontend", debug = true)

        // Second run should be up-to-date
        var result = testProject.build("-Pvaadin.productionMode", "vaadinBuildFrontend", debug = true, checkTasksSuccessful = false)
        result.expectTaskOutcome("vaadinBuildFrontend", TaskOutcome.UP_TO_DATE)

        // Change a config input (optimizeBundle) to trigger re-execution
        testProject.buildFile.writeText(
            """
            plugins {
                id 'war'
                id 'org.gretty' version '4.0.3'
                id("com.vaadin.flow")
            }
            repositories {
                mavenLocal()
                mavenCentral()
                maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
            }
            dependencies {
                implementation("com.vaadin:flow:$flowVersion")
                implementation("com.vaadin:flow-client:$flowVersion")
                providedCompile("jakarta.servlet:jakarta.servlet-api:6.0.0")
                implementation("org.slf4j:slf4j-simple:$slf4jVersion")
            }
            vaadin {
                optimizeBundle = false
            }
        """.trimIndent()
        )
        result = testProject.build("-Pvaadin.productionMode", "vaadinBuildFrontend", debug = true)
        expect(true) { result.output.contains(
            "Task ':vaadinBuildFrontend' is not up-to-date") }
    }

    /**
     * The archive must package the build info of the build that produced it,
     * also when only a setting written to `flow-build-info.json` changes and
     * the archive is otherwise up-to-date or in the build cache.
     */
    @Test
    fun buildFrontend_buildInfoChange_rebuildsArchive() {
        // A build cache of its own, so entries from other tests or earlier
        // runs can't hit
        val buildCachePath = createTempDirectory("junit-vaadin-gradle-buildcache")
            .toFile().absolutePath.replace('\\', '/')
        testProject.settingsFile.writeText(
            """
            buildCache {
                local {
                    directory = '$buildCachePath'
                }
            }
            """.trimIndent()
        )
        fun writeBuildFile(eagerServerLoad: Boolean, applicationIdentifier: String) {
            testProject.buildFile.writeText(
                """
                plugins {
                    id 'java'
                    id("com.vaadin.flow")
                }
                repositories {
                    mavenLocal()
                    mavenCentral()
                    maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
                }
                vaadin {
                    eagerServerLoad = $eagerServerLoad
                    applicationIdentifier = '$applicationIdentifier'
                }
                dependencies {
                    implementation("com.vaadin:flow:$flowVersion")
                    implementation("org.slf4j:slf4j-simple:$slf4jVersion")
                    implementation("jakarta.servlet:jakarta.servlet-api:6.0.0")
                }
                // Plain Jar tasks are not cacheable by default
                tasks.named('jar') { outputs.cacheIf { true } }
            """.trimIndent()
            )
        }
        fun buildAndExpectArchive(eagerServerLoad: Boolean, applicationIdentifier: String): BuildResult {
            writeBuildFile(eagerServerLoad, applicationIdentifier)
            val result = testProject.build(
                "--build-cache", "--configuration-cache",
                "-Pvaadin.productionMode", "jar", checkTasksSuccessful = false
            )
            val buildInfo = JacksonUtils.readTree(testProject.builtJar
                .zipReadEntry("META-INF/VAADIN/config/flow-build-info.json")!!)
            expect(eagerServerLoad) {
                buildInfo.get(InitParameters.SERVLET_PARAMETER_INITIAL_UIDL).booleanValue()
            }
            expect(applicationIdentifier) {
                buildInfo.get(InitParameters.APPLICATION_IDENTIFIER).stringValue()
            }
            return result
        }

        buildAndExpectArchive(false, "app-one")
        // Nothing changed: the build info must not make the archive rebuild
        var result = buildAndExpectArchive(false, "app-one")
        result.expectTaskOutcome("jar", TaskOutcome.UP_TO_DATE)
        buildAndExpectArchive(true, "app-one")
        // Back to the first value without a clean: stats.json is the same as
        // after the previous build, so only the build info differs
        buildAndExpectArchive(false, "app-one")
        // Not an input of the frontend bundle at all
        result = buildAndExpectArchive(false, "app-two")
        result.expectTaskOutcome("vaadinBuildFrontend", TaskOutcome.SUCCESS)

        // Build cache: an archive cached for other build info must not be
        // restored
        File(testProject.dir, "build").deleteRecursively()
        result = buildAndExpectArchive(true, "app-two")
        expect(false) {
            result.task(":jar")?.outcome == TaskOutcome.FROM_CACHE
        }
        // ...while one cached for the same build info is
        File(testProject.dir, "build").deleteRecursively()
        result = buildAndExpectArchive(false, "app-two")
        result.expectTaskOutcome("jar", TaskOutcome.FROM_CACHE)
    }

    @Test
    fun buildFrontendIncrementalBuilds_disableWithProperty() {
        testProject.buildFile.writeText(
            """
            plugins {
                id 'war'
                id 'org.gretty' version '4.0.3'
                id("com.vaadin.flow")
            }
            repositories {
                mavenLocal()
                mavenCentral()
                maven { url = 'https://maven.vaadin.com/vaadin-prereleases' }
            }
            dependencies {
                implementation("com.vaadin:flow:$flowVersion")
                implementation("com.vaadin:flow-client:$flowVersion")
                providedCompile("jakarta.servlet:jakarta.servlet-api:6.0.0")
                implementation("org.slf4j:slf4j-simple:$slf4jVersion")
            }
            vaadin {
                alwaysExecuteBuildFrontend = true
            }
        """.trimIndent()
        )
        repeat(3) {
            val result = testProject.build("-Pvaadin.productionMode", "vaadinBuildFrontend", debug = true)
            expect(true) {
                result.output.contains(
                    "Task ':vaadinBuildFrontend' is not up-to-date"
                )
            }
        }
    }
}
