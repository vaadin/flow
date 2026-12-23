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

import java.io.IOException;
import java.lang.annotation.Annotation;
import java.lang.annotation.Repeatable;
import java.lang.reflect.AnnotatedElement;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.vaadin.flow.server.frontend.scanner.ClassFinder;
import com.vaadin.flow.server.frontend.scanner.ClassIndex;

/**
 * A class finder that scans the classes of a set of classpath entries.
 * <p>
 * The scan reads the bytecode of the classes directly, without loading them,
 * which makes it significantly faster than reflection-based approaches.
 * <p>
 * Note: Despite the class name, this implementation does not use the
 * org.reflections library. The class name is maintained for backward
 * compatibility.
 *
 * @since 2.0
 */
public class ReflectionsClassFinder implements ClassFinder, AutoCloseable {
    /**
     * System property name to be used to disable default package filtering
     * during class scan. See {@link #isInRejectedPackage(String)} and
     * {@link #DEFAULT_REJECTED_PACKAGES}
     */
    public static final String DISABLE_DEFAULT_PACKAGE_FILTER = "vaadin.classfinder.disableDefaultPackageFilter";

    private static final String[] DEFAULT_REJECTED_PACKAGES = new String[] {
            "antlr", "cglib", "ch.quos.logback", "commons-codec",
            "commons-fileupload", "commons-io", "commons-logging",
            "com.fasterxml", "tools.jackson", "com.google", "com.h2database",
            "com.helger", "com.vaadin.external.atmosphere", "com.vaadin.webjar",
            "junit", "net.bytebuddy", "org.apache", "org.aspectj",
            "org.bouncycastle", "org.dom4j", "org.easymock",
            "org.eclipse.persistence", "org.hamcrest", "org.hibernate",
            "org.javassist", "org.jboss", "org.jsoup", "org.seleniumhq",
            "org.slf4j", "org.atmosphere", "org.springframework",
            "org.webjars.bowergithub", "org.yaml",

            "java", "javax", "javafx", "com.sun", "oracle.deploy",
            "oracle.javafx", "oracle.jrockit", "oracle.jvm", "oracle.net",
            "oracle.nio", "oracle.tools", "oracle.util", "oracle.webservices",
            "oracle.xmlns",

            "com.intellij", "org.jetbrains",

            "com.vaadin.external.gwt", "javassist", "io.methvin",
            "com.github.javaparser", "oshi", "io.micrometer", "jakarta",
            "com.nimbusds", "elemental.util", "org.reflections",
            "org.aopalliance", "org.objectweb" };

    private static final Logger LOGGER = LoggerFactory
            .getLogger(ReflectionsClassFinder.class);

    private final transient ClassLoader classLoader;

    // Cache all discovered classes by annotation
    private final transient Map<String, Set<String>> annotatedClassCache;
    // Cache all discovered subclasses by parent type
    private final transient Map<String, Set<String>> subtypeCache;
    // Scanned packages for filtering
    private final transient Set<String> scannedPackages;

    /**
     * Constructor.
     *
     * @param urls
     *            the list of urls for finding classes.
     */
    public ReflectionsClassFinder(URL... urls) {
        this(new URLClassLoader(urls,
                Thread.currentThread().getContextClassLoader()), urls);
    }

    /**
     * Constructor with explicit class loader.
     *
     * @param classLoader
     *            the class loader to use for loading classes
     * @param urls
     *            the list of urls for finding classes
     */
    public ReflectionsClassFinder(ClassLoader classLoader, URL... urls) {
        this.classLoader = classLoader;
        long startTime = System.currentTimeMillis();

        // When URLs are empty or null, it means scan nothing (isolation mode)
        // Initialize with empty caches instead of scanning
        if (urls == null || urls.length == 0) {
            this.scannedPackages = Collections.emptySet();
            this.annotatedClassCache = Collections.emptyMap();
            this.subtypeCache = Collections.emptyMap();

            if (LOGGER.isDebugEnabled()) {
                LOGGER.debug(
                        "ClassFinder initialized with empty scan URLs: 0 classes scanned");
            }
            return;
        }

        // Supertypes and annotations outside these URLs, such as Component
        // from flow-server, are read from the class loader and reported too.
        ClassIndex index = ClassIndex.scan(classLoader,
                Boolean.getBoolean(DISABLE_DEFAULT_PACKAGE_FILTER)
                        ? className -> true
                        : className -> !isInRejectedPackage(className),
                urls);
        int classCount = index.classNames().size();
        this.scannedPackages = index.classNames().stream()
                .map(ReflectionsClassFinder::extractPackageName)
                .filter(pkg -> !pkg.isEmpty()).collect(Collectors.toSet());
        this.annotatedClassCache = index.annotatedClasses();
        this.subtypeCache = index.subtypes();

        long duration = System.currentTimeMillis() - startTime;
        LOGGER.info(
                "ClassFinder initialized: {} urls, {} classes scanned, {} annotation types cached, {} subtype relationships cached, took {}ms",
                urls.length, classCount, annotatedClassCache.size(),
                subtypeCache.size(), duration);
    }

