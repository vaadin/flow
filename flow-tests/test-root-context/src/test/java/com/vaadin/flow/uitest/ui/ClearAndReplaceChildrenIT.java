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

import com.vaadin.flow.testutil.ChromeBrowserTest;

public class ClearAndReplaceChildrenIT extends ChromeBrowserTest {

    /**
     * A container that is momentarily empty makes the browser clamp the scroll
     * offset of the scrollable element around it to the collapsed scroll range,
     * and the offset is not restored when the contents come back. Whether the
     * offset visibly breaks depends on how eagerly the browser clamps, so this
     * asserts the invariant that the fix provides rather than the symptom: the
     * DOM mutations replacing the contents never leave the container empty.
     */
    @Test
    public void replaceContent_containerIsNeverEmpty() {
        open();
        waitForElementPresent(By.id("scroller"));

        getCommandExecutor().executeScript(
                """
                        const content = document.getElementById('scroller').firstElementChild;
                        content.firstElementChild.dataset.replaced = 'true';
                        let childCount = content.childElementCount;
                        window.minChildCount = childCount;
                        window.maxChildCount = childCount;
                        new MutationObserver((records) => {
                          for (const record of records) {
                            childCount -= record.removedNodes.length;
                            childCount += record.addedNodes.length;
                            window.minChildCount = Math.min(window.minChildCount, childCount);
                            window.maxChildCount = Math.max(window.maxChildCount, childCount);
                          }
                        }).observe(content, { childList: true });
                        """);

        findElement(By.id("replace")).click();

        waitUntil(driver -> getCommandExecutor().executeScript(
                """
                        const content = document.getElementById('scroller').firstElementChild;
                        return content.childElementCount === 1
                            && !content.firstElementChild.dataset.replaced;
                        """));

        Long minChildCount = (Long) getCommandExecutor()
                .executeScript("return window.minChildCount;");
        Long maxChildCount = (Long) getCommandExecutor()
                .executeScript("return window.maxChildCount;");

        // the replacement and the old contents overlap, which also proves the
        // observer saw both mutations rather than the counts being untouched
        Assert.assertEquals(
                "The replacement should be added before the old contents are removed",
                2L, maxChildCount.longValue());
        Assert.assertEquals(
                "The container should never be emptied while its contents are replaced",
                1L, minChildCount.longValue());
    }
}
