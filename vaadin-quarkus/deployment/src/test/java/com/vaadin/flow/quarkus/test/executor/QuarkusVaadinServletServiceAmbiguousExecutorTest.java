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
package com.vaadin.flow.quarkus.test.executor;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.enterprise.inject.spi.DeploymentException;
import jakarta.inject.Singleton;

import java.util.concurrent.Executor;

import io.quarkus.arc.Unremovable;
import io.quarkus.test.QuarkusExtensionTest;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.vaadin.quarkus.annotation.VaadinServiceEnabled;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class QuarkusVaadinServletServiceAmbiguousExecutorTest
        extends AbstractVaadinServiceExecutorTestSupport {

    @RegisterExtension
    static final QuarkusExtensionTest config = quarkusExtensionTest(
            TestConfig.class).assertException(error -> {
                assertInstanceOf(DeploymentException.class, error);
                error = error.getCause();
                assertInstanceOf(IllegalStateException.class, error);
                assertTrue(error.getMessage()
                        .contains("at most one Executor bean"));
                assertTrue(
                        error.getMessage().contains("@VaadinServiceEnabled"));
            });

    @Override
    Executor expectedExecutor() {
        throw new AssertionError(
                "Should have failed during build due to ambiguous executor");
    }

    @ApplicationScoped
    private static class TestConfig {

        @Produces
        @Singleton
        @VaadinServiceEnabled
        @Unremovable
        Executor vaadinExecutor1() {
            return mock(Executor.class);
        }

        @Produces
        @Singleton
        @VaadinServiceEnabled
        @Unremovable
        Executor vaadinExecutor2() {
            return mock(Executor.class);
        }
    }
}
