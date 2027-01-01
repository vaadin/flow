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
package com.vaadin.cdi.context;

import jakarta.enterprise.context.spi.Contextual;
import jakarta.enterprise.inject.spi.BeanManager;

import java.lang.annotation.Annotation;

import com.vaadin.cdi.annotation.BrowserTabScoped;
import com.vaadin.cdi.util.AbstractContext;
import com.vaadin.cdi.util.ContextualStorage;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.server.BrowserTab;
import com.vaadin.flow.server.VaadinSession;

/**
 * Context for {@link BrowserTabScoped @BrowserTabScoped} beans.
 * <p>
 * The beans of a browser tab are stored in the {@link BrowserTab} of the
 * current {@link UI} and destroyed with it.
 */
public class BrowserTabScopedContext extends AbstractContext {

    private static final String STORAGE_ATTRIBUTE = BrowserTabScopedContext.class
            .getName() + ".storage";

    private final BeanManager beanManager;

    /**
     * Creates a new browser tab scoped context.
     *
     * @param beanManager
     *            the bean manager
     */
    public BrowserTabScopedContext(final BeanManager beanManager) {
        super(beanManager);
        this.beanManager = beanManager;
    }

    @Override
    protected ContextualStorage getContextualStorage(Contextual<?> contextual,
            boolean createIfNotExist) {
        VaadinSession session = VaadinSession.getCurrentOrThrow();
        // Held across the lookup and the store, so that concurrent requests
        // of the same tab do not create two storages
        session.getLockInstance().lock();
        try {
            BrowserTab tab = BrowserTab.get(UI.getCurrentOrThrow());
            ContextualStorage storage = (ContextualStorage) tab
                    .getAttribute(STORAGE_ATTRIBUTE);
            if (storage == null && createIfNotExist) {
                ContextualStorage newStorage = new ContextualStorage(
                        beanManager, false, true);
                tab.setAttribute(STORAGE_ATTRIBUTE, newStorage);
                tab.addDestroyListener(destroyedTab -> AbstractContext
                        .destroyAllActive(newStorage));
                storage = newStorage;
            }
            return storage;
        } finally {
            session.getLockInstance().unlock();
        }
    }

    @Override
    public Class<? extends Annotation> getScope() {
        return BrowserTabScoped.class;
    }

    @Override
    public boolean isActive() {
        UI ui = UI.getCurrent();
        // A UI has a browser tab only once the browser has reported its
        // window name
        return VaadinSession.getCurrent() != null && ui != null
                && ui.getInternals().getExtendedClientDetails()
                        .getWindowName() != null;
    }
}
