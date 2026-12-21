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
package com.vaadin.flow.server;

import jakarta.servlet.ServletConfig;
import jakarta.servlet.ServletContext;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.di.Lookup;
import com.vaadin.flow.di.ResourceProvider;
import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.internal.FrontendUtils;
import com.vaadin.flow.server.BuildTimeProperties.BuildValues;
import com.vaadin.flow.server.startup.ApplicationConfiguration;

import static com.vaadin.flow.internal.FrontendUtils.PARAM_TOKEN_FILE;
import static com.vaadin.flow.internal.FrontendUtils.TOKEN_FILE;
import static com.vaadin.flow.server.Constants.VAADIN_SERVLET_RESOURCES;
import static com.vaadin.flow.server.InitParameters.SERVLET_PARAMETER_PRODUCTION_MODE;
import static com.vaadin.flow.server.startup.AbstractConfigurationFactory.DEV_FOLDER_MISSING_MESSAGE;
import static java.util.Collections.emptyMap;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DeploymentConfigurationFactoryTest {

    @TempDir
    Path temporaryFolder;
    private File tokenFile;
    private ServletContext contextMock;

    private ApplicationConfiguration appConfiguration;

    private Map<String, String> defaultServletParams = new HashMap<>();

    private static String globalUserDirValue;

    private static class NoSettings extends VaadinServlet {
    }

    private static final String PACKAGE_PRODUCTION_MODE_LOWER_CASE = NoSettings.class
            .getPackageName() + ".productionmode";

    private static class TestUI extends UI {
        private static class ServletWithEnclosingUi extends VaadinServlet {
        }
    }

    @BeforeEach
    void setup() throws IOException {
        System.setProperty("user.dir",
                temporaryFolder.toFile().getAbsolutePath());
        tokenFile = new File(temporaryFolder.toFile(),
                VAADIN_SERVLET_RESOURCES + TOKEN_FILE);
        FileUtils.writeLines(tokenFile, Arrays.asList("{", "}"));
        appConfiguration = mockApplicationConfiguration();
        contextMock = mock(ServletContext.class);

        defaultServletParams.put(PARAM_TOKEN_FILE, tokenFile.getPath());
    }

    @AfterEach
    void tearDown() {
        tokenFile.delete();
    }

    @BeforeAll
    static void setupBeforeClass() {
        globalUserDirValue = System.getProperty("user.dir");
    }

    @AfterAll
    static void tearDownAfterClass() {
        if (globalUserDirValue != null) {
            System.setProperty("user.dir", globalUserDirValue);
        }
    }

    @Test
    void servletWithEnclosingUI_hasItsNameInConfig() throws Exception {
        Class<TestUI.ServletWithEnclosingUi> servlet = TestUI.ServletWithEnclosingUi.class;

        Map<String, String> servletConfigParams = new HashMap<>(
                new HashMap<>(defaultServletParams));

        DeploymentConfiguration config = new DeploymentConfigurationFactory()
                .createDeploymentConfiguration(servlet,
                        createVaadinConfigMock(servletConfigParams,
                                Collections.singletonMap(PARAM_TOKEN_FILE,
                                        tokenFile.getPath())));

        Class<?> customUiClass = servlet.getEnclosingClass();
        assertTrue(UI.class.isAssignableFrom(customUiClass), String.format(
                "Servlet '%s' should have its enclosing class to be UI subclass, but got: '%s'",
                customUiClass, servlet));
        assertEquals(customUiClass.getName(), config.getUIClassName(),
                String.format(
                        "Expected DeploymentConfiguration for servlet '%s' to have its enclosing UI class",
                        servlet));
    }

    @Test
    void servletWithNoEnclosingUI_hasDefaultUiInConfig() throws Exception {
        Class<NoSettings> servlet = NoSettings.class;

        Map<String, String> servletConfigParams = new HashMap<>(
                defaultServletParams);

        DeploymentConfiguration config = new DeploymentConfigurationFactory()
                .createDeploymentConfiguration(servlet, createVaadinConfigMock(
                        servletConfigParams, emptyMap()));

        Class<?> notUiClass = servlet.getEnclosingClass();
        assertFalse(UI.class.isAssignableFrom(notUiClass), String.format(
                "Servlet '%s' should not have its enclosing class to be UI subclass, but got: '%s'",
                notUiClass, servlet));
        assertEquals(UI.class.getName(), config.getUIClassName(), String.format(
                "Expected DeploymentConfiguration for servlet '%s' to have its enclosing UI class",
                servlet));
    }

    @Test
    void servletConfigParametersOverrideServletContextParameters()
            throws Exception {
        Class<NoSettings> servlet = NoSettings.class;

        boolean servletConfigProductionModeValue = true;
        int servletConfigHeartbeatIntervalValue = 333;

        Map<String, String> servletConfigParams = new HashMap<>(
                defaultServletParams);
        servletConfigParams.put(SERVLET_PARAMETER_PRODUCTION_MODE,
                Boolean.toString(servletConfigProductionModeValue));
        servletConfigParams.put(
                InitParameters.SERVLET_PARAMETER_HEARTBEAT_INTERVAL,
                Integer.toString(servletConfigHeartbeatIntervalValue));

        boolean servletContextProductionModeValue = false;
        int servletContextHeartbeatIntervalValue = 444;

        Map<String, String> servletContextParams = new HashMap<>();
        servletContextParams.put(SERVLET_PARAMETER_PRODUCTION_MODE,
                Boolean.toString(servletContextProductionModeValue));
        servletContextParams.put(
                InitParameters.SERVLET_PARAMETER_HEARTBEAT_INTERVAL,
                Integer.toString(servletContextHeartbeatIntervalValue));

        DeploymentConfiguration config = new DeploymentConfigurationFactory()
                .createDeploymentConfiguration(servlet, createVaadinConfigMock(
                        servletConfigParams, servletContextParams));

        assertEquals(servletConfigProductionModeValue,
                config.isProductionMode(),
                "Unexpected value for production mode, should be the same as in servlet context parameters");
        assertEquals(servletConfigHeartbeatIntervalValue,
                config.getHeartbeatInterval(),
                "Unexpected value for heartbeat interval, should be the same as in servlet context parameters");
    }

    @Test
    void servletConfigParameter_differsFromApplicationBuildValue_errorLoggedOnlyByServlet()
            throws Exception {
        // No token file of its own, so the build values of the application
        // apply
        VaadinConfig vaadinConfig = createVaadinConfigMock(
                Map.of(SERVLET_PARAMETER_PRODUCTION_MODE, "true"), emptyMap());
        mockApplicationBuildValue("false");
        DeploymentConfigurationFactory factory = new DeploymentConfigurationFactory();

        // ServletDeployer creates this configuration for every servlet
        // registration, before the servlet itself is initialized
        Logger deployerLogger = captureErrors(() -> assertFalse(
                factory.createPropertyDeploymentConfiguration(NoSettings.class,
                        vaadinConfig).isProductionMode()));
        Logger servletLogger = captureErrors(() -> assertFalse(factory
                .createDeploymentConfiguration(NoSettings.class, vaadinConfig)
                .isProductionMode()));

        verifyNoInteractions(deployerLogger);
        verify(servletLogger).error(anyString(), anyString());
    }

    @Test
    void servletConfigParameter_differsFromOwnTokenFile_buildValueIsUsed()
            throws Exception {
        FileUtils.writeLines(tokenFile,
                Arrays.asList("{", "\"productionMode\": true", "}"));
        Map<String, String> servletConfigParams = new HashMap<>(
                defaultServletParams);
        servletConfigParams.put(SERVLET_PARAMETER_PRODUCTION_MODE, "false");

        DeploymentConfiguration config = new DeploymentConfigurationFactory()
                .createDeploymentConfiguration(NoSettings.class,
                        createVaadinConfigMock(servletConfigParams,
                                emptyMap()));

        assertTrue(config.isProductionMode());
    }

    @Test
    void servletConfigParameter_turnsOffBuiltReuseProductionBundle_strictContentSecurityPolicyIsStillRefused()
            throws Exception {
        FileUtils.writeLines(tokenFile,
                Arrays.asList("{", "\"productionMode\": true,", "\""
                        + InitParameters.REUSE_PRODUCTION_BUNDLE + "\": true",
                        "}"));
        Map<String, String> servletConfigParams = new HashMap<>(
                defaultServletParams);
        servletConfigParams.put(InitParameters.REUSE_PRODUCTION_BUNDLE,
                "false");
        servletConfigParams.put(InitParameters.CONTENT_SECURITY_POLICY,
                "strict");
        VaadinConfig vaadinConfig = createVaadinConfigMock(servletConfigParams,
                emptyMap());
        DeploymentConfigurationFactory factory = new DeploymentConfigurationFactory();

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> factory.createDeploymentConfiguration(NoSettings.class,
                        vaadinConfig));
        assertTrue(exception.getMessage()
                .contains(InitParameters.REUSE_PRODUCTION_BUNDLE));
    }

    @ParameterizedTest
    @ValueSource(strings = { SERVLET_PARAMETER_PRODUCTION_MODE,
            "productionmode" })
    void vaadinSystemProperty_noBuildValue_winsOverServletParameter(
            String servletParameterName) throws Exception {
        when(appConfiguration.isProductionMode()).thenReturn(false);
        VaadinConfig vaadinConfig = createVaadinConfigMock(
                Map.of(servletParameterName, "false"), emptyMap());

        withSystemProperty("vaadin." + SERVLET_PARAMETER_PRODUCTION_MODE,
                "true",
                () -> assertTrue(new DeploymentConfigurationFactory()
                        .createDeploymentConfiguration(NoSettings.class,
                                vaadinConfig)
                        .isProductionMode()));
    }

    @Test
    void vaadinSystemProperty_differsFromBuildValue_servletLogsNoError()
            throws Exception {
        VaadinConfig vaadinConfig = createVaadinConfigMock(emptyMap(),
                emptyMap());
        mockApplicationBuildValue("false");
        when(appConfiguration.isProductionMode()).thenReturn(false);

        // The application configuration has reported it already
        Logger logger = captureErrors(
                () -> withSystemProperty(
                        "vaadin." + SERVLET_PARAMETER_PRODUCTION_MODE, "true",
                        () -> assertFalse(
                                new DeploymentConfigurationFactory()
                                        .createDeploymentConfiguration(
                                                NoSettings.class, vaadinConfig)
                                        .isProductionMode())));

        verifyNoInteractions(logger);
    }

    @Test
    void servletConfigParameterAndVaadinSystemProperty_differFromBuildValue_servletReportsParameter()
            throws Exception {
        VaadinConfig vaadinConfig = createVaadinConfigMock(
                Map.of(SERVLET_PARAMETER_PRODUCTION_MODE, "true"), emptyMap());
        mockApplicationBuildValue("false");
        when(appConfiguration.isProductionMode()).thenReturn(false);

        Logger logger = captureErrors(
                () -> withSystemProperty(
                        "vaadin." + SERVLET_PARAMETER_PRODUCTION_MODE, "true",
                        () -> assertFalse(
                                new DeploymentConfigurationFactory()
                                        .createDeploymentConfiguration(
                                                NoSettings.class, vaadinConfig)
                                        .isProductionMode())));

        verify(logger).error(anyString(), anyString());
    }

    @Test
    void lowerCasePackageSystemProperty_differsFromBuildValue_buildValueIsUsed()
            throws Exception {
        VaadinConfig vaadinConfig = createVaadinConfigMock(emptyMap(),
                emptyMap());
        mockApplicationBuildValue("false");

        Logger logger = captureErrors(
                () -> withSystemProperty(PACKAGE_PRODUCTION_MODE_LOWER_CASE,
                        "true",
                        () -> assertFalse(
                                new DeploymentConfigurationFactory()
                                        .createDeploymentConfiguration(
                                                NoSettings.class, vaadinConfig)
                                        .isProductionMode())));

        verify(logger).error(anyString(), anyString());
    }

    @Test
    void lowerCasePackageSystemProperty_noBuildValue_systemPropertyIsUsed()
            throws Exception {
        when(appConfiguration.isProductionMode()).thenReturn(false);
        VaadinConfig vaadinConfig = createVaadinConfigMock(
                Map.of(SERVLET_PARAMETER_PRODUCTION_MODE, "false"), emptyMap());

        // The package-prefixed system property also wins over the vaadin.
        // one
        withSystemProperty(PACKAGE_PRODUCTION_MODE_LOWER_CASE, "true",
                () -> withSystemProperty(
                        "vaadin." + SERVLET_PARAMETER_PRODUCTION_MODE, "false",
                        () -> assertTrue(
                                new DeploymentConfigurationFactory()
                                        .createDeploymentConfiguration(
                                                NoSettings.class, vaadinConfig)
                                        .isProductionMode())));
    }

    private void mockApplicationBuildValue(String productionMode) {
        when(contextMock.getAttribute(BuildValues.class.getName())).thenReturn(
                new BuildValues(Map.of(SERVLET_PARAMETER_PRODUCTION_MODE,
                        productionMode)));
    }

    private static void withSystemProperty(String name, String value,
            ThrowingRunnable action) throws Exception {
        System.setProperty(name, value);
        try {
            action.run();
        } finally {
            System.clearProperty(name);
        }
    }

    private static Logger captureErrors(ThrowingRunnable action)
            throws Exception {
        Logger logger = mock(Logger.class);
        try (MockedStatic<LoggerFactory> loggerFactory = mockStatic(
                LoggerFactory.class, CALLS_REAL_METHODS)) {
            loggerFactory.when(
                    () -> LoggerFactory.getLogger(BuildTimeProperties.class))
                    .thenReturn(logger);
            action.run();
        }
        return logger;
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    @Test
    void servletConfigParameters_nullValues_ignored() throws Exception {
        Class<NoSettings> servlet = NoSettings.class;

        Map<String, String> servletConfigParams = new HashMap<>(
                defaultServletParams);
        servletConfigParams.put("someKey", null);
        servletConfigParams.put("someNotNullKey", "NOT_NULL");

        Map<String, String> servletContextParams = new HashMap<>();

        DeploymentConfiguration config = new DeploymentConfigurationFactory()
                .createDeploymentConfiguration(servlet, createVaadinConfigMock(
                        servletConfigParams, servletContextParams));

        assertFalse(config.getInitParameters().containsKey("someKey"),
                "Expecting null parameter to be ignored, but was in configuration");
        assertTrue(config.getInitParameters().containsKey("someNotNullKey"),
                "Expecting not null parameter to be in configuration, but was not");
    }

    @Test
    void should_readConfigurationFromTokenFile() throws Exception {
        FileUtils.writeLines(tokenFile,
                Arrays.asList("{", "\"productionMode\": true", "}"));

        DeploymentConfiguration config = createConfig(Collections
                .singletonMap(PARAM_TOKEN_FILE, tokenFile.getPath()));
        assertTrue(config.isProductionMode());
    }

    @Test
    void shouldThrow_tokenFileContainsNonExistingNpmFolderInDevMode()
            throws Exception {
        FileUtils.writeLines(tokenFile,
                Arrays.asList("{", "\"productionMode\": false,",
                        "\"npmFolder\": \"npm\",",
                        "\"generatedFolder\": \"generated\",",
                        "\"frontendFolder\": \"frontend\"", "}"));

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> createConfig(Collections.singletonMap(PARAM_TOKEN_FILE,
                        tokenFile.getPath())));
        assertTrue(thrown.getMessage()
                .contains(String.format(DEV_FOLDER_MISSING_MESSAGE, "npm")));
    }

    @Test
    void shouldThrow_tokenFileContainsNonExistingFrontendFolderNoNpmFolder()
            throws Exception {
        FileUtils.writeLines(tokenFile,
                Arrays.asList("{", "\"productionMode\": false,",
                        "\"frontendFolder\": \"frontend\"", "}"));

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> createConfig(Collections.singletonMap(PARAM_TOKEN_FILE,
                        tokenFile.getPath())));
        assertTrue(thrown.getMessage().contains(
                String.format(DEV_FOLDER_MISSING_MESSAGE, "frontend")));
    }

    @Test
    void shouldThrow_tokenFileContainsNonExistingFrontendFolderOutsideNpmSubFolder()
            throws Exception {
        java.nio.file.Files.createDirectories(temporaryFolder.resolve("npm"));
        String tempFolder = temporaryFolder.toFile().getAbsolutePath()
                .replace("\\", "/");
        FileUtils.writeLines(tokenFile,
                Arrays.asList("{", "\"productionMode\": false,",
                        "\"npmFolder\": \"" + tempFolder + "/npm\",",
                        "\"frontendFolder\": \"frontend\"", "}"));

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> createConfig(Collections.singletonMap(PARAM_TOKEN_FILE,
                        tokenFile.getPath())));
        assertTrue(thrown.getMessage().contains(
                String.format(DEV_FOLDER_MISSING_MESSAGE, "frontend")));
    }

    @Test
    void shouldNotThrow_tokenFileFrontendFolderInDevMode() throws Exception {
        java.nio.file.Files.createDirectories(temporaryFolder.resolve("npm"))
                .toFile();
        String tempFolder = temporaryFolder.toFile().getAbsolutePath()
                .replace("\\", "/");
        FileUtils.writeLines(tokenFile, Arrays.asList("{",
                "\"productionMode\": false,",
                "\"npmFolder\": \"" + tempFolder + "/npm\",",
                "\"frontendFolder\": \"" + tempFolder + "/npm/frontend\"",
                "}"));

        createConfig(Collections.singletonMap(PARAM_TOKEN_FILE,
                tokenFile.getPath()));
    }

    @Test
    void shouldNotThrow_tokenFileFoldersExist() throws Exception {
        java.nio.file.Files.createDirectories(temporaryFolder.resolve("npm"))
                .toFile();
        java.nio.file.Files
                .createDirectories(temporaryFolder.resolve("frontend"))
                .toFile();
        String tempFolder = temporaryFolder.toFile().getAbsolutePath()
                .replace("\\", "/");
        FileUtils.writeLines(tokenFile,
                Arrays.asList("{", "\"productionMode\": false,",
                        "\"npmFolder\": \"" + tempFolder + "/npm\",",
                        "\"frontendFolder\": \"" + tempFolder + "/frontend\"",
                        "}"));

        createConfig(Collections.singletonMap(PARAM_TOKEN_FILE,
                tokenFile.getPath()));
    }

    @Test
    void createInitParameters_valuesFromContextAreIgnored_valuesAreTakenFromservletConfig() {
        DeploymentConfigurationFactory factory = new DeploymentConfigurationFactory();

        VaadinContext context = mock(VaadinContext.class);
        VaadinConfig config = mock(VaadinConfig.class);

        when(config.getVaadinContext()).thenReturn(context);
        when(context.getAttribute(Lookup.class)).thenReturn(mock(Lookup.class));

        ApplicationConfiguration appConfig = mock(
                ApplicationConfiguration.class);

        when(config.getConfigParameterNames()).thenReturn(
                Collections.enumeration(Collections.singleton("foo")));
        when(context.getContextParameterNames()).thenReturn(
                Collections.enumeration(Collections.singleton("bar")));

        when(config.getConfigParameter("foo")).thenReturn("baz");
        when(context.getContextParameter("bar")).thenReturn("foobar");

        when(context.getAttribute(eq(ApplicationConfiguration.class), any()))
                .thenReturn(appConfig);

        Properties parameters = factory.createInitParameters(Object.class,
                config);

        assertEquals("baz", parameters.get("foo"));
        assertFalse(parameters.contains("bar"));
    }

    @Test
    void createInitParameters_valuesAreTakenFromservletConfigAndTokenFile_valuesFromTokenFileOverridenByServletConfig()
            throws Exception {
        DeploymentConfigurationFactory factory = new DeploymentConfigurationFactory();

        Set<String> stringParams = new HashSet<>(Arrays.asList(
                InitParameters.UI_PARAMETER,
                InitParameters.SERVLET_PARAMETER_REQUEST_TIMING,
                InitParameters.SERVLET_PARAMETER_HEARTBEAT_INTERVAL,
                InitParameters.SERVLET_PARAMETER_PUSH_SERVLET_MAPPING,
                InitParameters.SERVLET_PARAMETER_PUSH_SUSPEND_TIMEOUT_LONGPOLLING,
                InitParameters.SERVLET_PARAMETER_MAX_MESSAGE_SUSPEND_TIMEOUT,
                InitParameters.SERVLET_PARAMETER_POLYFILLS,
                InitParameters.SERVLET_PARAMETER_DEVMODE_VITE_OPTIONS,
                InitParameters.COMPILED_WEB_COMPONENTS_PATH,
                InitParameters.NODE_VERSION, InitParameters.NODE_DOWNLOAD_ROOT,
                InitParameters.BUILD_FOLDER,
                InitParameters.APPLICATION_IDENTIFIER,
                InitParameters.FRONTEND_EXTRA_EXTENSIONS));
        Field[] initParamFields = InitParameters.class.getDeclaredFields();
        String mockTokenJsonString = generateJsonStringFromFields(
                initParamFields, stringParams);
        VaadinConfig config = mockTokenFileViaContextParam(mockTokenJsonString);
        List<String> allParamsList = mockParamsFromFields(initParamFields,
                config, stringParams);
        allParamsList.add(FrontendUtils.PARAM_TOKEN_FILE);
        // let's not set production mode to see if token setting still
        // works
        allParamsList.removeIf(paramString -> paramString
                .equals(InitParameters.SERVLET_PARAMETER_PRODUCTION_MODE));
        when(config.getConfigParameterNames())
                .thenReturn(Collections.enumeration(allParamsList));

        VaadinContext context = mock(VaadinContext.class);

        when(config.getVaadinContext()).thenReturn(context);
        when(context.getAttribute(Lookup.class)).thenReturn(mock(Lookup.class));

        Properties parameters = factory.createInitParameters(Object.class,
                config);

        for (int i = 0; i < initParamFields.length; i++) {
            String paramName = (String) initParamFields[i].get(null);
            mockTokenJsonString += "'" + paramName + "': ";
            if (!stringParams.contains(paramName)) {
                // the build decides these, so flow-build-info.json wins
                if (paramName.equals(
                        InitParameters.SERVLET_PARAMETER_PRODUCTION_MODE)
                        || paramName.equals(
                                InitParameters.REUSE_PRODUCTION_BUNDLE)) {
                    assertEquals("true", parameters.get(paramName), paramName
                            + " (boolean parameter) does not have expected value set from token file");
                } else {
                    assertEquals("false", parameters.get(paramName), paramName
                            + " (boolean parameter) does not have expected value set from servlet config");
                }
            } else {
                assertEquals("foo", parameters.get(paramName), paramName
                        + "(string parameter) does not have expected value set from servlet config");
            }
        }
    }

    private List<String> mockParamsFromFields(Field[] fields,
            VaadinConfig config, Set<String> stringParams) {
        List<String> allParamsList = new ArrayList<String>();
        for (int i = 0; i < fields.length; i++) {
            try {
                String paramName = (String) fields[i].get(null);
                if (!stringParams.contains(paramName)) {
                    when(config.getConfigParameter(paramName))
                            .thenReturn("false");
                } else {
                    when(config.getConfigParameter(paramName))
                            .thenReturn("foo");
                }
                allParamsList.add(paramName);
            } catch (IllegalAccessException illegalAccess) {
                fail("Illegal access to InitParameters class: "
                        + illegalAccess.getMessage());
            }
        }
        return allParamsList;
    }

    private String generateJsonStringFromFields(Field[] fields,
            Set<String> stringParams) {
        String mockTokenJsonString = "{";
        for (int i = 0; i < fields.length; i++) {
            try {
                String paramName = (String) fields[i].get(null);
                mockTokenJsonString += "\"" + paramName + "\": ";
                if (!stringParams.contains(paramName)) {
                    mockTokenJsonString += "true";
                } else {
                    mockTokenJsonString += " \"bar\"";
                }

            } catch (IllegalAccessException illegalAccess) {
                fail("Illegal access to InitParameters class: "
                        + illegalAccess.getMessage());
            }
            if (i < fields.length - 1) {
                mockTokenJsonString += ",";
            }
        }
        mockTokenJsonString += " }";
        return mockTokenJsonString;
    }

    @Test
    void createInitParameters_tokenFileIsSetViaContext_externalStatsUrlIsReadFromTokenFile_predefinedProperties()
            throws Exception {
        DeploymentConfigurationFactory factory = new DeploymentConfigurationFactory();

        VaadinConfig config = mockTokenFileViaContextParam(
                "{ \"externalStatsUrl\": \"http://my.server/static/stats.json\"}");

        VaadinContext context = mock(VaadinContext.class);

        when(config.getVaadinContext()).thenReturn(context);
        when(context.getAttribute(Lookup.class)).thenReturn(mock(Lookup.class));

        Properties parameters = factory.createInitParameters(Object.class,
                config);

        assertEquals("http://my.server/static/stats.json",
                parameters.get(Constants.EXTERNAL_STATS_URL));
        assertEquals(Boolean.TRUE.toString(),
                parameters.get(Constants.EXTERNAL_STATS_FILE));
    }

    @Test
    void createInitParameters_tokenFileIsSetViaContext_externalStatsFileIsReadFromTokenFile_predefinedProperties()
            throws Exception {
        DeploymentConfigurationFactory factory = new DeploymentConfigurationFactory();

        VaadinConfig config = mockTokenFileViaContextParam(
                "{ \"externalStatsFile\": true}");

        VaadinContext context = mock(VaadinContext.class);

        when(config.getVaadinContext()).thenReturn(context);
        when(context.getAttribute(Lookup.class)).thenReturn(mock(Lookup.class));

        Properties parameters = factory.createInitParameters(Object.class,
                config);

        assertEquals(Boolean.TRUE.toString(),
                parameters.get(Constants.EXTERNAL_STATS_FILE));
    }

    @Test
    void createInitParameters_tokenFileIsSetViaContext_setPropertyFromTokenFile()
            throws Exception {
        DeploymentConfigurationFactory factory = new DeploymentConfigurationFactory();

        VaadinConfig config = mockTokenFileViaContextParam(
                "{ \"" + SERVLET_PARAMETER_PRODUCTION_MODE + "\": true}");

        VaadinContext context = mock(VaadinContext.class);

        when(config.getVaadinContext()).thenReturn(context);
        when(context.getAttribute(Lookup.class)).thenReturn(mock(Lookup.class));

        Properties parameters = factory.createInitParameters(Object.class,
                config);

        assertEquals(Boolean.TRUE.toString(),
                parameters.get(SERVLET_PARAMETER_PRODUCTION_MODE));
    }

    private VaadinConfig mockTokenFileViaContextParam(String content)
            throws IOException {
        VaadinContext context = mock(VaadinContext.class);
        VaadinConfig config = mock(VaadinConfig.class);

        ApplicationConfiguration appConfig = mock(
                ApplicationConfiguration.class);

        when(config.getConfigParameterNames())
                .thenReturn(Collections.enumeration(
                        Collections.singleton(FrontendUtils.PARAM_TOKEN_FILE)));
        when(context.getContextParameterNames())
                .thenReturn(Collections.emptyEnumeration());

        when(config.getVaadinContext()).thenReturn(context);

        File tmpFile = java.nio.file.Files
                .createTempFile(temporaryFolder, "tmp", null).toFile();
        Files.write(tmpFile.toPath(), Collections.singletonList(content));

        when(context.getContextParameter(FrontendUtils.PARAM_TOKEN_FILE))
                .thenReturn(tmpFile.getPath());

        when(config.getConfigParameter(FrontendUtils.PARAM_TOKEN_FILE))
                .thenReturn(tmpFile.toString());

        when(context.getAttribute(eq(ApplicationConfiguration.class), any()))
                .thenReturn(appConfig);

        return config;
    }

    @Test
    void externalStatsFileTrue_predefinedValuesAreNotOverridden_productionMode()
            throws Exception {
        // note that this situation shouldn't happen that the other
        // settings would be against the external usage.
        FileUtils.writeLines(tokenFile,
                Arrays.asList("{", "\"frontend.hotdeploy\": true,",
                        // production mode can be
                        // altered even when external
                        // stats are used
                        "\"productionMode\": true,",
                        "\"externalStatsFile\": true", "}"));

        DeploymentConfiguration config = createConfig(Collections
                .singletonMap(PARAM_TOKEN_FILE, tokenFile.getPath()));

        assertTrue(config.isProductionMode());
        assertTrue(config.isStatsExternal());
        assertEquals(Constants.DEFAULT_EXTERNAL_STATS_URL,
                config.getExternalStatsUrl());
    }

    @Test
    void createInitParameters_readDevModeProperties() throws Exception {
        FileUtils.writeLines(tokenFile, Arrays.asList("{",
                "\"pnpm.enable\": true,", "\"require.home.node\": true", "}"));

        DeploymentConfiguration config = createConfig(Collections
                .singletonMap(PARAM_TOKEN_FILE, tokenFile.getPath()));

        assertEquals(Boolean.TRUE.toString(), config.getInitParameters()
                .getProperty(InitParameters.SERVLET_PARAMETER_ENABLE_PNPM));
        assertEquals(Boolean.TRUE.toString(), config.getInitParameters()
                .getProperty(InitParameters.REQUIRE_HOME_NODE_EXECUTABLE));
    }

    @Test
    void createInitParameters_initParamtersAreSet_tokenDevModePropertiesAreNotSet()
            throws Exception {
        FileUtils.writeLines(tokenFile, Arrays.asList("{",
                "\"pnpm.enable\": true,", "\"require.home.node\": true", "}"));

        Map<String, String> servletConfigParams = new HashMap<>(
                defaultServletParams);
        servletConfigParams.put(InitParameters.SERVLET_PARAMETER_ENABLE_PNPM,
                Boolean.FALSE.toString());
        servletConfigParams.put(InitParameters.REQUIRE_HOME_NODE_EXECUTABLE,
                Boolean.FALSE.toString());

        DeploymentConfiguration config = createConfig(servletConfigParams);

        assertEquals(Boolean.FALSE.toString(), config.getInitParameters()
                .getProperty(InitParameters.SERVLET_PARAMETER_ENABLE_PNPM));
        assertEquals(Boolean.FALSE.toString(), config.getInitParameters()
                .getProperty(InitParameters.REQUIRE_HOME_NODE_EXECUTABLE));
    }

    @Test
    void createDeploymentConfiguration_initParametersAreNotModifiable()
            throws Exception {
        DeploymentConfiguration config = createConfig(Collections
                .singletonMap(PARAM_TOKEN_FILE, tokenFile.getPath()));

        assertThrows(UnsupportedOperationException.class,
                () -> config.getInitParameters().setProperty(
                        InitParameters.SERVLET_PARAMETER_ENABLE_PNPM,
                        Boolean.FALSE.toString()));
    }

    private DeploymentConfiguration createConfig(Map<String, String> map)
            throws Exception {
        return new DeploymentConfigurationFactory()
                .createDeploymentConfiguration(VaadinServlet.class,
                        createVaadinConfigMock(map, emptyMap()));
    }

    private VaadinConfig createVaadinConfigMock(
            Map<String, String> servletConfigParameters,
            Map<String, String> servletContextParameters) throws Exception {
        return new VaadinServletConfig(createServletConfigMock(
                servletConfigParameters, servletContextParameters));
    }

    private ApplicationConfiguration mockApplicationConfiguration() {
        VaadinContext context = new MockVaadinContext();
        ApplicationConfiguration configuration = mock(
                ApplicationConfiguration.class);
        when(configuration.isProductionMode()).thenReturn(true);
        when(configuration.getContext()).thenReturn(context);
        when(configuration.getStringProperty(anyString(), anyString()))
                .thenReturn(null);
        when(configuration.isXsrfProtectionEnabled()).thenReturn(false);

        when(configuration.getPropertyNames())
                .thenReturn(Collections.emptyEnumeration());

        return configuration;

    }

    private ServletConfig createServletConfigMock(
            Map<String, String> servletConfigParameters,
            Map<String, String> servletContextParameters) throws Exception {

        URLClassLoader classLoader = new URLClassLoader(
                new URL[] { temporaryFolder.toFile().toURI().toURL() });

        when(contextMock.getAttribute(ApplicationConfiguration.class.getName()))
                .thenReturn(appConfiguration);

        when(contextMock.getInitParameterNames()).thenReturn(
                Collections.enumeration(servletContextParameters.keySet()));
        when(contextMock.getClassLoader()).thenReturn(classLoader);

        when(contextMock.getInitParameter(anyString())).thenAnswer(answer -> {
            String name = answer.getArgument(0);
            return servletContextParameters.get(name);
        });

        ResourceProvider provider = mock(ResourceProvider.class);

        Lookup lookup = new Lookup() {

            @Override
            public <T> Collection<T> lookupAll(Class<T> serviceClass) {
                return null;
            }

            @Override
            public <T> T lookup(Class<T> serviceClass) {
                if (ResourceProvider.class.equals(serviceClass)) {
                    return serviceClass.cast(provider);
                }
                return null;
            }
        };

        when(provider
                .getApplicationResources(VAADIN_SERVLET_RESOURCES + TOKEN_FILE))
                .thenReturn(Collections.emptyList());

        when(contextMock.getAttribute(Lookup.class.getName()))
                .thenReturn(lookup);

        return new ServletConfig() {
            @Override
            public String getServletName() {
                return "whatever";
            }

            @Override
            public ServletContext getServletContext() {
                return contextMock;
            }

            @Override
            public String getInitParameter(String name) {
                return servletConfigParameters.get(name);
            }

            @Override
            public Enumeration<String> getInitParameterNames() {
                return Collections
                        .enumeration(servletConfigParameters.keySet());
            }
        };
    }

}
