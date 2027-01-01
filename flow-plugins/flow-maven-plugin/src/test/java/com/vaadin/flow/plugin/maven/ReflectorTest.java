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
package com.vaadin.flow.plugin.maven;

import javax.inject.Inject;

import java.io.File;
import java.net.JarURLConnection;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.URLConnection;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;

import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.DefaultArtifact;
import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.apache.maven.model.Build;
import org.apache.maven.plugin.Mojo;
import org.apache.maven.plugin.MojoExecution;
import org.apache.maven.plugin.descriptor.MojoDescriptor;
import org.apache.maven.plugin.descriptor.PluginDescriptor;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.classworlds.ClassWorld;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.vaadin.flow.utils.FlowFileUtils;

import static com.vaadin.flow.plugin.maven.BuildFrontendMojoTest.getClassPath;
import static com.vaadin.flow.utils.FlowFileUtils.convertToUrl;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasProperty;
import static org.hamcrest.Matchers.hasToString;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReflectorTest {

    private static final String FLAT_MAVEN_REPO_PATH = "/some/flat/maven-repo/";
    public static final String PROJECT_TARGET_FOLDER = "/my/project/target";

    Reflector reflector;

    @BeforeEach
    void setUp() {
        ClassLoader systemClassLoader = ClassLoader.getSystemClassLoader();
        URLClassLoader urlClassLoader = new URLClassLoader(
                getClassPath(Path.of(".")).stream().distinct().map(File::new)
                        .map(FlowFileUtils::convertToUrl).toArray(URL[]::new),
                ClassLoader.getPlatformClassLoader()) {
            @Override
            protected Class<?> findClass(String name)
                    throws ClassNotFoundException {
                // For test purposes, make maven API are loaded from shared
                // class loader
                if (!name.startsWith("com.vaadin.flow.plugin.maven.")) {
                    return systemClassLoader.loadClass(name);
                }
                return super.findClass(name);
            }
        };
        reflector = new Reflector(urlClassLoader);
    }

    @Test
    void createMojo_createInstanceAndCopyFields() throws Exception {
        MyMojo source = new MyMojo();
        source.fillFields();
        Mojo target = reflector.createMojo(source);
        assertThat("foo field", target,
                hasProperty("foo", equalTo(source.foo)));
        assertThat("bar field", target,
                hasProperty("bar", equalTo(source.bar)));
        assertThat("notAnnotated field", target,
                hasProperty("notAnnotated", equalTo(source.notAnnotated)));
        assertThat("mojoExecution field", target,
                hasProperty("mojoExecution", equalTo(source.mojoExecution)));
        assertThat("maven project field", target,
                hasProperty("project", equalTo(source.project)));
        assertThat("classFinder field", target,
                hasProperty("classFinder", notNullValue()));
    }

    @Test
    void createMojo_subclass_createInstanceAndCopyFields() throws Exception {
        SubClassMojo source = new SubClassMojo();
        source.fillFields();
        Mojo target = reflector.createMojo(source);
        assertThat("foo field", target,
                hasProperty("foo", equalTo(source.foo)));
        assertThat("bar field", target,
                hasProperty("bar", equalTo(source.bar)));
        assertThat("childProperty field", target,
                hasProperty("childProperty", equalTo(source.childProperty)));
        assertThat("notAnnotated field", target,
                hasProperty("notAnnotated", equalTo(source.notAnnotated)));
        assertThat("mojoExecution field", target,
                hasProperty("mojoExecution", equalTo(source.mojoExecution)));
        assertThat("maven project field", target,
                hasProperty("project", equalTo(source.project)));
        assertThat("classFinder field", target,
                hasProperty("classFinder", notNullValue()));
    }

    @Test
    void createMojo_incompatibleFields_fails() {
        IncompatibleFieldsMojo source = new IncompatibleFieldsMojo();
        source.fillFields();
        NoSuchFieldException exception = assertThrows(
                NoSuchFieldException.class, () -> reflector.createMojo(source));
        assertTrue(
                exception.getMessage()
                        .contains("loaded from different class loaders"),
                "Expected exception to be thrown because of class loader mismatch");
    }

    @Test
    void createMojo_cloneableFields_createInstanceAndCopyFields()
            throws Exception {
        CloneableFieldsMojo source = new CloneableFieldsMojo();
        source.fillFields();
        Mojo target = reflector.createMojo(source);
        assertThat("cloneable field", target,
                hasProperty("cloneableField", notNullValue()));
        assertThat("cloneable field value", target, hasProperty(
                "cloneableField", hasToString("TEST-CLONEABLE-FIELD")));
        assertThat("cloneable type", target,
                hasProperty("cloneableType", notNullValue()));
        assertThat("cloneable type value", target, hasProperty("cloneableType",
                hasToString("TEST-CLONEABLE-TYPE")));
    }

    @Test
    void reflector_fromProject_getsIsolatedClassLoader() throws Exception {
        String outputDirectory = PROJECT_TARGET_FOLDER;

        MavenProject project = new MavenProject();
        project.setGroupId("com.vaadin.test");
        project.setArtifactId("reflector-tests");
        project.setBuild(new Build());
        project.getBuild().setOutputDirectory(outputDirectory);
        project.setArtifacts(Set.of(
                createArtifact("com.vaadin.test", "compile", "1.0", "compile",
                        true),
                createArtifact("com.vaadin.test", "provided", "1.0", "provided",
                        true),
                createArtifact("com.vaadin.test", "test", "1.0", "test", true),
                createArtifact("com.vaadin.test", "system", "1.0", "system",
                        true),
                createArtifact("com.vaadin.test", "not-classpath", "1.0",
                        "compile", false)));

        MojoExecution mojoExecution = new MojoExecution(new MojoDescriptor());
        PluginDescriptor pluginDescriptor = new PluginDescriptor();
        mojoExecution.getMojoDescriptor().setPluginDescriptor(pluginDescriptor);
        pluginDescriptor.setGroupId("com.vaadin.test");
        pluginDescriptor.setArtifactId("test-plugin");
        pluginDescriptor.setArtifacts(List.of(
                createArtifact("com.vaadin.test", "plugin", "1.0", "compile",
                        true),
                createArtifact("com.vaadin.test", "compile", "2.0", "compile",
                        true)));
        ClassWorld classWorld = new ClassWorld("maven.api", null);
        classWorld.getRealm("maven.api")
                .addURL(Path
                        .of("src", "test", "resources",
                                "jar-without-frontend-resources.jar")
                        .toUri().toURL());
        pluginDescriptor.setClassRealm(classWorld.newRealm("maven-plugin"));

        Reflector execReflector = Reflector.of(project, mojoExecution, null);

        URLClassLoader isolatedClassLoader = execReflector
                .getIsolatedClassLoader();

        Set<String> urlSet = Arrays.stream(isolatedClassLoader.getURLs())
                .map(URL::toExternalForm).collect(Collectors.toSet());
        assertEquals(5, urlSet.size());
        assertTrue(urlSet.contains(toURLExternalForm(outputDirectory)));
        assertTrue(urlSet.contains(
                toURLExternalForm("com.vaadin.test-compile-1.0.jar")));
        assertTrue(urlSet.contains(
                toURLExternalForm("com.vaadin.test-provided-1.0.jar")));
        assertTrue(urlSet
                .contains(toURLExternalForm("com.vaadin.test-system-1.0.jar")));
        assertTrue(urlSet
                .contains(toURLExternalForm("com.vaadin.test-plugin-1.0.jar")));

        // from platform class loader
        assertNotNull(
                isolatedClassLoader.loadClass("java.net.http.HttpClient"));
        // from maven.api class loader
        assertNotNull(
                isolatedClassLoader.getResource("org/json/CookieList.class"));
        assertNotNull(isolatedClassLoader.loadClass("org.json.CookieList"));
    }

    @ParameterizedTest
    @MethodSource("classGraphArtifactIds")
    void reflector_projectPinsClassGraphArtifact_usesPluginVersion(
            String artifactId) throws Exception {
        MavenProject project = new MavenProject();
        project.setGroupId("com.vaadin.test");
        project.setArtifactId("reflector-tests");
        project.setBuild(new Build());
        project.getBuild().setOutputDirectory(PROJECT_TARGET_FOLDER);
        project.setArtifacts(Set.of(createArtifact("io.github.classgraph",
                artifactId, "4.0.0", "compile", true)));

        MojoExecution mojoExecution = new MojoExecution(new MojoDescriptor());
        PluginDescriptor pluginDescriptor = new PluginDescriptor();
        mojoExecution.getMojoDescriptor().setPluginDescriptor(pluginDescriptor);
        pluginDescriptor
                .setArtifacts(List.of(createArtifact("io.github.classgraph",
                        artifactId, "5.0.2", "compile", true)));
        pluginDescriptor.setClassRealm(
                new ClassWorld("maven.api", null).newRealm("maven-plugin"));

        Set<String> urlSet = Arrays
                .stream(Reflector.of(project, mojoExecution, null)
                        .getIsolatedClassLoader().getURLs())
                .map(URL::toExternalForm).collect(Collectors.toSet());

        assertEquals(Set.of(toURLExternalForm(PROJECT_TARGET_FOLDER),
                toURLExternalForm(
                        "io.github.classgraph-" + artifactId + "-5.0.2.jar")),
                urlSet);
    }

    /**
     * Lists the ClassGraph artifacts that the plugin really depends on, from
     * the Maven metadata of the jars on the classpath, so that a new or renamed
     * ClassGraph module is tested without updating a copy of the list.
     */
    static Set<String> classGraphArtifactIds() throws Exception {
        String prefix = "META-INF/maven/io.github.classgraph/";
        Set<String> artifactIds = new TreeSet<>();
        for (URL url : Collections.list(
                ReflectorTest.class.getClassLoader().getResources(prefix))) {
            JarURLConnection connection = (JarURLConnection) url
                    .openConnection();
            connection.setUseCaches(false);
            try (var jar = connection.getJarFile()) {
                jar.stream().map(ZipEntry::getName)
                        .filter(name -> name.startsWith(prefix)
                                && name.endsWith("/pom.properties"))
                        .map(name -> name.substring(prefix.length(),
                                name.indexOf('/', prefix.length())))
                        .forEach(artifactIds::add);
            }
        }
        assertTrue(artifactIds.contains("classgraph") && artifactIds.size() > 1,
                "Expected the ClassGraph jars on the classpath, found "
                        + artifactIds);
        return artifactIds;
    }

    @Test
    void reflector_frontendScannerConfigExclusions_getsFilteredIsolatedClassLoader()
            throws Exception {
        FrontendScannerConfig scanner = new FrontendScannerConfig();
        scanner.addExclude(
                new FrontendScannerConfig.ArtifactMatcher("org.spring*", null));
        scanner.addExclude(new FrontendScannerConfig.ArtifactMatcher(
                "com.example.addon", null));

        Set<String> expectedArtifacts = new HashSet<>(
                Set.of(PROJECT_TARGET_FOLDER, "com.vaadin-vaadin-core-1.0.jar",
                        "com.vaadin-flow-server-1.0.jar",
                        "org.test-alpha-1.0.jar", "org.test-beta-1.0.jar"));
        // FrontendScannerConfig without includes also accept
        // getDefaultVaadinDependencies:
        expectedArtifacts.addAll(getDefaultVaadinDependencies());
        assertThatIsolatedClassLoaderHasFilteredScanUrls(scanner,
                expectedArtifacts);
    }

    @Test
    void reflector_frontendScannerConfigInclusions_getsFilteredIsolatedClassLoader()
            throws Exception {
        FrontendScannerConfig scanner = new FrontendScannerConfig();
        scanner.addInclude(
                new FrontendScannerConfig.ArtifactMatcher("org.test", null));

        Set<String> expectedArtifacts = Set.of(PROJECT_TARGET_FOLDER,
                "com.vaadin-vaadin-core-1.0.jar",
                "com.vaadin-flow-server-1.0.jar", "org.test-alpha-1.0.jar",
                "org.test-beta-1.0.jar");
        assertThatIsolatedClassLoaderHasFilteredScanUrls(scanner,
                expectedArtifacts);
    }

    @Test
    void reflector_frontendScannerConfigExclusionHigherPriority_getsFilteredIsolatedClassLoader()
            throws Exception {
        FrontendScannerConfig scanner = new FrontendScannerConfig();
        scanner.addExclude(
                new FrontendScannerConfig.ArtifactMatcher("org.test", "*"));
        scanner.addInclude(
                new FrontendScannerConfig.ArtifactMatcher("org.test", "alpha"));

        Set<String> expectedArtifacts = Set.of(PROJECT_TARGET_FOLDER,
                "com.vaadin-vaadin-core-1.0.jar",
                "com.vaadin-flow-server-1.0.jar");
        assertThatIsolatedClassLoaderHasFilteredScanUrls(scanner,
                expectedArtifacts);

        scanner = new FrontendScannerConfig();
        scanner.addExclude(
                new FrontendScannerConfig.ArtifactMatcher("org.test", "alpha"));
        scanner.addInclude(
                new FrontendScannerConfig.ArtifactMatcher("org.test", "*"));

        expectedArtifacts = Set.of(PROJECT_TARGET_FOLDER,
                "com.vaadin-vaadin-core-1.0.jar",
                "com.vaadin-flow-server-1.0.jar", "org.test-beta-1.0.jar");
        assertThatIsolatedClassLoaderHasFilteredScanUrls(scanner,
                expectedArtifacts);
    }

    @Test
    void reflector_frontendScannerConfig_vaadinArtifactAlwaysIncluded()
            throws Exception {
        FrontendScannerConfig scanner = new FrontendScannerConfig();
        scanner.addExclude(new FrontendScannerConfig.ArtifactMatcher("*", "*"));

        Set<String> expectedArtifacts = Set.of(PROJECT_TARGET_FOLDER,
                "com.vaadin-vaadin-core-1.0.jar",
                "com.vaadin-flow-server-1.0.jar");
        assertThatIsolatedClassLoaderHasFilteredScanUrls(scanner,
                expectedArtifacts);
    }

    @Test
    void close_isIdempotent() {
        reflector.close();
        reflector.close(); // second close should not throw
    }

    @Test
    void getResource_jarUrlDisablesCaching() throws Exception {
        // The reflector's isolated classloader delegates to maven.api realm
        // which contains the test JAR
        MavenProject project = new MavenProject();
        project.setGroupId("com.vaadin.test");
        project.setArtifactId("reflector-tests");
        project.setBuild(new Build());
        project.getBuild().setOutputDirectory(PROJECT_TARGET_FOLDER);
        project.setArtifacts(Set.of());

        MojoExecution exec = new MojoExecution(new MojoDescriptor());
        PluginDescriptor pluginDescriptor = new PluginDescriptor();
        exec.getMojoDescriptor().setPluginDescriptor(pluginDescriptor);
        pluginDescriptor.setGroupId("com.vaadin.test");
        pluginDescriptor.setArtifactId("test-plugin");
        pluginDescriptor.setArtifacts(List.of());
        ClassWorld classWorld = new ClassWorld("maven.api", null);
        classWorld.getRealm("maven.api")
                .addURL(Path
                        .of("src", "test", "resources",
                                "jar-without-frontend-resources.jar")
                        .toUri().toURL());
        pluginDescriptor.setClassRealm(classWorld.newRealm("maven-plugin"));

        Reflector execReflector = Reflector.of(project, exec, null);
        try {
            URL resource = execReflector.getIsolatedClassLoader()
                    .getResource("org/json/CookieList.class");
            assertNotNull(resource, "Resource should be found in JAR");
            assertEquals("jar", resource.getProtocol());

            URLConnection conn = resource.openConnection();
            assertFalse(conn.getUseCaches(),
                    "jar: URL connections should have caching disabled "
                            + "to prevent stale JarFileFactory entries "
                            + "under mvnd");
        } finally {
            execReflector.close();
        }
    }

    @Test
    void reflector_disabledFrontendScannerConfig_getsFullIsolatedClassLoader()
            throws Exception {
        FrontendScannerConfig scanner = new FrontendScannerConfig();
        scanner.addExclude(
                new FrontendScannerConfig.ArtifactMatcher("org.spring*", null));
        scanner.addExclude(new FrontendScannerConfig.ArtifactMatcher(
                "com.example.addon", null));
        scanner.setEnabled(false);

        Set<String> expectedArtifacts = new HashSet<>(
                Set.of(PROJECT_TARGET_FOLDER, "com.vaadin-vaadin-core-1.0.jar",
                        "com.vaadin-flow-server-1.0.jar",
                        "org.springframework.boot-spring-boot-1.0.jar",
                        "com.example.addon-alpha-1.0.jar",
                        "com.example.addon-beta-1.0.jar",
                        "org.test-alpha-1.0.jar", "org.test-beta-1.0.jar"));
        // disabled FrontendScannerConfig includes also accept
        // getDefaultVaadinDependencies:
        expectedArtifacts.addAll(getDefaultVaadinDependencies());
        assertThatIsolatedClassLoaderHasFilteredScanUrls(scanner,
                expectedArtifacts);
    }

    @Test
    void reflector_excludeTargetFolder_targetFolderExcluded() throws Exception {
        FrontendScannerConfig scanner = new FrontendScannerConfig();
        scanner.setIncludeOutputDirectory(false);

        Set<String> expectedArtifacts = new HashSet<>(
                Set.of("com.vaadin-vaadin-core-1.0.jar",
                        "com.vaadin-flow-server-1.0.jar",
                        "org.springframework.boot-spring-boot-1.0.jar",
                        "com.example.addon-alpha-1.0.jar",
                        "com.example.addon-beta-1.0.jar",
                        "org.test-alpha-1.0.jar", "org.test-beta-1.0.jar"));
        // FrontendScannerConfig without includes/excludes also accept
        // getDefaultVaadinDependencies:
        expectedArtifacts.addAll(getDefaultVaadinDependencies());
        assertThatIsolatedClassLoaderHasFilteredScanUrls(scanner,
                expectedArtifacts);
    }

    private Set<String> getDefaultVaadinDependencies() {
        return Set.of("com.vaadin-open-1.0.jar",
                "com.vaadin-license-checker-1.0.jar",
                "com.vaadin-vaadin-dev-1.0.jar",
                "com.vaadin-vaadin-dev-server-1.0.jar",
                "com.vaadin-vaadin-dev-bundle-1.0.jar",
                "com.vaadin-copilot-1.0.jar",
                "com.vaadin-flow-archive-extractor-1.0.jar",
                "com.vaadin-ui-tests-1.0.jar",
                "com.vaadin.external-gentyref-1.0.jar",
                "com.vaadin.external.atmosphere-atmosphere-runtime-1.0.jar");
    }

    private void assertThatIsolatedClassLoaderHasFilteredScanUrls(
            FrontendScannerConfig scannerConfig, Set<String> expectedScanURLs)
            throws Exception {
        String outputDirectory = PROJECT_TARGET_FOLDER;

        Set<String> defaultVaadinDependencies = getDefaultVaadinDependencies();

        MavenProject project = new MavenProject();
        project.setGroupId("com.vaadin.test");
        project.setArtifactId("reflector-tests");
        project.setBuild(new Build());
        project.getBuild().setOutputDirectory(outputDirectory);
        project.setArtifacts(new HashSet<>(Set.of(
                createArtifact("com.vaadin", "vaadin-core", "1.0", "compile",
                        true),
                createArtifact("com.vaadin", "flow-server", "1.0", "compile",
                        true),
                createArtifact("org.springframework.boot", "spring-boot", "1.0",
                        "compile", true),
                createArtifact("com.example.addon", "alpha", "1.0", "compile",
                        true),
                createArtifact("com.example.addon", "beta", "1.0", "compile",
                        true),
                createArtifact("org.test", "alpha", "1.0", "compile", true),
                createArtifact("org.test", "beta", "1.0", "compile", true))));
        for (String vaadinDep : defaultVaadinDependencies) {
            // create Artifact from String like
            // "com.vaadin.external-gentyref-1.0.jar"
            project.getArtifacts()
                    .add(createArtifact(
                            vaadinDep.substring(0, vaadinDep.indexOf("-")),
                            vaadinDep.substring(vaadinDep.indexOf("-") + 1,
                                    vaadinDep.length() - "-1.0.jar".length()),
                            "1.0", "compile", true));
        }

        MojoExecution mojoExecution = new MojoExecution(new MojoDescriptor());
        PluginDescriptor pluginDescriptor = new PluginDescriptor();
        mojoExecution.getMojoDescriptor().setPluginDescriptor(pluginDescriptor);
        pluginDescriptor.setGroupId("com.vaadin.test");
        pluginDescriptor.setArtifactId("test-plugin");
        pluginDescriptor
                .setArtifacts(List.of(createArtifact("com.example.plugin",
                        "plugin-dep", "1.0", "compile", true)));
        ClassWorld classWorld = new ClassWorld("maven.api", null);
        classWorld.getRealm("maven.api")
                .addURL(Path
                        .of("src", "test", "resources",
                                "jar-without-frontend-resources.jar")
                        .toUri().toURL());
        pluginDescriptor.setClassRealm(classWorld.newRealm("maven-plugin"));

        Reflector execReflector = Reflector.of(project, mojoExecution,
                scannerConfig);

        Reflector.ReflectorClassLoader isolatedClassLoader = (Reflector.ReflectorClassLoader) execReflector
                .getIsolatedClassLoader();

        // Ensure the classloader references all dependencies
        Set<String> urlSet = Arrays.stream(isolatedClassLoader.getURLs())
                .map(URL::toExternalForm).collect(Collectors.toSet());
        assertEquals(19, urlSet.size());
        assertTrue(urlSet.contains(toURLExternalForm(outputDirectory)));
        assertTrue(urlSet
                .contains(toURLExternalForm("com.vaadin-vaadin-core-1.0.jar")));
        assertTrue(urlSet.contains(toURLExternalForm(
                "org.springframework.boot-spring-boot-1.0.jar")));
        assertTrue(urlSet.contains(
                toURLExternalForm("com.example.addon-alpha-1.0.jar")));
        assertTrue(urlSet
                .contains(toURLExternalForm("com.example.addon-beta-1.0.jar")));
        assertTrue(
                urlSet.contains(toURLExternalForm("org.test-alpha-1.0.jar")));
        assertTrue(urlSet.contains(toURLExternalForm("org.test-beta-1.0.jar")));
        assertTrue(urlSet.contains(
                toURLExternalForm("com.example.plugin-plugin-dep-1.0.jar")));
        for (String url : defaultVaadinDependencies) {
            assertTrue(urlSet.contains(toURLExternalForm(url)));
        }

        // Verify scan URLs
        urlSet = Arrays.stream(isolatedClassLoader.getUrlsToScan())
                .map(URL::toExternalForm).collect(Collectors.toSet());
        assertEquals(expectedScanURLs.size(), urlSet.size());
        for (String expectedUrl : expectedScanURLs) {
            assertTrue(urlSet.contains(toURLExternalForm(expectedUrl)),
                    "Scan URL missing in Reflector: " + expectedUrl);
        }
        // verify default excluded URLs are indeed excluded
        for (String expectedExcludedUrl : defaultVaadinDependencies) {
            if (expectedScanURLs.contains(expectedExcludedUrl)) {
                continue; // already checked as included
            }
            assertFalse(urlSet.contains(toURLExternalForm(expectedExcludedUrl)),
                    "Unexpected scan URL in Reflector: " + expectedExcludedUrl);
        }

    }

    private static String toURLExternalForm(String path) {
        if (!path.startsWith("/")) {
            path = FLAT_MAVEN_REPO_PATH + path;
        }
        return convertToUrl(new File(path)).toExternalForm();
    }

    private Artifact createArtifact(String groupId, String artifactId,
            String version, String scope, boolean addedToClasspath) {
        DefaultArtifactHandler artifactHandler = new DefaultArtifactHandler();
        artifactHandler.setAddedToClasspath(addedToClasspath);
        DefaultArtifact artifact = new DefaultArtifact(groupId, artifactId,
                version, scope, "jar", null, artifactHandler);
        artifact.setFile(
                new File(String.format(FLAT_MAVEN_REPO_PATH + "%s-%s-%s.jar",
                        groupId, artifactId, version)));
        return artifact;
    }

    public static class MyMojo extends FlowModeAbstractMojo {

        @Parameter
        String foo;

        @Parameter
        Boolean bar;

        String notAnnotated = "NOT ANNOTATED";

        public MyMojo() {
            project = new MavenProject();
            project.setGroupId("com.vaadin.test");
            project.setArtifactId("reflector-tests");
        }

        void fillFields() {
            mojoExecution = new MojoExecution(new MojoDescriptor());
            project = new MavenProject();
            foo = "foo";
            bar = true;
        }

        protected void executeInternal() {

        }

        public String getFoo() {
            return foo;
        }

        public Boolean getBar() {
            return bar;
        }

        public String getNotAnnotated() {
            return notAnnotated;
        }

        public MojoExecution getMojoExecution() {
            return mojoExecution;
        }

        public MavenProject getProject() {
            return project;
        }

    }

    public static class SubClassMojo extends MyMojo {

        @Parameter
        private String childProperty;

        @Override
        void fillFields() {
            super.fillFields();
            childProperty = "CHILD";
        }

        public String getChildProperty() {
            return childProperty;
        }
    }

    public static class FakeMavenComponent {
    }

    public static class IncompatibleFieldsMojo extends MyMojo {

        @Inject
        private FakeMavenComponent buildContext;

        @Override
        void fillFields() {
            super.fillFields();
            buildContext = new FakeMavenComponent();
        }

        public FakeMavenComponent getBuildContext() {
            return buildContext;
        }
    }

    public static class CloneableFieldsMojo extends MyMojo {

        @Parameter
        @Reflector.Cloneable
        private CloneableObject cloneableField;

        @Parameter
        private CloneableTypeObject cloneableType;

        @Override
        void fillFields() {
            cloneableField = new CloneableTypeObject();
            cloneableField.value = "TEST-CLONEABLE-FIELD";
            cloneableType = new CloneableTypeObject();
            cloneableType.value = "TEST-CLONEABLE-TYPE";
            super.fillFields();
        }

        public CloneableObject getCloneableField() {
            return cloneableField;
        }

        public CloneableTypeObject getCloneableType() {
            return cloneableType;
        }
    }

    private static class CloneableObject {
        String value;

        @Override
        public String toString() {
            return value;
        }

        public String getValue() {
            return value;
        }
    }

    @Reflector.Cloneable
    private static class CloneableTypeObject extends CloneableObject {
    }

}
