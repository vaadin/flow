/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.plugin.maven;

import java.util.List;

import org.apache.maven.shared.invoker.InvocationRequest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class InvocationRequestBuilderTest {

    private final String groupId = "group.id";
    private final String artifactId = "artifact.id";
    private final String version = "1.0.1";
    private final String goal = "goal";

    @Test
    void createInvocationRequest() {
        InvocationRequestBuilder requestBuilder = new InvocationRequestBuilder();
        InvocationRequest request = requestBuilder.groupId(groupId)
                .artifactId(artifactId).version(version).goal(goal)
                .createInvocationRequest();
        List<String> goals = request.getGoals();
        assertEquals(1, goals.size());

        String expectedGoal = String.format("%s:%s:%s:%s", groupId, artifactId,
                version, goal);
        String actualGoal = goals.get(0);
        assertEquals(expectedGoal, actualGoal);
    }

}
