/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.server.auth;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AccessCheckResultTest {

    @Test
    void create_getsResultInstance() {
        for (AccessCheckDecision decision : AccessCheckDecision.values()) {
            AccessCheckResult result = AccessCheckResult.create(decision,
                    decision.name());
            assertEquals(decision, result.decision());
            assertEquals(decision.name(), result.reason());
        }
    }

    @Test
    void create_nullReason_throws() {
        assertThrows(IllegalArgumentException.class,
                () -> AccessCheckResult.create(null, "Something"));
    }

    @Test
    void create_denyWithoutReason_throws() {
        assertThrows(IllegalArgumentException.class,
                () -> AccessCheckResult.create(AccessCheckDecision.DENY, null));
    }

    @Test
    void create_rejectWithoutReason_throws() {
        assertThrows(IllegalArgumentException.class, () -> AccessCheckResult
                .create(AccessCheckDecision.REJECT, null));
    }

    @Test
    void deny_noReason_throws() {
        assertThrows(IllegalArgumentException.class,
                () -> AccessCheckResult.deny(null));
    }

    @Test
    void reject_noReason_throws() {
        assertThrows(IllegalArgumentException.class,
                () -> AccessCheckResult.reject(null));
    }

}
