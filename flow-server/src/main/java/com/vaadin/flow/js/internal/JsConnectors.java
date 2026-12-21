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
package com.vaadin.flow.js.internal;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.vaadin.flow.dom.Element;
import com.vaadin.flow.dom.JsFunction;
import com.vaadin.flow.js.JsCall;
import com.vaadin.flow.js.JsConnectorModule;
import com.vaadin.flow.js.internal.JsDefinitionImports.Binding;
import com.vaadin.flow.js.internal.JsDefinitionImports.ModuleImport;

/**
 * The initializer that creates the connector of a definition annotated with
 * {@link JsConnectorModule}, which both the build, generating its function into
 * the bundle, and the server, sending its identifier, go by.
 * <p>
 * The initializer is a snippet function of the bundle that imports the default
 * export of the module as {@value #CONNECTOR_CLASS}, takes the name of the
 * property as its one capture, and is run by
 * {@link Element#addJsInitializer(JsFunction)}. Its identifier is computed the
 * same way as for a snippet method that declares the same JavaScript and
 * imports, so the two never clash with any other function.
 * <p>
 * For internal use only. May be renamed or removed in any release.
 */
public final class JsConnectors {

    /**
     * The name the initializer gives the default export of the module.
     */
    public static final String CONNECTOR_CLASS = "Connector";

    /**
     * The JavaScript of the initializer. It runs with the DOM node as
     * <code>this</code> and the name of the property as <code>$0</code>. A
     * property that the node already has, also an inherited one, is not
     * replaced: that is an error. The cleanup function takes the connector out
     * of the property again, so that an initializer run again on the same DOM
     * node does not find it there.
     */
    public static final String INITIALIZER_EXPRESSION = """
            if ($0 in this) {
              throw new Error(`Can not store a connector in the property '${$0}' of the element, since the element already has a property with that name. Give each connector of the element its own name with @JsConnectorModule(name = ...)`);
            }
            const connector = new Connector(this);
            this[$0] = connector;
            return () => {
              if (this[$0] === connector) {
                delete this[$0];
              }
            };""";

    private JsConnectors() {
        // Only static members
    }

    /**
     * Gets the connector module that the given definition declares itself.
     *
     * @param definitionType
     *            the definition, not <code>null</code>
     * @return the annotation, or <code>null</code> if the definition declares
     *         none
     */
    public static @Nullable JsConnectorModule findConnectorModule(
            Class<?> definitionType) {
        return definitionType.getDeclaredAnnotation(JsConnectorModule.class);
    }

    /**
     * Gets what the initializer of the given connector module imports: the
     * default export of the module as {@value #CONNECTOR_CLASS}.
     *
     * @param connectorModule
     *            the annotation, not <code>null</code>
     * @return the imports, as {@link JsDefinitionImports#collect(Class)} gives
     *         them for an interface, not <code>null</code>
     */
    public static List<ModuleImport> collectImports(
            JsConnectorModule connectorModule) {
        return List.of(new ModuleImport(connectorModule.value(),
                List.of(new Binding(CONNECTOR_CLASS, "default"))));
    }

    /**
     * Gets the identifier that the bundle registers the initializer of the
     * given connector module under.
     *
     * @param connectorModule
     *            the annotation, not <code>null</code>
     * @return the identifier, not <code>null</code>
     */
    public static String getInitializerFunctionId(
            JsConnectorModule connectorModule) {
        return JsDefinitionImports
                .functionIdWithImports(
                        JsCall.snippetFunctionId(INITIALIZER_EXPRESSION,
                                List.of(), 1, false),
                        collectImports(connectorModule));
    }

    /**
     * Creates the initializer that stores a connector of the given definition
     * in its property of the element it runs on.
     *
     * @param definitionType
     *            a definition annotated with {@link JsConnectorModule}, not
     *            <code>null</code>
     * @return the initializer, for
     *         {@link Element#addJsInitializer(JsFunction)}, not
     *         <code>null</code>
     * @throws IllegalArgumentException
     *             if the definition is not annotated with
     *             {@link JsConnectorModule}
     */
    public static JsFunction createInitializer(Class<?> definitionType) {
        JsConnectorModule connectorModule = requireConnectorModule(
                definitionType);
        return JsFunction.ofBundledFunction(
                getInitializerFunctionId(connectorModule),
                connectorModule.name());
    }

    /**
     * Gets the connector module of the given definition, failing when it has
     * none.
     *
     * @param definitionType
     *            the definition, not <code>null</code>
     * @return the annotation, not <code>null</code>
     * @throws IllegalArgumentException
     *             if the definition is not annotated with
     *             {@link JsConnectorModule}
     */
    public static JsConnectorModule requireConnectorModule(
            Class<?> definitionType) {
        JsConnectorModule connectorModule = findConnectorModule(definitionType);
        if (connectorModule == null) {
            throw new IllegalArgumentException(definitionType.getName()
                    + " is not annotated with @JsConnectorModule, which"
                    + " names the module of the connector class to create."
                    + " Annotate the interface with @JsConnectorModule, or"
                    + " use it through Element.executeJs(Class)");
        }
        return connectorModule;
    }

    /**
     * Checks that a {@link JsConnectorModule} on the given definition can work:
     * it is on a definition that extends {@link com.vaadin.flow.js.JsInvokers}
     * and names a module and a property.
     *
     * @param definitionType
     *            the definition, not <code>null</code>
     * @param kind
     *            what the definition declares, not <code>null</code>
     * @throws IllegalArgumentException
     *             if the annotation can not work on the definition
     */
    static void checkConnectorModule(Class<?> definitionType,
            JsDefinitionProxy.Kind kind) {
        JsConnectorModule connectorModule = findConnectorModule(definitionType);
        if (connectorModule == null) {
            return;
        }
        if (kind != JsDefinitionProxy.Kind.CALLS) {
            throw new IllegalArgumentException(definitionType.getName()
                    + " is annotated with @JsConnectorModule, which applies"
                    + " only to an interface that extends JsInvokers, whose"
                    + " calls run on the connector. Extend JsInvokers, or"
                    + " remove the annotation");
        }
        if (connectorModule.value().isBlank()) {
            throw new IllegalArgumentException(definitionType.getName()
                    + " is annotated with @JsConnectorModule without a"
                    + " module. Give the path of the module whose default"
                    + " export is the connector class");
        }
        if (connectorModule.name().isEmpty()) {
            throw new IllegalArgumentException(definitionType.getName()
                    + " is annotated with @JsConnectorModule with an empty"
                    + " name. Give the name of the property to store the"
                    + " connector in, or leave it out for "
                    + JsConnectorModule.DEFAULT_NAME);
        }
    }
}
