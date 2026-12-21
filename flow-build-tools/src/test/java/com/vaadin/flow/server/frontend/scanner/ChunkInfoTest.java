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

import java.net.URL;
import java.net.URLClassLoader;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;

class ChunkInfoTest {

    @Test
    void hashCode_doesNotDependOnEnumInstanceIdentity() throws Exception {
        ChunkInfo chunk = new ChunkInfo(EntryPointType.ROUTE, "x", List.of("a"),
                false);

        // Loading the classes again gives other enum instances, like a new
        // JVM run does, so the hash must not use their identity hash codes
        URL classes = ChunkInfo.class.getProtectionDomain().getCodeSource()
                .getLocation();
        try (URLClassLoader loader = new URLClassLoader(new URL[] { classes },
                ClassLoader.getPlatformClassLoader())) {
            Class<?> typeClass = loader
                    .loadClass(EntryPointType.class.getName());
            Class<?> chunkClass = loader.loadClass(ChunkInfo.class.getName());
            assertNotSame(ChunkInfo.class, chunkClass);

            Object otherType = typeClass.getField("ROUTE").get(null);
            Object otherChunk = chunkClass
                    .getConstructor(typeClass, String.class, List.class,
                            boolean.class)
                    .newInstance(otherType, "x", List.of("a"), false);

            assertEquals(chunk.hashCode(), otherChunk.hashCode());
        }
    }
}
