/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.component;

/**
 * Test event with a bean parameter to verify @EventData works with complex
 * types, not just primitives.
 */
@DomEvent("bean-event")
public class EventWithBeanData extends ComponentEvent<Component> {

    /**
     * Test bean for event data.
     */
    public static class MouseDetails {
        private int clientX;
        private int clientY;
        private int button;

        public MouseDetails() {
        }

        public MouseDetails(int clientX, int clientY, int button) {
            this.clientX = clientX;
            this.clientY = clientY;
            this.button = button;
        }

        public int getClientX() {
            return clientX;
        }

        public void setClientX(int clientX) {
            this.clientX = clientX;
        }

        public int getClientY() {
            return clientY;
        }

        public void setClientY(int clientY) {
            this.clientY = clientY;
        }

        public int getButton() {
            return button;
        }

        public void setButton(int button) {
            this.button = button;
        }
    }

    private final MouseDetails details;

    public EventWithBeanData(Component source, boolean fromClient,
            @EventData("event.detail") MouseDetails details) {
        super(source, fromClient);
        this.details = details;
    }

    public MouseDetails getDetails() {
        return details;
    }
}
