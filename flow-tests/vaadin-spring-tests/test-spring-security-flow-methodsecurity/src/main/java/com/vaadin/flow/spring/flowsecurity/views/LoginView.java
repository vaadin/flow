/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.spring.flowsecurity.views;

import com.vaadin.flow.component.HtmlContainer;
import com.vaadin.flow.component.Tag;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Input;
import com.vaadin.flow.component.html.NativeButton;
import com.vaadin.flow.component.html.NativeLabel;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.router.Route;

@Route("my/login/page")
public class LoginView extends Div {

    public LoginView() {
        setId("login-overlay");

        Form form = new Form();
        form.getElement().setAttribute("action", "my/login/page");
        form.getElement().setAttribute("method", "post");

        form.add(new H2("Spring Security - Flow Test Application"));
        form.add(new Paragraph(
                "Login using john/john (user) or emma/emma (admin)"));

        Input username = new Input();
        username.setId("vaadinLoginUsername");
        username.getElement().setAttribute("name", "username");
        NativeLabel usernameLabel = new NativeLabel("Username");
        usernameLabel.setFor(username);
        form.add(usernameLabel, username);

        Input password = new Input();
        password.setId("vaadinLoginPassword");
        password.setType("password");
        password.getElement().setAttribute("name", "password");
        NativeLabel passwordLabel = new NativeLabel("Password");
        passwordLabel.setFor(password);
        form.add(passwordLabel, password);

        NativeButton submit = new NativeButton("Log in");
        submit.setId("login-submit");
        submit.getElement().setAttribute("type", "submit");
        form.add(submit);

        add(form);
    }

    @Tag("form")
    private static class Form extends HtmlContainer {
    }
}
