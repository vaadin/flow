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
package com.vaadin.flow.uitest.ui;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.Tag;

/**
 * A text input that sends its value only on the {@code change} event and,
 * unlike {@link com.vaadin.flow.component.html.Input}, not before a keyboard
 * shortcut. Used to test what a shortcut sees for a component that does not
 * react to {@code vaadin-sync}.
 */
@Tag(Tag.INPUT)
public class ChangeSyncedInput extends Component {

    public ChangeSyncedInput(String id) {
        setId(id);
        getElement().setAttribute("type", "text");
        getElement().addPropertyChangeListener("value", "change", event -> {
        });
    }

    public String getValue() {
        return getElement().getProperty("value", "");
    }
}
