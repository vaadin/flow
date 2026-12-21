/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.router;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Resolves the page title of a navigation target dynamically through a
 * {@link PageTitleGenerator}, without creating an instance of the navigation
 * target.
 * <p>
 * This is the instance-free counterpart of {@link HasDynamicTitle}: the title
 * is resolved purely from the navigation target class and its route parameters,
 * which makes it usable for routes that are not (and should not be)
 * instantiated, such as the entries of a breadcrumb trail or a menu.
 *
 * <pre>
 * &#64;Route("products/:productId")
 * &#64;DynamicPageTitle(ProductTitleGenerator.class)
 * public class ProductView extends Div {
 *     // ...
 * }
 * </pre>
 *
 * A {@link PageTitle} value may be declared alongside this annotation; it is
 * then handed to the generator through {@link PageTitleContext#value()} (for
 * example as an i18n message key) rather than used as the title directly.
 *
 * @author Vaadin Ltd
 * @since 25.2
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface DynamicPageTitle {

    /**
     * Gets the {@link PageTitleGenerator} type used to resolve the title.
     *
     * @return the generator type, not {@code null}
     */
    Class<? extends PageTitleGenerator> value();
}
