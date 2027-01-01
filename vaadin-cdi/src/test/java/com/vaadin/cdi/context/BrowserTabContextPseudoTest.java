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

import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ContextNotActiveException;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.vaadin.cdi.annotation.BrowserTabScoped;
import com.vaadin.cdi.util.BeanProvider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class BrowserTabContextPseudoTest extends
        AbstractContextTest<BrowserTabContextPseudoTest.BrowserTabScopedTestBean> {

    private static final List<String> DESTROYED_STATES = new ArrayList<>();

    @Override
    protected Class<BrowserTabScopedTestBean> getBeanType() {
        return BrowserTabScopedTestBean.class;
    }

    @Override
    protected UnderTestContext newContextUnderTest() {
        return new BrowserTabUnderTestContext();
    }

    @Override
    protected boolean isNormalScoped() {
        return false;
    }

    @Test
    void get_newUIInSameBrowserTab_beanShared() {
        BrowserTabUnderTestContext tab = (BrowserTabUnderTestContext) createContext();
        tab.activate();
        BeanProvider.getContextualReference(getBeanType()).setState("hello");

        BrowserTabUnderTestContext reloaded = tab.reload();
        reloaded.activate();

        assertEquals("hello",
                BeanProvider.getContextualReference(getBeanType()).getState());
        assertEquals(1, TestBean.getBeanCount());
    }

    @Test
    void get_otherBrowserTabInSameSession_newBeanCreated() {
        BrowserTabUnderTestContext tab = (BrowserTabUnderTestContext) createContext();
        tab.activate();
        BeanProvider.getContextualReference(getBeanType()).setState("hello");

        BrowserTabUnderTestContext otherTab = tab.openTab();
        otherTab.activate();

        assertEquals("",
                BeanProvider.getContextualReference(getBeanType()).getState());
        assertEquals(2, TestBean.getBeanCount());
    }

    @Test
    void get_uiWithoutWindowName_contextNotActive() {
        BrowserTabUnderTestContext tab = (BrowserTabUnderTestContext) createContext();
        tab.openWithoutWindowName().activate();
        Class<BrowserTabScopedTestBean> beanType = getBeanType();

        assertThrows(ContextNotActiveException.class,
                () -> BeanProvider.getContextualReference(beanType));
    }

    @Test
    void destroyTab_otherBrowserTabCurrent_destroysOnlyOwnBean() {
        BrowserTabUnderTestContext tab = (BrowserTabUnderTestContext) createContext();
        tab.activate();
        BeanProvider.getContextualReference(getBeanType()).setState("closed");
        BrowserTabUnderTestContext otherTab = tab.openTab();
        otherTab.activate();
        otherTab.addToSession();
        BrowserTabScopedTestBean otherBean = BeanProvider
                .getContextualReference(getBeanType());
        otherBean.setState("open");
        DESTROYED_STATES.clear();

        // The cleanup runs in a request of the other tab, whose UI is current
        otherTab.destroyTabsWithoutUI();

        assertEquals(List.of("closed"), List.copyOf(DESTROYED_STATES));
        assertSame(otherBean,
                BeanProvider.getContextualReference(getBeanType()));
        assertEquals(1, TestBean.getBeanCount());
    }

    @BrowserTabScoped
    public static class BrowserTabScopedTestBean extends TestBean {

        @PreDestroy
        private void recordDestroyedState() {
            DESTROYED_STATES.add(getState());
        }
    }

}
