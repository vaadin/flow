/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.spring.security;

import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.context.SecurityContextHolderStrategy;

import com.vaadin.flow.spring.SpringSecurityAutoConfiguration;

/**
 * Provides configuration of Vaadin aware {@link SecurityContextHolderStrategy}
 *
 * @deprecated A {@link SecurityContextHolderStrategy} implementation is now
 *             automatically provided by {@link SpringSecurityAutoConfiguration}
 *             and it is no more necessary to import this configuration class,
 *             which is now no-op. The default strategy implementation is
 *             {@link VaadinAwareSecurityContextHolderStrategy} and can be
 *             overridden by providing a custom bean.
 * @since 23.3.4
 */
@Deprecated(since = "25.0", forRemoval = true)
@Configuration
public class VaadinAwareSecurityContextHolderStrategyConfiguration {
}
