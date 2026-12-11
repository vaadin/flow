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
package com.vaadin.flow.server;

import org.jspecify.annotations.NullMarked;

/**
 * What closes a Vaadin session once all its UIs have been closed, without
 * waiting for the HTTP session to expire.
 * <p>
 * Configured with
 * {@link InitParameters#SERVLET_PARAMETER_CLOSE_SESSIONS_WHEN_UIS_CLOSED} and
 * read with
 * {@link com.vaadin.flow.function.DeploymentConfiguration#getCloseSessionsWhenUIsClosed()}.
 * The session is closed once
 * {@link com.vaadin.flow.function.DeploymentConfiguration#getCloseSessionsWhenUIsClosedDelay()}
 * has passed without a new UI in it, so that reloading a page or reopening a
 * tab keeps the session.
 */
@NullMarked
public enum SessionCloseTrigger {

    /**
     * Sessions are not closed when their UIs are closed. They stay until the
     * HTTP session expires or the application closes them. UIs that missed
     * their heartbeats are only closed at the end of a later request to their
     * session. This is the default.
     */
    NEVER,

    /**
     * A session is closed when its last UIs were closed because they missed
     * their heartbeats, for example because the browser was closed without
     * notifying the server. If any of those last UIs was closed for another
     * reason, the session stays open.
     */
    HEARTBEAT_TIMEOUT,

    /**
     * A session is closed when all its UIs were closed, for whatever reason:
     * missed heartbeats, the browser notifying the server that the page was
     * left, or {@link com.vaadin.flow.component.UI#close()}.
     * <p>
     * A UI closed outside a request, for example from a background thread, is
     * removed from its session by the next request to the session or by the
     * next periodic check for UIs that missed their heartbeats. With heartbeats
     * disabled, only a request removes it.
     */
    ALWAYS
}
