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
package com.vaadin.flow.server.scanner;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.dependency.NpmPackage;
import com.vaadin.flow.server.frontend.scanner.ClassFinder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReflectionsClassFinderTest {

    private static final String CLASS_TEMPLATE = "package %s;\n" + "\n"
            + "import com.vaadin.flow.component.dependency.NpmPackage;\n" + "\n"
            + "import com.vaadin.flow.component.Component;\n" + "\n"
            + "@NpmPackage(value = \"@vaadin/something\", version = \"%s\")\n"
            + "public class %s extends Component {\n" + "}\n";
    @TempDir
    Path externalModules;

    URL[] urls;
    private ClassFinder.DefaultClassFinder defaultClassFinder;

    @BeforeEach
    void setUp() throws Exception {
        urls = new URL[] {
                createTestModule("module-1", "com.vaadin.flow.test.last",
                        "ComponentN", "3.0.0"),
                createTestModule("module-2", "com.vaadin.flow.test.first",
                        "ComponentX", "1.0.0"),
                createTestModule("module-3", "com.vaadin.flow.test.middle",
                        "ComponentA", "2.0.0") };

        ClassLoader classLoader = new URLClassLoader(urls,
                Thread.currentThread().getContextClassLoader());
        defaultClassFinder = new ClassFinder.DefaultClassFinder(Set.of(
                classLoader.loadClass("com.vaadin.flow.test.last.ComponentN"),
                classLoader.loadClass("com.vaadin.flow.test.first.ComponentX"),
                classLoader
                        .loadClass("com.vaadin.flow.test.middle.ComponentA")));
    }

    @Test
    void getSubTypesOf_orderIsDeterministic() {
        List<String> a1 = toList(new ReflectionsClassFinder(urls)
                .getSubTypesOf(Component.class));
        List<String> a2 = toList(
                new ReflectionsClassFinder(urls[2], urls[0], urls[1])
                        .getSubTypesOf(Component.class));
        List<String> a3 = toList(
                new ReflectionsClassFinder(urls[1], urls[2], urls[0])
                        .getSubTypesOf(Component.class));

        assertEquals(a1, a2);
        assertEquals(a2, a3);
    }

    @Test
    void getSubTypesOf_rejectNotVaadinKnownPackages() throws Exception {
        urls = Arrays.copyOf(urls, urls.length + 1);
        urls[urls.length - 1] = createTestModule("module-4",
                "org.springframework.feature.ui", "SpringUIComponent", "2.0.0");
        Set<String> result = new ReflectionsClassFinder(urls)
                .getSubTypesOf(Component.class).stream().map(Class::getName)
                .collect(Collectors.toSet());
        assertFalse(
                result.contains(
                        "org.springframework.feature.ui.SpringUIComponent"),
                "Classes from know not-UI packages should be rejected by default");
    }

    @Test
    void getSubTypesOf_defaultRejectDisabled_scansAllPackages()
            throws Exception {
        urls = Arrays.copyOf(urls, urls.length + 1);
        urls[urls.length - 1] = createTestModule("module-4",
                "org.springframework.feature.ui", "SpringUIComponent", "2.0.0");
        System.setProperty(
                ReflectionsClassFinder.DISABLE_DEFAULT_PACKAGE_FILTER, "true");
        try {
            Set<String> result = new ReflectionsClassFinder(urls)
                    .getSubTypesOf(Component.class).stream().map(Class::getName)
                    .collect(Collectors.toSet());
            assertTrue(
                    result.contains(
                            "org.springframework.feature.ui.SpringUIComponent"),
                    "Classes from know not-UI packages should be found when default rejection is disabled");
        } finally {
            System.clearProperty(
                    ReflectionsClassFinder.DISABLE_DEFAULT_PACKAGE_FILTER);
        }
    }

    @Test
    void getAnnotatedClasses_orderIsDeterministic() {
        List<String> a1 = toList(new ReflectionsClassFinder(urls)
                .getAnnotatedClasses(NpmPackage.class));
        List<String> a2 = toList(
                new ReflectionsClassFinder(urls[2], urls[0], urls[1])
                        .getAnnotatedClasses(NpmPackage.class));
        List<String> a3 = toList(
                new ReflectionsClassFinder(urls[1], urls[2], urls[0])
                        .getAnnotatedClasses(NpmPackage.class));

        assertEquals(a1, a2);
        assertEquals(a2, a3);
    }

    @Test
    void getSubTypesOf_order_sameAsDefaultClassFinder() {
        assertEquals(toList(defaultClassFinder.getSubTypesOf(Component.class)),
                toList(new ReflectionsClassFinder(urls)
                        .getSubTypesOf(Component.class)));
    }

    @Test
    void getAnnotatedClasses_order_sameAsDefaultClassFinder() {
        assertEquals(
                toList(defaultClassFinder
                        .getAnnotatedClasses(NpmPackage.class)),
                toList(new ReflectionsClassFinder(urls)
                        .getAnnotatedClasses(NpmPackage.class)));
    }

    @Test
    void unreadableEntries_skippedAndOtherEntriesScanned() throws Exception {
        Path notExistingDir = externalModules
                .resolve(Path.of("not-existing", "target", "classes"));
        ReflectionsClassFinder finder = new ReflectionsClassFinder(
                notExistingDir.toUri().toURL(),
                new URL("http://localhost/not-a-local-file.jar"), urls[0]);
        assertEquals(List.of("com.vaadin.flow.test.last.ComponentN"),
                toList(finder.getAnnotatedClasses(NpmPackage.class)));
    }

    @Test
    void getSubTypesOf_supertypeInRejectedPackage_subclassFound()
            throws Exception {
        Path sources = externalModules.resolve("rejected-super/src");
        File buildDir = Files
                .createDirectories(
                        externalModules.resolve("rejected-super/target"))
                .toFile();
        writeSource(sources, "org.springframework.feature.ui", "SpringBase",
                "public class SpringBase extends com.vaadin.flow.component.Component {}");
        Path appSource = writeSource(sources, "com.vaadin.flow.test.app",
                "AppComponent",
                "public class AppComponent extends org.springframework.feature.ui.SpringBase {}");
        // Shares a prefix with the rejected org.yaml package only
        Path siblingSource = writeSource(sources, "org.yamlx", "YamlxComponent",
                "public class YamlxComponent extends com.vaadin.flow.component.Component {}");
        compile(appSource.toFile(), sources.toFile(), buildDir);
        compile(siblingSource.toFile(), sources.toFile(), buildDir);

        ReflectionsClassFinder finder = new ReflectionsClassFinder(
                buildDir.toURI().toURL());

        assertEquals(
                List.of("com.vaadin.flow.test.app.AppComponent",
                        "org.yamlx.YamlxComponent"),
                toList(finder.getSubTypesOf(Component.class)));
    }

    @Test
    @Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void classExtendingItself_scanCompletes() throws Exception {
        Path sources = externalModules.resolve("cycle/src");
        File buildDir = Files
                .createDirectories(externalModules.resolve("cycle/target"))
                .toFile();
        String pkg = "com.vaadin.flow.test.cycle";
        writeSource(sources, pkg, "CycB",
                "@com.vaadin.flow.component.dependency.NpmPackage(value = \"@vaadin/something\", version = \"1.0.0\")"
                        + " public class CycB {}");
        Path cycA = writeSource(sources, pkg, "CycA",
                "public class CycA extends CycB {}");
        compile(cycA.toFile(), sources.toFile(), buildDir);
        // Broken bytecode: CycA names itself as its superclass
        Path classFile = buildDir.toPath()
                .resolve(pkg.replace('.', '/') + "/CycA.class");
        String bytes = new String(Files.readAllBytes(classFile),
                StandardCharsets.ISO_8859_1);
        Files.write(classFile, bytes.replace("CycB", "CycA")
                .getBytes(StandardCharsets.ISO_8859_1));

        ReflectionsClassFinder finder = new ReflectionsClassFinder(
                buildDir.toURI().toURL());

        // CycA itself cannot be loaded, but the rest of the scan is there
        assertEquals(List.of(pkg + ".CycB"),
                toList(finder.getAnnotatedClasses(NpmPackage.class)));
    }

    @Test
    void getAnnotatedClasses_metaAnnotation_found() throws Exception {
        Path sources = externalModules.resolve("meta/src");
        File buildDir = Files
                .createDirectories(externalModules.resolve("meta/target"))
                .toFile();
        String pkg = "com.vaadin.flow.test.meta";
        writeSource(sources, pkg, "Stereotype",
                """
                        @com.vaadin.flow.component.dependency.NpmPackage(value = "@vaadin/something", version = "1.0.0")
                        @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME)
                        public @interface Stereotype {}
                        """);
        Path annotated = writeSource(sources, pkg, "Annotated",
                "@Stereotype public class Annotated {}");
        compile(annotated.toFile(), sources.toFile(), buildDir);

        ReflectionsClassFinder finder = new ReflectionsClassFinder(
                buildDir.toURI().toURL());

        assertEquals(List.of(pkg + ".Annotated", pkg + ".Stereotype"),
                toList(finder.getAnnotatedClasses(NpmPackage.class)));
    }

    private Path writeSource(Path sources, String pkg, String className,
            String body) throws IOException {
        Path dir = Files
                .createDirectories(sources.resolve(pkg.replace('.', '/')));
        Path file = dir.resolve(className + ".java");
        Files.writeString(file, "package " + pkg + ";\n\n" + body,
                StandardCharsets.UTF_8);
        return file;
    }

    @Test
    void getAnnotatedClasses_findsRepeatableAnnotations() throws Exception {
        // When a @Repeatable annotation is used multiple times, Java wraps
        // them in the container annotation. The finder should detect this and
        // find classes annotated with the container when searching for the
        // repeatable annotation.
        URL moduleUrl = createRepeatableAnnotationTestModule();
        ClassLoader classLoader = new URLClassLoader(new URL[] { moduleUrl },
                Thread.currentThread().getContextClassLoader());
        ReflectionsClassFinder finder = new ReflectionsClassFinder(classLoader,
                moduleUrl);

        Set<Class<?>> result = finder.getAnnotatedClasses(NpmPackage.class);

        Class<?> testClass = classLoader.loadClass(
                "com.vaadin.flow.test.repeatable.ComponentWithMultipleNpmPackages");

        assertTrue(result.contains(testClass),
                "Should find class with repeatable NpmPackage annotations through container");
    }

    @Test
    void indirectSubclass_foundBySupertypesAndInheritedAnnotation()
            throws Exception {
        String pkg = "com.vaadin.flow.test.indirect";
        Path sources = externalModules.resolve("indirect-test/src");
        Path sourcePkg = Files
                .createDirectories(sources.resolve(pkg.replace('.', '/')));
        File buildDir = Files
                .createDirectories(
                        externalModules.resolve("indirect-test/target"))
                .toFile();
        Files.writeString(sourcePkg.resolve("Marker.java"), """
                package %s;

                public interface Marker {
                }
                """.formatted(pkg), StandardCharsets.UTF_8);
        Files.writeString(sourcePkg.resolve("Base.java"), """
                package %s;

                import com.vaadin.flow.component.Component;
                import com.vaadin.flow.component.dependency.NpmPackage;

                @NpmPackage(value = "@vaadin/something", version = "1.0.0")
                public class Base extends Component implements Marker {
                }
                """.formatted(pkg), StandardCharsets.UTF_8);
        Path subSource = sourcePkg.resolve("Sub.java");
        Files.writeString(subSource, """
                package %s;

                public class Sub extends Base {
                }
                """.formatted(pkg), StandardCharsets.UTF_8);
        compile(subSource.toFile(), sources.toFile(), buildDir);
        URL moduleUrl = buildDir.toURI().toURL();
        ClassLoader classLoader = new URLClassLoader(new URL[] { moduleUrl },
                Thread.currentThread().getContextClassLoader());

        ReflectionsClassFinder finder = new ReflectionsClassFinder(classLoader,
                moduleUrl);

        List<String> expected = List.of(pkg + ".Base", pkg + ".Sub");
        assertEquals(expected, toList(finder.getSubTypesOf(Component.class)));
        assertEquals(expected, toList(
                finder.getSubTypesOf(classLoader.loadClass(pkg + ".Marker"))));
        assertTrue(finder.shouldInspectClass(pkg + ".Sub"));
        // Component is only known as a supertype outside the scanned URLs
        assertFalse(finder.shouldInspectClass(Component.class.getName()));

        // @Inherited is read from NpmPackage outside the scanned URLs
        assertEquals(expected,
                toList(finder.getAnnotatedClasses(NpmPackage.class)));
    }

    @Test
    void jarFile_classesFound_unreadableClassSkipped() throws Exception {
        String pkg = "com.vaadin.flow.test.jar";
        File componentJar = externalModules.resolve("component.jar").toFile();
        createTestJar(componentJar, "jar-scan", pkg, "JarComponent", "1.0.0");
        File jarFile = externalModules.resolve("scanned-component.jar")
                .toFile();
        addCorruptClass(componentJar, jarFile,
                pkg.replace('.', '/') + "/Broken.class");

        try (ReflectionsClassFinder finder = new ReflectionsClassFinder(
                jarFile.toURI().toURL())) {
            List<String> expected = List.of(pkg + ".JarComponent");
            assertEquals(expected,
                    toList(finder.getSubTypesOf(Component.class)));
            assertEquals(expected,
                    toList(finder.getAnnotatedClasses(NpmPackage.class)));
        }
    }

    /**
     * Copies a jar and adds a class entry whose compressed data is broken, so
     * that reading the entry fails.
     */
    private void addCorruptClass(File source, File target, String entryName)
            throws IOException {
        // Random bytes do not compress, so they are written as a stored
        // deflate block, which starts with its length and the length's
        // complement
        byte[] content = new byte[256];
        new Random(42).nextBytes(content);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (JarFile jar = new JarFile(source);
                JarOutputStream jos = new JarOutputStream(bytes)) {
            for (JarEntry entry : Collections.list(jar.entries())) {
                jos.putNextEntry(new JarEntry(entry.getName()));
                try (InputStream in = jar.getInputStream(entry)) {
                    in.transferTo(jos);
                }
                jos.closeEntry();
            }
            jos.putNextEntry(new JarEntry(entryName));
            jos.write(content);
            jos.closeEntry();
        }
        byte[] jarBytes = bytes.toByteArray();
        int offset = indexOf(jarBytes, content);
        assertTrue(offset >= 0, "The class bytes should be stored as is");
        jarBytes[offset - 4] ^= 0xFF;
        Files.write(target.toPath(), jarBytes);
    }

    private static int indexOf(byte[] data, byte[] part) {
        for (int i = 0; i <= data.length - part.length; i++) {
            if (Arrays.equals(data, i, i + part.length, part, 0, part.length)) {
                return i;
            }
        }
        return -1;
    }

    private URL createRepeatableAnnotationTestModule() throws IOException {
        String pkg = "com.vaadin.flow.test.repeatable";
        String className = "ComponentWithMultipleNpmPackages";
        String classSource = String.format("package %s;\n\n"
                + "import com.vaadin.flow.component.dependency.NpmPackage;\n"
                + "import com.vaadin.flow.component.Component;\n\n"
                + "@NpmPackage(value = \"@vaadin/test-package-1\", version = \"1.0.0\")\n"
                + "@NpmPackage(value = \"@vaadin/test-package-2\", version = \"2.0.0\")\n"
                + "@NpmPackage(value = \"@vaadin/test-package-3\", version = \"3.0.0\")\n"
                + "public class %s extends Component {\n}\n", pkg, className);

        File sources = Files
                .createDirectories(
                        externalModules.resolve("repeatable-test/src"))
                .toFile();
        File sourcePkg = Files
                .createDirectories(externalModules.resolve(
                        "repeatable-test/src/" + pkg.replace('.', '/')))
                .toFile();
        File buildDir = Files
                .createDirectories(
                        externalModules.resolve("repeatable-test/target"))
                .toFile();

        Path sourceFile = sourcePkg.toPath().resolve(className + ".java");
        Files.writeString(sourceFile, classSource, StandardCharsets.UTF_8);
        compile(sourceFile.toFile(), sources, buildDir);
        return buildDir.toURI().toURL();
    }

    private <X extends Class<?>> List<String> toList(Set<X> classes) {
        return classes.stream().map(Class::getName).toList();
    }

    private URL createTestModule(String moduleName, String pkg,
            String className, String npmPackageVersion) throws IOException {
        File sources = Files
                .createDirectories(externalModules.resolve(moduleName + "/src"))
                .toFile();
        File sourcePkg = Files
                .createDirectories(externalModules
                        .resolve(moduleName + "/src/" + pkg.replace('.', '/')))
                .toFile();
        File buildDir = Files
                .createDirectories(
                        externalModules.resolve(moduleName + "/target"))
                .toFile();

        Path sourceFile = sourcePkg.toPath().resolve(className + ".java");
        Files.writeString(sourceFile, String.format(CLASS_TEMPLATE, pkg,
                npmPackageVersion, className), StandardCharsets.UTF_8);
        compile(sourceFile.toFile(), sources, buildDir);
        return buildDir.toURI().toURL();
    }

    // See https://github.com/vaadin/flow/issues/15458
    @Test
    void getResource_jarUrlDisablesCaching() throws Exception {
        String pkg = "com.vaadin.flow.test.jar";
        String className = "TestComponent";

        File jarFile = Files
                .createFile(externalModules.resolve("test-component.jar"))
                .toFile();
        createTestJar(jarFile, "jar-v1", pkg, className, "1.0.0");

        try (ReflectionsClassFinder finder = new ReflectionsClassFinder(
                jarFile.toURI().toURL())) {
            URL resource = finder.getResource(
                    pkg.replace('.', '/') + "/" + className + ".class");
            assertNotNull(resource, "Resource should be found in JAR");
            assertEquals("jar", resource.getProtocol());

            URLConnection conn = resource.openConnection();
            assertFalse(conn.getUseCaches(),
                    "jar: URL connections should have caching disabled "
                            + "to prevent stale JarFileFactory entries "
                            + "under Gradle daemon");
            // Verify the resource is still readable
            try (InputStream is = conn.getInputStream()) {
                assertTrue(is.read() != -1,
                        "Should be able to read class bytes");
            }
        }
    }

    private void createTestJar(File jarFile, String moduleName, String pkg,
            String className, String npmPackageVersion) throws IOException {
        // Compile the class to a temp directory
        File sources = Files
                .createDirectories(externalModules.resolve(moduleName + "/src"))
                .toFile();
        File sourcePkg = Files
                .createDirectories(externalModules
                        .resolve(moduleName + "/src/" + pkg.replace('.', '/')))
                .toFile();
        File buildDir = Files
                .createDirectories(
                        externalModules.resolve(moduleName + "/target"))
                .toFile();

        Path sourceFile = sourcePkg.toPath().resolve(className + ".java");
        Files.writeString(sourceFile, String.format(CLASS_TEMPLATE, pkg,
                npmPackageVersion, className), StandardCharsets.UTF_8);
        compile(sourceFile.toFile(), sources, buildDir);

        // Package compiled classes into a JAR
        try (JarOutputStream jos = new JarOutputStream(
                new FileOutputStream(jarFile))) {
            Path classesRoot = buildDir.toPath();
            try (var walker = Files.walk(classesRoot)) {
                walker.filter(Files::isRegularFile).forEach(classFile -> {
                    String entryName = classesRoot.relativize(classFile)
                            .toString().replace(File.separatorChar, '/');
                    try {
                        jos.putNextEntry(new JarEntry(entryName));
                        jos.write(Files.readAllBytes(classFile));
                        jos.closeEntry();
                    } catch (IOException e) {
                        throw new RuntimeException(e);
                    }
                });
            }
        }
    }

    private void compile(File sourceFile, File sourcePath, File outputPath) {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        int result = compiler.run(null, null, null, "-d", outputPath.getPath(),
                "-sourcepath", sourcePath.getPath(), sourceFile.getPath());
        assertEquals(0, result, "Failed to compile " + sourceFile);
    }

}
