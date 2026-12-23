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
package com.vaadin.base.devserver.hotswap.impl;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.vaadin.base.devserver.hotswap.HotswapClassEvent;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.dependency.CssImport;
import com.vaadin.flow.component.dependency.JavaScript;
import com.vaadin.flow.component.dependency.JsModule;
import com.vaadin.flow.internal.FrontendUtils;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsDefinitionImport;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsInvokers;
import com.vaadin.flow.server.MockVaadinServletService;
import com.vaadin.flow.server.Mode;
import com.vaadin.flow.server.startup.ApplicationConfiguration;
import com.vaadin.flow.server.startup.ApplicationConfigurationFactory;
import com.vaadin.tests.util.MockDeploymentConfiguration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FrontendImportsHotswapperTest {

    @JsModule("./new-widget.js")
    static class NewWidget extends Component {
    }

    @JsModule("./registered.js")
    static class RegisteredWidget extends Component {
    }

    @JsDefinition
    @JsDefinitionImport(from = "./new-connector.js", exports = "connect")
    interface NewConnectorJs extends JsInvokers {
        @JsExpression("connect(this)")
        void connect();
    }

    private static class TestHotswapper extends FrontendImportsHotswapper {
        private final List<Class<?>> warned = new ArrayList<>();

        @Override
        void warnAboutUnregisteredImports(List<Class<?>> classes) {
            warned.addAll(classes);
            super.warnAboutUnregisteredImports(classes);
        }
    }

    @TempDir
    File projectFolder;

    private TestHotswapper hotswapper;
    private MockVaadinServletService service;
    private ApplicationConfiguration configuration;

    @BeforeEach
    void setUp() throws IOException {
        hotswapper = new TestHotswapper();
        MockDeploymentConfiguration deploymentConfiguration = new MockDeploymentConfiguration();
        deploymentConfiguration.setProjectFolder(projectFolder);
        service = new MockVaadinServletService(deploymentConfiguration);

        File frontendFolder = FrontendUtils
                .getProjectFrontendDir(deploymentConfiguration);
        for (String module : List.of("new-widget.js", "registered.js",
                "new-connector.js", "chunked.js", "chunked-connector.js")) {
            File file = new File(frontendFolder, module);
            file.getParentFile().mkdirs();
            Files.writeString(file.toPath(), "");
        }
        // What the application loaded when it started
        File imports = FrontendUtils.getFlowGeneratedImports(frontendFolder);
        imports.getParentFile().mkdirs();
        Files.writeString(imports.toPath(),
                "import 'Frontend/registered.js';\n");
        // What only a lazy route loads
        File chunk = new File(imports.getParentFile(), "chunks/chunk-1.js");
        chunk.getParentFile().mkdirs();
        Files.writeString(chunk.toPath(),
                """
                        import 'Frontend/chunked.js';
                        window.Vaadin.Flow.jsDefinitionModules["Frontend/chunked-connector.js"] = $jsDefinitionModule_0;
                        """);

        configuration = mock(ApplicationConfiguration.class);
        when(configuration.getMode())
                .thenReturn(Mode.DEVELOPMENT_FRONTEND_LIVERELOAD);
        when(service.getLookup().lookup(ApplicationConfigurationFactory.class))
                .thenReturn(context -> configuration);
    }

    @Test
    void classWithModuleTheImportsDoNotLoad_warned() {
        hotswapper.onClassesChange(new HotswapClassEvent(service,
                Set.of(NewWidget.class, RegisteredWidget.class), false));

        assertEquals(List.of(NewWidget.class), hotswapper.warned);
    }

    @JsModule("./chunked.js")
    static class ChunkedWidget extends Component {
    }

    @JsDefinition
    @JsDefinitionImport(from = "./chunked-connector.js", exports = "connect")
    interface ChunkedConnectorJs extends JsInvokers {
        @JsExpression("connect(this)")
        void connect();
    }

    @Test
    void moduleOnlyALazyRouteLoads_notWarnedButFound() {
        hotswapper.onClassesChange(new HotswapClassEvent(service,
                Set.of(ChunkedWidget.class), false));

        assertEquals(List.of(), hotswapper.warned);
        // A new class may be used on another route, which does not load it
        assertEquals(List.of(ChunkedWidget.class, ChunkedConnectorJs.class),
                FrontendImportsHotswapper.findUnregisteredImports(service, List
                        .of(ChunkedWidget.class, ChunkedConnectorJs.class)));
    }

    static class NoImports extends Component {
    }

    @CssImport("./new-styles.css")
    static class CssOnly extends Component {
    }

    // One bundled script is enough, beside one the page loads
    @JavaScript("context://other-runtime.js")
    @JavaScript("./new-script.js")
    static class BundledScript extends Component {
    }

    // Loaded by the page rather than bundled
    @JavaScript("context://runtime.js")
    @JavaScript(value = "./runtime-module.js", type = JavaScript.Type.MODULE)
    @JsModule("/root-relative.js")
    static class RuntimeScriptOnly extends Component {
    }

    @Test
    void withoutFrontendDevServer_notWarnedButEveryDeclaringClassFound() {
        when(configuration.getMode()).thenReturn(Mode.DEVELOPMENT_BUNDLE);

        hotswapper.onClassesChange(
                new HotswapClassEvent(service, Set.of(NewWidget.class), false));

        assertEquals(List.of(), hotswapper.warned);
        // The bundle is not compared, so what can not be told is found
        assertEquals(List.of(NewWidget.class, RegisteredWidget.class,
                NewConnectorJs.class, CssOnly.class, BundledScript.class),
                FrontendImportsHotswapper.findUnregisteredImports(service,
                        List.of(NewWidget.class, RegisteredWidget.class,
                                NewConnectorJs.class, NoImports.class,
                                CssOnly.class, BundledScript.class,
                                RuntimeScriptOnly.class)));
    }

    @Test
    void findUnregisteredImports_alsoFindsDefinitionImports() {
        assertEquals(List.of(NewWidget.class, NewConnectorJs.class),
                FrontendImportsHotswapper.findUnregisteredImports(service,
                        List.of(NewWidget.class, RegisteredWidget.class,
                                NewConnectorJs.class)));
    }
}
