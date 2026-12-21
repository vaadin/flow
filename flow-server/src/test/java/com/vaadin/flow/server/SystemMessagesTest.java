/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SystemMessagesTest {

    @Test
    void syncError_defaultValues() {
        SystemMessages messages = new CustomizedSystemMessages();

        assertNull(messages.getSyncErrorURL(), "Default URL should be null");
        assertTrue(messages.isSyncErrorNotificationEnabled(),
                "Default notification should be enabled");
        assertEquals("Synchronization Error", messages.getSyncErrorCaption(),
                "Default caption should match");
        assertEquals(
                "Your session needs to be refreshed. Click here or press ESC to reload and restore your last saved state.",
                messages.getSyncErrorMessage(), "Default message should match");
    }

    @Test
    void syncError_notificationEnabled_returnsCaptionAndMessage() {
        SystemMessages messages = new CustomizedSystemMessages();

        // By default, notification is enabled
        assertTrue(messages.isSyncErrorNotificationEnabled());
        assertNotNull(messages.getSyncErrorCaption());
        assertNotNull(messages.getSyncErrorMessage());
    }

    @Test
    void customizedSyncError_notificationDisabled_returnsNullCaptionAndMessage() {
        CustomizedSystemMessages messages = new CustomizedSystemMessages();

        messages.setSyncErrorNotificationEnabled(false);
        messages.setSyncErrorCaption("Custom Caption");
        messages.setSyncErrorMessage("Custom message text");

        assertFalse(messages.isSyncErrorNotificationEnabled(),
                "Notification should be disabled");
        assertNull(messages.getSyncErrorCaption(),
                "Caption should be null when notification is disabled");
        assertNull(messages.getSyncErrorMessage(),
                "Message should be null when notification is disabled");
    }

    @Test
    void customizedSyncError_urlNotAffectedByNotificationEnabled() {
        CustomizedSystemMessages messages = new CustomizedSystemMessages();

        messages.setSyncErrorURL("/redirect-url");
        messages.setSyncErrorNotificationEnabled(false);

        // URL should still be returned even when notification is disabled
        assertEquals("/redirect-url", messages.getSyncErrorURL());
    }
}
