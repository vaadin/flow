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
package com.vaadin.flow.quarkus.test;

import io.quarkus.builder.BuildChainBuilder;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.deployment.builditem.nativeimage.RuntimeInitializedPackageBuildItem;
import io.quarkus.test.QuarkusExtensionTest;
import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.junit.jupiter.api.Assertions.assertTrue;

public class NativeBuildClassesInDefaultPackageTest {

    // Start unit test with your extension loaded
    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addClass(loadClassFromDefaultPackage()))
            .overrideConfigKey("quarkus.native.enabled", "true")
            .addBuildChainCustomizer(
                    NativeBuildClassesInDefaultPackageTest::failUnlessNativeBuild);

    // The build steps for native images only run when the configuration
    // really enables a native build. Quarkus ignores a configuration key it no
    // longer supports, so without this check the test would pass on a JVM
    // build too.
    private static void failUnlessNativeBuild(BuildChainBuilder builder) {
        builder.addBuildStep(context -> {
            boolean nativeStepsRan = context
                    .consumeMulti(RuntimeInitializedPackageBuildItem.class)
                    .stream().anyMatch(item -> "org.atmosphere.util.analytics"
                            .equals(item.getPackageName()));
            if (!nativeStepsRan) {
                throw new IllegalStateException(
                        "The Vaadin build steps for native images did not run");
            }
            context.produce(new FeatureBuildItem("native-build-check"));
        }).consumes(RuntimeInitializedPackageBuildItem.class)
                .produces(FeatureBuildItem.class).build();
    }

    @Test
    public void classesInDefaultPackage_vaadinNativeSupport_scanShouldNotFail() {
        assertTrue(true,
                "Quarkus build should not fail with classes in default package");
    }

    private static Class<?> loadClassFromDefaultPackage() {
        try {
            return Class.forName("ClassInDefaultPackage");
        } catch (ClassNotFoundException e) {
            throw new RuntimeException(e);
        }
    }
}
