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
package com.vaadin.flow.component;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.vaadin.flow.dom.Element;

import static org.junit.jupiter.api.Assertions.assertSame;

public class DetachEventTest {

    public static class TestComponent extends Component {
        public TestComponent() {
            super(new Element("div"));
        }
    }

    @Test
    public void detachEventGetUI_whenSiblingIsRemovedInDetachHook_returnsUI() {
        UI ui = new UI();
        TestComponent container = new TestComponent();
        TestComponent dialog = new TestComponent();
        TestComponent inner = new TestComponent();

        dialog.getElement().appendChild(inner.getElement());
        TestComponent view = new TestComponent() {
            @Override
            protected void onDetach(DetachEvent event) {
                dialog.removeFromParent();
            }
        };

        List<UI> seen = new ArrayList<>();
        inner.addDetachListener(event -> seen.add(event.getUI()));

        container.getElement().appendChild(dialog.getElement());
        container.getElement().appendChild(view.getElement());
        ui.add(container);

        ui.remove(container);

        assertSame(ui, seen.get(0));
    }
}
