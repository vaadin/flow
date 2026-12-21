/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.webcomponent;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Input;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.function.SerializableRunnable;

public class LoginForm extends Div {
    private Input userName = new Input();
    private Input password = new Input();
    private List<SerializableRunnable> loginListeners = new CopyOnWriteArrayList<>();

    public LoginForm() {
        Span userLabel = new Span("Username: ");
        Span passwordLabel = new Span("Password: ");

        Span userComponent = new Span(userLabel, userName);
        Span passwordComponent = new Span(passwordLabel, password);
        userName.setId("userName");
        userName.setClassName("userName");
        password.setId("password");
        password.setClassName("password");

        add(userComponent, passwordComponent);
    }

}
