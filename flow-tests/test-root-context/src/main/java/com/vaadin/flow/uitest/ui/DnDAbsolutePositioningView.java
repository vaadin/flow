/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.uitest.ui;

import com.vaadin.flow.component.dnd.DragSource;
import com.vaadin.flow.component.dnd.DropTarget;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Pre;
import com.vaadin.flow.dom.Style;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.uitest.servlet.ViewTestLayout;

@Route(value = "com.vaadin.flow.uitest.ui.DnDAbsolutePositioningView", layout = ViewTestLayout.class)
public class DnDAbsolutePositioningView extends Div
        implements DropTarget<DnDAbsolutePositioningView> {

    {
        // Configure styles for absolutely positioned canvas
        getStyle().setPosition(Style.Position.RELATIVE);
        getStyle().setBackgroundColor("lightyellow");
        getStyle().setOverflow(Style.Overflow.HIDDEN);
        setHeight("50vh");
        setWidth("50vw");

        // Add a draggable brick, see that separately
        Brick brick = new Brick();
        add(brick);

        // Make the canvas accept drops
        setActive(true);
        addDropListener(event -> {
            int dx = event.getClientX() - brick.getStartX();
            int dy = event.getClientY() - brick.getStartY();
            brick.moveBy(dx, dy);
            log("Pixels moved x:" + dx + " y:" + dy);
        });
    }

    private void log(String msg) {
        Pre pre = new Pre(msg);
        pre.getStyle().setColor("gray");
        addComponentAsFirst(pre);
    }

    public class Brick extends Div implements DragSource<Brick> {

        private int startX;
        private int startY;

        private int offsetX = 0;
        private int offsetY = 0;

        public Brick() {
            getStyle().setPosition(Style.Position.ABSOLUTE);
            getStyle().setPadding("1em");
            getStyle().setBackgroundColor("pink");
            setDraggable(true);
            setText("DragMe");

            addDragStartListener(e -> {
                startX = e.getClientX();
                startY = e.getClientY();
            });
        }

        public int getStartX() {
            return startX;
        }

        public int getStartY() {
            return startY;
        }

        public void moveBy(int dx, int dy) {
            offsetX = offsetX + dx;
            offsetY = offsetY + dy;
            getStyle().setLeft(offsetX + "px");
            getStyle().setTop(offsetY + "px");
        }
    }

}
