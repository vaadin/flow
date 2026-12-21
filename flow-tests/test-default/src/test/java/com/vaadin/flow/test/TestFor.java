/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.test;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import com.vaadin.flow.component.Component;

/**
 * Associates an integration test with the view it exercises. When present, the
 * default {@link AbstractDefaultIT#getTestPath()} derives the path to open from
 * the view's {@link com.vaadin.flow.router.Route @Route}, so the test does not
 * need to repeat the route.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface TestFor {

    /**
     * The view under test. It must declare an explicit
     * {@link com.vaadin.flow.router.Route @Route} value.
     *
     * @return the view class
     */
    Class<? extends Component> value();
}
