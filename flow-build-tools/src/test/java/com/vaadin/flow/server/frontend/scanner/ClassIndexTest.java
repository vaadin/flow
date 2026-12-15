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
import java.io.OutputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ClassIndexTest {

    private static final String MARKER = "com.vaadin.test.index.Marker";

    @TempDir
    Path temp;

    @Test
    void scan_sameClassInTwoEntries_firstEntryWins() throws Exception {
        Path annotated = writeJar("annotated.jar", false,
                Map.of("com/vaadin/test/index/Dup.class", classBytes(true)));
        Path plain = writeJar("plain.jar", false,
                Map.of("com/vaadin/test/index/Dup.class", classBytes(false)));

        assertEquals(Set.of("com.vaadin.test.index.Dup"),
                scan(annotated, plain).annotatedClasses().get(MARKER));
        assertNull(scan(plain, annotated).annotatedClasses().get(MARKER));
    }

    @Test
    void scan_multiReleaseJar_readsVersionForRunningJava() throws Exception {
        Path jar = writeJar("multi-release.jar", true,
                Map.of("com/vaadin/test/index/Dup.class", classBytes(false),
                        "META-INF/versions/9/com/vaadin/test/index/Dup.class",
                        classBytes(true)));

        ClassIndex index = scan(jar);

        assertEquals(Set.of("com.vaadin.test.index.Dup"), index.classNames());
        assertEquals(Set.of("com.vaadin.test.index.Dup"),
                index.annotatedClasses().get(MARKER));
    }

    private ClassIndex scan(Path... entries) throws Exception {
        URL[] urls = new URL[entries.length];
        for (int i = 0; i < entries.length; i++) {
            urls[i] = entries[i].toUri().toURL();
        }
        return ClassIndex.scan(getClass().getClassLoader(), name -> true, urls);
    }

    private static byte[] classBytes(boolean annotated) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC,
                "com/vaadin/test/index/Dup", null, "java/lang/Object", null);
        if (annotated) {
            writer.visitAnnotation("L" + MARKER.replace('.', '/') + ";", true)
                    .visitEnd();
        }
        writer.visitEnd();
        return writer.toByteArray();
    }

    private Path writeJar(String name, boolean multiRelease,
            Map<String, byte[]> entries) throws IOException {
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION,
                "1.0");
        if (multiRelease) {
            manifest.getMainAttributes().put(Attributes.Name.MULTI_RELEASE,
                    "true");
        }
        Path jar = temp.resolve(name);
        try (OutputStream out = Files.newOutputStream(jar);
                JarOutputStream jos = new JarOutputStream(out, manifest)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                jos.putNextEntry(new JarEntry(entry.getKey()));
                jos.write(entry.getValue());
                jos.closeEntry();
            }
        }
        return jar;
    }
}