    @Override
    public Set<Class<?>> getAnnotatedClasses(
            Class<? extends Annotation> clazz) {
        Set<Class<?>> classes = new LinkedHashSet<>();

        // Get directly annotated classes from cache
        Set<String> classNames = annotatedClassCache
                .getOrDefault(clazz.getName(), Collections.emptySet());

        for (String className : classNames) {
            try {
                classes.add(classLoader.loadClass(className));
            } catch (Throwable e) {
                LOGGER.debug("Can't load class {}", className, e);
            }
        }

        // Handle @Repeatable annotations
        classes.addAll(getAnnotatedByRepeatedAnnotation(clazz));

        return sortedByClassName(classes);
    }

    private Set<Class<?>> getAnnotatedByRepeatedAnnotation(
            AnnotatedElement annotationClass) {
        Repeatable repeatableAnnotation = annotationClass
                .getAnnotation(Repeatable.class);
        if (repeatableAnnotation != null) {
            Set<Class<?>> classes = new LinkedHashSet<>();
            Set<String> classNames = annotatedClassCache.getOrDefault(
                    repeatableAnnotation.value().getName(),
                    Collections.emptySet());

            for (String className : classNames) {
                try {
                    classes.add(classLoader.loadClass(className));
                } catch (Throwable e) {
                    LOGGER.debug("Can't load class {}", className, e);
                }
            }
            return classes;
        }
        return Collections.emptySet();
    }

    @Override
    public URL getResource(String name) {
        return disableJarCaching(classLoader.getResource(name));
    }

    @Override
    public List<URL> getResources(String name) throws IOException {
        return Collections.list(classLoader.getResources(name)).stream()
                .map(ReflectionsClassFinder::disableJarCaching).toList();
    }

    /**
     * Wraps a {@code jar:} URL with a handler that disables JVM-level JAR
     * caching. Prevents {@code JarFileFactory} from caching stale
     * {@code JarFile} instances across daemon builds (Gradle daemon, mvnd).
     *
     * @param url
     *            the URL to wrap, may be {@code null}
     * @return a wrapped URL with caching disabled for {@code jar:} protocol, or
     *         the original URL for other protocols or {@code null} input
     */
    public static URL disableJarCaching(URL url) {
        if (url == null || !"jar".equals(url.getProtocol())) {
            return url;
        }
        try {
            return new URL(null, url.toExternalForm(), new URLStreamHandler() {
                @Override
                protected URLConnection openConnection(URL u)
                        throws IOException {
                    URLConnection conn = new URL(u.toExternalForm())
                            .openConnection();
                    conn.setUseCaches(false);
                    return conn;
                }
            });
        } catch (MalformedURLException e) {
            return url;
        }
    }

    @Override
    public boolean shouldInspectClass(String className) {
        String packageName = extractPackageName(className);
        if (scannedPackages.contains(packageName)) {
            return classLoader.getResource(
                    className.replace('.', '/') + ".class") != null;
        }
        return false;
    }

    private static String extractPackageName(String className) {
        int dot = className.lastIndexOf('.');
        if (dot != -1) {
            return className.substring(0, dot);
        }
        return "";
    }

    @SuppressWarnings("unchecked")
    @Override
    public <T> Class<T> loadClass(String name) throws ClassNotFoundException {
        return (Class<T>) classLoader.loadClass(name);
    }

    @Override
    public <T> Set<Class<? extends T>> getSubTypesOf(Class<T> type) {
        Set<String> subtypeNames = subtypeCache.getOrDefault(type.getName(),
                Collections.emptySet());

        Set<Class<? extends T>> classes = new LinkedHashSet<>();
        for (String className : subtypeNames) {
            try {
                @SuppressWarnings("unchecked")
                Class<? extends T> clazz = (Class<? extends T>) classLoader
                        .loadClass(className);
                classes.add(clazz);
            } catch (Throwable e) {
                LOGGER.debug("Can't load class {}", className, e);
            }
        }

        return sortedByClassName(classes);
    }

    @Override
    public ClassLoader getClassLoader() {
        return classLoader;
    }

    @Override
    public void close() throws IOException {
        if (classLoader instanceof URLClassLoader) {
            LOGGER.debug("Closing URLClassLoader to release file handles");
            ((URLClassLoader) classLoader).close();
        }
    }

    private <T> Set<Class<? extends T>> sortedByClassName(
            Set<Class<? extends T>> source) {
        return source.stream().sorted(Comparator.comparing(Class::getName))
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static boolean isInRejectedPackage(String className) {
        String packageName = extractPackageName(className);
        for (String rejected : DEFAULT_REJECTED_PACKAGES) {
            if (packageName.equals(rejected)
                    || packageName.startsWith(rejected + ".")) {
                return true;
            }
        }
        return false;
    }
}
