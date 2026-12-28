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
package com.vaadin.flow.server.startup;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URL;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.osgi.framework.Constants;
import org.osgi.service.component.annotations.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;

import com.vaadin.flow.di.Lookup;
import com.vaadin.flow.di.ResourceProvider;
import com.vaadin.flow.internal.FrontendUtils;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.server.AbstractPropertyConfiguration;
import com.vaadin.flow.server.BuildTimeProperties;
import com.vaadin.flow.server.BuildTimeProperties.BuildValues;
import com.vaadin.flow.server.VaadinContext;

import static com.vaadin.flow.internal.FrontendUtils.TOKEN_FILE;
import static com.vaadin.flow.server.Constants.VAADIN_PREFIX;
import static com.vaadin.flow.server.Constants.VAADIN_SERVLET_RESOURCES;
import static com.vaadin.flow.server.InitParameters.APPLICATION_PARAMETER_DEVMODE_ENABLE_SERIALIZE_SESSION;
import static com.vaadin.flow.server.InitParameters.SERVLET_PARAMETER_PRODUCTION_MODE;

/**
 * Default implementation of {@link ApplicationConfigurationFactory}.
 *
 * @author Vaadin Ltd
 *
 * @since 6.0
 */
@Component(service = ApplicationConfigurationFactory.class, property = Constants.SERVICE_RANKING
        + ":Integer=" + Integer.MIN_VALUE)
