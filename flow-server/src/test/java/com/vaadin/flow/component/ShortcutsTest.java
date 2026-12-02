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
package com.vaadin.flow.component;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.vaadin.flow.dom.JsFunction;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsSnippets;
import com.vaadin.flow.router.RouterLink;
import com.vaadin.flow.shared.Registration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.fail;

class ShortcutsTest {

    @JsDefinition
    public interface LocatorJs extends JsSnippets {

        @JsExpression("return this.firstElementChild;")
        JsFunction locateFirstChild();
    }

    @Test
    void hasOnlyStaticMethods() {
        Method[] methods = Shortcuts.class.getDeclaredMethods();

        for (Method method : methods) {
            if (!Modifier.isStatic(method.getModifiers())) {
                fail(String.format("Method %s(%s) should be static",
                        method.getName(),
                        Stream.of(method.getParameterTypes())
                                .map(Class::getSimpleName)
                                .collect(Collectors.joining(", "))));
            }
        }
    }

    @Test
    @SuppressWarnings("removal")
    void setShortcutListenOnElementLocatorJs_storesLocatorOnComponentData() {
        final RouterLink routerLink = new RouterLink();
        final String locator = "foobar";
        final Registration registration = Shortcuts
                .setShortcutListenOnElement(locator, routerLink);

        assertEquals(JsFunction.of("return (" + locator + ");"), ComponentUtil
                .getData(routerLink, Shortcuts.ELEMENT_LOCATOR_JS_KEY));

        registration.remove();

        assertNull(ComponentUtil.getData(routerLink,
                Shortcuts.ELEMENT_LOCATOR_JS_KEY));
    }

    @Test
    @SuppressWarnings("removal")
    void setShortcutListenOnElementLocatorJs_registrationDoesNotRemoveModifiedData_nullClearsAlways() {
        final RouterLink routerLink = new RouterLink();
        final String locator = "foobar";
        final Registration registration = Shortcuts
                .setShortcutListenOnElement(locator, routerLink);

        assertEquals(JsFunction.of("return (" + locator + ");"), ComponentUtil
                .getData(routerLink, Shortcuts.ELEMENT_LOCATOR_JS_KEY));

        final JsFunction declaredLocator = JsSnippets.of(LocatorJs.class)
                .locateFirstChild();
        final Registration declaredRegistration = Shortcuts
                .setShortcutListenOnElementLocator(declaredLocator, routerLink);

        registration.remove();

        assertEquals(declaredLocator, ComponentUtil.getData(routerLink,
                Shortcuts.ELEMENT_LOCATOR_JS_KEY));

        declaredRegistration.remove();

        assertNull(ComponentUtil.getData(routerLink,
                Shortcuts.ELEMENT_LOCATOR_JS_KEY));

        Shortcuts.setShortcutListenOnElement("another", routerLink);
        final Registration nullRegistration = Shortcuts
                .setShortcutListenOnElement(null, routerLink);

        assertNull(ComponentUtil.getData(routerLink,
                Shortcuts.ELEMENT_LOCATOR_JS_KEY));

        nullRegistration.remove();
    }
}
