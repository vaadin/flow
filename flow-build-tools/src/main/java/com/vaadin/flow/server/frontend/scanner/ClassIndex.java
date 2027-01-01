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
package com.vaadin.flow.server.frontend.scanner;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.zip.ZipFile;

import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The classes found in a set of classpath entries, with their annotations and
 * supertypes, read from the bytecode without loading any class.
 * <p>
 * Supertypes and annotation types that are not in the scanned entries, such as
 * {@code Component} when only the classes of an application are scanned, are
 * read from the class loader given to
 * {@link #scan(ClassLoader, Predicate, URL...)}. The annotations of a class are
 * the ones declared on it, including the ones not retained at runtime, and the
 * {@link java.lang.annotation.Inherited} annotations of its superclasses. They
 * also include the meta-annotations of those annotations, where a
 * meta-annotation on an inherited annotation counts only if it is
 * {@link java.lang.annotation.Inherited} too.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 *
 * @param classNames
 *            the names of the scanned classes, in the order of the entries
 * @param annotatedClasses
 *            the names of the scanned classes by the name of each of their
 *            annotations
 * @param subtypes
 *            the names of the scanned classes by the name of each of their
 *            supertypes, except {@link Object}
 */
public record ClassIndex(Set<String> classNames,
        Map<String, Set<String>> annotatedClasses,
        Map<String, Set<String>> subtypes) {

    private static final String CLASS_SUFFIX = ".class";
    private static final String INHERITED = "java.lang.annotation.Inherited";
    private static final String ANNOTATION_PACKAGE = "java.lang.annotation.";

    /**
     * Scans the classes of the given classpath entries.
     * <p>
     * An entry is a directory or a jar file. An entry that does not exist is
     * skipped. When a class is in more than one entry, the first one is used. A
     * multi-release jar is read as the running Java version sees it.
     *
     * @param classLoader
     *            the class loader to read the supertypes and annotation types
     *            from that are not in the scanned entries
     * @param acceptClass
     *            tells whether a class with the given name is scanned
     * @param urls
     *            the classpath entries to scan
     * @return the index of the scanned classes
     */
    public static ClassIndex scan(ClassLoader classLoader,
            Predicate<String> acceptClass, URL... urls) {
        Map<String, ClassData> scanned = new LinkedHashMap<>();
        Arrays.stream(urls).parallel().map(url -> readEntry(url, acceptClass))
                .toList().forEach(classes -> classes
                        .forEach(data -> scanned.putIfAbsent(data.name, data)));

        Hierarchy hierarchy = new Hierarchy(classLoader, scanned);
        Map<String, Set<String>> annotatedClasses = new HashMap<>();
        Map<String, Set<String>> subtypes = new HashMap<>();
        for (ClassData data : scanned.values()) {
            for (String annotation : hierarchy.collectAnnotations(data)) {
                annotatedClasses.computeIfAbsent(annotation,
                        key -> new LinkedHashSet<>()).add(data.name);
            }
            for (String supertype : hierarchy.collectSupertypes(data.name)) {
                subtypes.computeIfAbsent(supertype,
                        key -> new LinkedHashSet<>()).add(data.name);
            }
        }
        return new ClassIndex(Collections.unmodifiableSet(scanned.keySet()),
                Collections.unmodifiableMap(annotatedClasses),
                Collections.unmodifiableMap(subtypes));
    }

    private static List<ClassData> readEntry(URL url,
            Predicate<String> acceptClass) {
        Path path;
        try {
            path = Path.of(url.toURI());
        } catch (URISyntaxException | IllegalArgumentException
                | FileSystemNotFoundException e) {
            getLogger().debug("Not scanning {}, it is not a local file", url,
                    e);
            return List.of();
        }
        try {
            if (Files.isDirectory(path)) {
                return readDirectory(path, acceptClass);
            } else if (Files.isRegularFile(path)) {
                return readJar(path, acceptClass);
            }
            getLogger().debug("Not scanning {}, it does not exist", path);
        } catch (IOException | UncheckedIOException e) {
            getLogger().warn("Unable to scan the classes of {}", path, e);
        }
        return List.of();
    }

    private static List<ClassData> readDirectory(Path directory,
            Predicate<String> acceptClass) throws IOException {
        List<ClassData> classes = new ArrayList<>();
        Files.walkFileTree(directory, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file,
                    BasicFileAttributes attributes) {
                String entryName = directory.relativize(file).toString()
                        .replace(file.getFileSystem().getSeparator(), "/");
                if (attributes.isRegularFile()
                        && isScannedClass(entryName, acceptClass)) {
                    try (InputStream stream = Files.newInputStream(file)) {
                        readClass(stream, entryName).ifPresent(classes::add);
                    } catch (IOException e) {
                        warnUnreadable(file, e);
                    }
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException e) {
                // A file or folder can be removed while a compiler writes into
                // the folder, which says nothing about the others
                warnUnreadable(file, e);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException e) {
                if (e != null) {
                    // Listing stopped part way, the files visited before
                    // are kept
                    getLogger().warn("Unable to list all the classes in {}",
                            dir, e);
                }
                return FileVisitResult.CONTINUE;
            }
        });
        return classes;
    }

    private static List<ClassData> readJar(Path jar,
            Predicate<String> acceptClass) throws IOException {
        List<ClassData> classes = new ArrayList<>();
        try (JarFile jarFile = new JarFile(jar.toFile(), false,
                ZipFile.OPEN_READ, Runtime.version())) {
            for (JarEntry entry : (Iterable<JarEntry>) jarFile
                    .versionedStream()::iterator) {
                if (isScannedClass(entry.getName(), acceptClass)) {
                    try (InputStream stream = jarFile.getInputStream(entry)) {
                        readClass(stream, entry.getName())
                                .ifPresent(classes::add);
                    } catch (IOException e) {
                        warnUnreadable(entry.getName(), e);
                    }
                }
            }
        }
        return classes;
    }

    private static void warnUnreadable(Object source, Exception e) {
        getLogger().warn("Unable to read the class {}", source, e);
    }

    private static boolean isScannedClass(String entryName,
            Predicate<String> acceptClass) {
        if (!entryName.endsWith(CLASS_SUFFIX)
                || entryName.startsWith("META-INF/")) {
            return false;
        }
        String className = toClassName(entryName);
        String simpleName = className.substring(className.lastIndexOf('.') + 1);
        return !simpleName.equals("module-info")
                && !simpleName.equals("package-info")
                && acceptClass.test(className);
    }

    private static String toClassName(String entryName) {
        return entryName
                .substring(0, entryName.length() - CLASS_SUFFIX.length())
                .replace('/', '.');
    }

    private static Optional<ClassData> readClass(InputStream stream,
            String source) throws IOException {
        ClassDataVisitor visitor = new ClassDataVisitor();
        try {
            new ClassReader(stream).accept(visitor, ClassReader.SKIP_CODE
                    | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        } catch (IllegalArgumentException | ArrayIndexOutOfBoundsException e) {
            // ASM rejects class files that are newer than it supports or that
            // are malformed, which leaves the class out of the scan
            warnUnreadable(source, e);
            return Optional.empty();
        }
        return Optional.of(visitor.toClassData());
    }

    private static Logger getLogger() {
        return LoggerFactory.getLogger(ClassIndex.class);
    }

    private record ClassData(String name, String superclass,
            List<String> interfaces, List<String> annotations) {
    }

    private static final class ClassDataVisitor extends ClassVisitor {
        private String name;
        private String superclass;
        private List<String> interfaces = List.of();
        private final List<String> annotations = new ArrayList<>();

        private ClassDataVisitor() {
            super(Opcodes.ASM9);
        }

        @Override
        public void visit(int version, int access, String name,
                String signature, String superName, String[] interfaces) {
            this.name = Type.getObjectType(name).getClassName();
            this.superclass = superName == null ? null
                    : Type.getObjectType(superName).getClassName();
            this.interfaces = Arrays.stream(interfaces)
                    .map(iface -> Type.getObjectType(iface).getClassName())
                    .toList();
        }

        @Override
        public AnnotationVisitor visitAnnotation(String descriptor,
                boolean visible) {
            annotations.add(Type.getType(descriptor).getClassName());
            return null;
        }

        private ClassData toClassData() {
            return new ClassData(name, superclass, interfaces,
                    List.copyOf(annotations));
        }
    }

    /**
     * Resolves supertypes and annotations, reading the classes that were not
     * scanned from the class loader.
     */
    private static final class Hierarchy {
        private final ClassLoader classLoader;
        private final Map<String, ClassData> classes;
        private final Map<String, Optional<ClassData>> externalClasses = new HashMap<>();
        private final Map<String, Set<String>> supertypes = new HashMap<>();
        private final Map<String, Set<String>> metaAnnotations = new HashMap<>();

        private Hierarchy(ClassLoader classLoader,
                Map<String, ClassData> classes) {
            this.classLoader = classLoader;
            this.classes = classes;
        }

        private Optional<ClassData> findClass(String name) {
            ClassData data = classes.get(name);
            if (data != null) {
                return Optional.of(data);
            }
            return externalClasses.computeIfAbsent(name, this::readExternal);
        }

        private Optional<ClassData> readExternal(String name) {
            String resource = name.replace('.', '/') + CLASS_SUFFIX;
            try (InputStream stream = classLoader
                    .getResourceAsStream(resource)) {
                return stream == null ? Optional.empty()
                        : readClass(stream, resource);
            } catch (IOException e) {
                getLogger().debug("Unable to read the class {}", resource, e);
                return Optional.empty();
            }
        }

        private List<String> getDirectAnnotations(String name) {
            return findClass(name).map(ClassData::annotations)
                    .orElse(List.of());
        }

        /**
         * Collects the superclasses and all the interfaces of a class, except
         * {@link Object}.
         */
        private Set<String> collectSupertypes(String name) {
            Set<String> result = supertypes.get(name);
            if (result != null) {
                return result;
            }
            // Guards against a cycle in broken bytecode
            supertypes.put(name, Set.of());
            Set<String> collected = new LinkedHashSet<>();
            findClass(name).ifPresent(data -> {
                List<String> direct = new ArrayList<>(data.interfaces);
                if (data.superclass != null
                        && !Object.class.getName().equals(data.superclass)) {
                    direct.add(0, data.superclass);
                }
                for (String supertype : direct) {
                    collected.add(supertype);
                    collected.addAll(collectSupertypes(supertype));
                }
            });
            supertypes.put(name, collected);
            return collected;
        }

        private Set<String> collectAnnotations(ClassData data) {
            Set<String> collected = new LinkedHashSet<>();
            for (String annotation : data.annotations) {
                collected.add(annotation);
                collected.addAll(collectMetaAnnotations(annotation));
            }
            String superclass = data.superclass;
            // Guards against a cycle in broken bytecode
            Set<String> visited = new HashSet<>();
            visited.add(data.name);
            while (superclass != null && visited.add(superclass)) {
                for (String annotation : getDirectAnnotations(superclass)) {
                    if (isInherited(annotation)) {
                        collected.add(annotation);
                        collectMetaAnnotations(annotation).stream()
                                .filter(this::isInherited)
                                .forEach(collected::add);
                    }
                }
                superclass = findClass(superclass).map(ClassData::superclass)
                        .orElse(null);
            }
            return collected;
        }

        private boolean isInherited(String annotation) {
            return getDirectAnnotations(annotation).contains(INHERITED);
        }

        private Set<String> collectMetaAnnotations(String annotation) {
            Set<String> result = metaAnnotations.get(annotation);
            if (result != null) {
                return result;
            }
            // Guards against annotations that annotate each other
            metaAnnotations.put(annotation, Set.of());
            Set<String> collected = new LinkedHashSet<>();
            for (String meta : getDirectAnnotations(annotation)) {
                // @Retention, @Target and the like describe the annotation
                // type itself rather than the annotated class
                if (!meta.startsWith(ANNOTATION_PACKAGE)) {
                    collected.add(meta);
                    collected.addAll(collectMetaAnnotations(meta));
                }
            }
            metaAnnotations.put(annotation, collected);
            return collected;
        }
    }
}
