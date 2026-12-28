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
package com.vaadin.flow.signals.shared.impl;

import java.util.List;

import com.vaadin.flow.signals.SignalCommand;
import com.vaadin.flow.signals.SignalEnvironment;

/**
 * An asynchronous signal tree for single-JVM use that dispatches
 * {@link #confirm(List)} using the default effect dispatcher from
 * {@link SignalEnvironment}. This makes the behavior consistent with clustered
 * implementations where confirmation happens asynchronously.
 * <p>
 * Changes applied while waiting for a confirmation are submitted from the
 * thread that runs that confirmation. The effect dispatcher is then looked up
 * on that thread, so if no signal environment is active there, the next batch
 * is confirmed right away on the same thread.
 *
 * @since 25.1
 */
public class LocalAsynchronousSignalTree extends AsynchronousSignalTree {

    @Override
    protected void submit(List<SignalCommand> commands) {
        SignalEnvironment.getDefaultEffectDispatcher()
                .execute(() -> confirm(commands));
    }
}
