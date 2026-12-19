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
package com.vaadin.cdi.annotation;

import jakarta.inject.Scope;

import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import com.vaadin.flow.server.BrowserTab;

/**
 * The lifecycle of a BrowserTabScoped bean is bound to a {@link BrowserTab}.
 * The bean is shared by all the UIs that are loaded in the same browser tab, so
 * it survives a reload and navigation to another URL of the application in the
 * same tab. Another browser tab gets its own instance.
 * <p>
 * The bean is destroyed when the browser tab is destroyed, which happens some
 * time after the tab was closed or when the session is destroyed. Destruction
 * callbacks, such as {@code @PreDestroy} methods, therefore run during the
 * request of another UI, or with no request at all, and must not rely on
 * {@code UI.getCurrent()}. With eager server load, beans used while the first
 * view of a page is built belong to a temporary browser tab, which is destroyed
 * after the page has loaded if the tab already had one. See {@link BrowserTab}
 * for how browser tabs are identified and when they are destroyed.
 * <p>
 * Injection with this annotation will create a direct reference to the object
 * rather than a proxy. Injecting into a larger scope binds the instance of the
 * browser tab that is current at injection time.
 * <p>
 * The sister annotation to this is the {@link NormalBrowserTabScoped}. Both
 * annotations reference the same underlying scope, so it is possible to get
 * both a proxy and a direct reference to the same object by using different
 * annotations.
 */
@Scope
@Inherited
@Target({ ElementType.ANNOTATION_TYPE, ElementType.TYPE, ElementType.FIELD,
        ElementType.METHOD, ElementType.CONSTRUCTOR })
@Retention(RetentionPolicy.RUNTIME)
public @interface BrowserTabScoped {
}
