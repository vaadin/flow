/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.uitest.ui;

import org.junit.Assert;
import org.junit.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebElement;

import com.vaadin.flow.testutil.ChromeBrowserTest;

public class TriggerRequestFullscreenIT extends ChromeBrowserTest {

    @Test
    public void clickRequestsFullscreen_andServerReceivesSuccess() {
        open();
        installResolvingFullscreenShim();

        WebElement button = findElement(By.id("go"));
        WebElement status = findElement(By.id("status"));

        button.click();

        Boolean called = (Boolean) ((JavascriptExecutor) getDriver())
                .executeScript("return window.__fsCalled === true;");
        Assert.assertTrue("requestFullscreen shim should have been invoked",
                called);

        // status sits inside the view root, which requestComponentFullscreen
        // hides while fullscreen is active — read textContent rather than
        // getText() so the assertion does not depend on visibility.
        waitUntil(d -> "ok".equals(status.getDomProperty("textContent")));
    }

    @Test
    public void requestFullscreenRejection_propagatesAsFailureWithNameAndMessage() {
        open();
        installRejectingFullscreenShim();

        WebElement button = findElement(By.id("go"));
        WebElement status = findElement(By.id("status"));

        button.click();

        // The shim rejects with a DOMException(name="NotAllowedError",
        // message="DeniedByTest") — both fields reach the server via the
        // PromiseAction.Error record.
        waitUntil(d -> status.getText() != null
                && status.getText().startsWith("err:"));
        Assert.assertEquals("err:NotAllowedError:DeniedByTest",
                status.getText());
    }

    // Replace Element.prototype.requestFullscreen with a resolving shim so the
    // IT doesn't depend on the browser actually granting fullscreen (which
    // headless CI Chrome routinely denies). The wrapped action calls
    // document.documentElement.requestFullscreen() under the hood, so shimming
    // the prototype covers both component and page modes.
    private void installResolvingFullscreenShim() {
        ((JavascriptExecutor) getDriver())
                .executeScript("window.__fsCalled = false;"
                        + "Element.prototype.requestFullscreen = function() {"
                        + "  window.__fsCalled = true;"
                        + "  return Promise.resolve();" + "};");
    }

    private void installRejectingFullscreenShim() {
        ((JavascriptExecutor) getDriver()).executeScript(
                "Element.prototype.requestFullscreen = function() {"
                        + "  return Promise.reject("
                        + "    new DOMException('DeniedByTest', 'NotAllowedError'));"
                        + "};");
    }
}
