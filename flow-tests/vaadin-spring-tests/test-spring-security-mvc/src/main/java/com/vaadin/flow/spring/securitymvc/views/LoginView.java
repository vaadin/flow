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
package com.vaadin.flow.spring.securitymvc.views;

import com.vaadin.flow.component.HtmlContainer;
import com.vaadin.flow.component.Tag;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Input;
import com.vaadin.flow.component.html.NativeButton;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.server.auth.AnonymousAllowed;

@Route("login")
@AnonymousAllowed
public class LoginView extends Div {

    public LoginView() {
        setId("login-view");

        Form form = new Form();
        form.getElement().setAttribute("action", "login");
        form.getElement().setAttribute("method", "post");

        Input username = new Input();
        username.setId("username");
        username.getElement().setAttribute("name", "username");

        Input password = new Input();
        password.setId("password");
        password.setType("password");
        password.getElement().setAttribute("name", "password");

        NativeButton submit = new NativeButton("Log in");
        submit.setId("submit");
        submit.getElement().setAttribute("type", "submit");

        form.add(username, password, submit);
        add(form);
    }

    @Tag("form")
    private static class Form extends HtmlContainer {
    }
}
