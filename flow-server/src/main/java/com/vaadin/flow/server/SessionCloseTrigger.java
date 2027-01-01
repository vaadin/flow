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
 * When a Vaadin session is closed after all its UIs have been closed. With
 * {@link #NEVER}, the default, the Vaadin session stays open until the HTTP
 * session expires.
 * <p>
 * Set it with
 * {@link InitParameters#SERVLET_PARAMETER_CLOSE_SESSIONS_WHEN_UIS_CLOSED}. Read
 * it with
 * {@link com.vaadin.flow.function.DeploymentConfiguration#getCloseSessionsWhenUIsClosed()}.
 * <p>
 * The session is not closed right away. It first waits for
 * {@link com.vaadin.flow.function.DeploymentConfiguration#getCloseSessionsWhenUIsClosedDelay()}
 * seconds. If a new UI appears in that time, the session stays open. So
 * reloading a page or reopening a tab keeps the session.
 */
@NullMarked
public enum SessionCloseTrigger {

    /**
     * Sessions are not closed when their UIs are closed. They stay open until
     * the HTTP session expires or the application closes them. A UI that
     * stopped sending heartbeats is only closed when another request comes to
     * its session. This is the default.
     */
    NEVER,

    /**
     * The session is closed when its last UIs stopped sending heartbeats. This
     * happens, for example, when the browser was closed without telling the
     * server. If one of those last UIs was closed for another reason, the
     * session stays open.
     * <p>
     * This needs heartbeats. With a negative heartbeat interval, no UI times
     * out, so no session is closed.
     */
    HEARTBEAT_TIMEOUT,

    /**
     * The session is closed when all its UIs were closed, for any reason. The
     * reason can be missed heartbeats, a closed browser tab that told the
     * server, or a call to {@link com.vaadin.flow.component.UI#close()}.
     * <p>
     * A UI can be closed outside a request, for example from a background
     * thread. It is then removed from its session by the next request or by the
     * next background check. If heartbeats are disabled, there is no background
     * check, so only a request removes it.
     */
    ALWAYS
}