public class DefaultApplicationConfigurationFactory
        extends AbstractConfigurationFactory
        implements ApplicationConfigurationFactory {

    protected static class ApplicationConfigurationImpl extends
            AbstractPropertyConfiguration implements ApplicationConfiguration {

        private final VaadinContext context;

        protected ApplicationConfigurationImpl(VaadinContext context,
                Map<String, String> properties) {
            super(properties);
            this.context = context;
        }

        @Override
        public boolean isProductionMode() {
            return getBooleanProperty(SERVLET_PARAMETER_PRODUCTION_MODE, false);
        }

        @Override
        public Enumeration<String> getPropertyNames() {
            return Collections.enumeration(getProperties().keySet());
        }

        @Override
        public VaadinContext getContext() {
            return context;
        }

        @Override
        public boolean isDevModeSessionSerializationEnabled() {
            return getBooleanProperty(
                    APPLICATION_PARAMETER_DEVMODE_ENABLE_SERIALIZE_SESSION,
                    false);
        }

    }

    @Override
    public ApplicationConfiguration create(VaadinContext context) {
        Objects.requireNonNull(context);
        Map<String, String> props = new HashMap<>();
        for (final Enumeration<String> paramNames = context
                .getContextParameterNames(); paramNames.hasMoreElements();) {
            final String name = paramNames.nextElement();
            props.put(name, context.getContextParameter(name));
        }
        JsonNode buildInfo = null;
        Map<String, String> buildInfoParameters = Map.of();
        try {
            String content = getTokenFileContent(props::get);
            if (content == null) {
                content = getTokenFileFromClassloader(context);
            }
            buildInfo = content == null ? null : JacksonUtils.readTree(content);
            if (buildInfo != null) {
                buildInfoParameters = getConfigParametersUsingTokenData(
                        buildInfo);
                props.putAll(buildInfoParameters);
            }
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        BuildValues buildValues = BuildTimeProperties
                .getBuildValues(buildInfoParameters);
        context.setAttribute(BuildValues.class, buildValues);
        // The runtime never uses a value of the build setting, which check()
        // only compares with the build value
        String contentSecurityPolicy = BuildTimeProperties.CONTENT_SECURITY_POLICY;
        props.remove(contentSecurityPolicy);
        props.remove(contentSecurityPolicy.toLowerCase(Locale.ENGLISH));
        props.putAll(BuildTimeProperties.check(buildInfoParameters,
                name -> getRuntimeValue(context, name)));
        return doCreate(context, props);
    }

    /**
     * Gets the value set at runtime for a build-time property that the runtime
     * must not change, such as {@code productionMode}.
     * <p>
     * The value is checked against the value in the build info file before the
     * configuration is created, see {@link BuildTimeProperties}. The default
     * implementation reads the {@code vaadin.}-prefixed system property, then
     * the context parameter, and then the context parameter with the name in
     * lower case. Integrations override it to also read their own
     * configuration.
     *
     * @param context
     *            the Vaadin context, not {@code null}
     * @param name
     *            the property name, without the {@code vaadin.} prefix, not
     *            {@code null}
     * @return the value set at runtime, or {@code null} if it is not set
     * @since 25.5
     */
    protected @Nullable String getRuntimeValue(VaadinContext context,
            String name) {
        return BuildTimeProperties.getRuntimeValue(
                System.getProperty(VAADIN_PREFIX + name),
                context::getContextParameter, name);
    }

    /**
     * Creates application configuration instance based on provided data.
     *
     * @param context
     *            the Vaadin context, not {@code null}
     * @param properties
     *            the context parameters, not {@code null}
     * @return a new application configuration instance
     * @since 24.1
     */
    protected ApplicationConfigurationImpl doCreate(VaadinContext context,
            Map<String, String> properties) {
        Objects.requireNonNull(context);
        Objects.requireNonNull(properties);
        return new ApplicationConfigurationImpl(context, properties);
    }

    /**
     * Gets token file from the classpath using the provided {@code context}.
     * <p>
     * The {@code contextClass} may be a class which is defined in the Web
     * Application module/bundle and in this case it may be used to get Web
     * Application resources. Also a {@link VaadinContext} {@code context}
     * instance may be used to get a context of the Web Application (since the
     * {@code contextClass} may be a class not from Web Application module). In
     * WAR case it doesn't matter which class is used to get the resources (Web
     * Application classes or e.g. "flow-server" classes) since they are loaded
     * by the same {@link ClassLoader}. But in OSGi "flow-server" module classes
     * can't be used to get Web Application resources since they are in
     * different bundles.
     *
     * @param context
     *            a VaadinContext which may provide information how to get token
     *            file for the web application
     * @return the token file content
     * @throws IOException
     *             if I/O fails during access to the token file
     */
    protected String getTokenFileFromClassloader(VaadinContext context)
            throws IOException {
        String tokenResource = VAADIN_SERVLET_RESOURCES + TOKEN_FILE;

        Lookup lookup = context.getAttribute(Lookup.class);
        ResourceProvider resourceProvider = lookup
                .lookup(ResourceProvider.class);

        List<URL> resources = resourceProvider
                .getApplicationResources(tokenResource);

        // Accept resource that doesn't contain
        // 'jar!/META-INF/Vaadin/config/flow-build-info.json'
        URL resource = resources.stream()
                .filter(url -> !url.getPath().endsWith("jar!/" + tokenResource))
                .findFirst().orElse(null);
        if (resource == null && !resources.isEmpty()) {
            return getPossibleJarResource(context, resources);
        }
        return resource == null ? null
                : FrontendUtils.streamToString(resource.openStream());

    }

    /**
     * Check if the vite.generated.ts resources is inside 2 jars
     * (flow-server.jar and application.jar) if this is the case then we can
     * accept a build info file from inside jar with a single jar in the path.
     * <p>
     * Else we will accept any flow-build-info and log a warning that it may not
     * be the correct file, but it's the best we could find.
     */
    private String getPossibleJarResource(VaadinContext context,
            List<URL> resources) throws IOException {
        Objects.requireNonNull(resources);

        Lookup lookup = context.getAttribute(Lookup.class);
        ResourceProvider resourceProvider = lookup
                .lookup(ResourceProvider.class);

        assert !resources.isEmpty()
                : "Possible jar resource requires resources to be available.";

        URL viteGenerated = resourceProvider
                .getApplicationResource(FrontendUtils.VITE_GENERATED_CONFIG);

        // If vite.generated.ts is inside 2 archives then we are running
        // from a jar, as the jar of flow-server is inside the jar of the
        // application
        if (viteGenerated != null
                && countArchiveLevels(viteGenerated.getPath()) >= 2) {
            for (URL resource : resources) {
                // As we now know that we are running from a jar we can accept a
                // build info with a single jar in the path
                if (countArchiveLevels(resource.getPath()) == 1) {
                    return FrontendUtils.streamToString(resource.openStream());
                }
            }
        }
        URL firstResource = resources.get(0);
        if (resources.size() > 1) {
            String warningMessage = String.format(
                    "Unable to fully determine correct flow-build-info.%n"
                            + "Accepting file '%s' first match of '%s' possible (%s).%n"
                            + "Please verify flow-build-info file content.",
                    firstResource.getPath(), resources.size(), resources);
            getLogger().warn(warningMessage);
        } else {
            String debugMessage = String.format(
                    "Unable to fully determine correct flow-build-info.%n"
                            + "Accepting file '%s'",
                    firstResource.getPath());
            getLogger().debug(debugMessage);
        }
        return FrontendUtils.streamToString(firstResource.openStream());
    }

    /**
     * Counts inside how many archives the resource at the given path is.
     * <p>
     * Both the {@code app.jar!/} separator used for a jar opened from the file
     * system and the {@code app.jar/!} separator that Spring Boot 3.2 and newer
     * use for an archive nested in the jar of the application are counted, as a
     * path may contain one of each:
     * {@code nested:/app.jar/!BOOT-INF/lib/flow-server.jar!/vite.generated.ts}.
     *
     * @param path
     *            the path of the resource, not {@code null}
     * @return the number of archives the resource is inside of, {@code 0} if it
     *         is not inside one
     */
    private int countArchiveLevels(String path) {
        return countInstances(path, "jar!/") + countInstances(path, "jar/!");
    }

    /**
     * Counts how many times {@code value} occurs as a non-overlapping substring
     * within {@code input}.
     *
     * @param input
     *            the string to search within, not {@code null}
     * @param value
     *            the substring to count occurrences of, not {@code null} and
     *            not empty
     * @return the number of non-overlapping occurrences of {@code value} in
     *         {@code input}, or {@code 0} if none are found
     */
    private int countInstances(String input, String value) {
        int count = 0;
        int index = input.indexOf(value);
        while (index != -1) {
            count++;
            index = input.indexOf(value, index + value.length());
        }
        return count;
    }

    private Logger getLogger() {
        return LoggerFactory
                .getLogger(DefaultApplicationConfigurationFactory.class);
    }

}
