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
package com.vaadin.flow.dom;

/**
 * Constants for common element attribute, property, style names.
 *
 * @author Vaadin Ltd
 * @since 1.0
 */
public class ElementConstants {

    /**
     * The style property for width.
     */
    public static final String STYLE_WIDTH = "width";
    /**
     * The style property for min-width.
     * 
     * @since 1.3
     */
    public static final String STYLE_MIN_WIDTH = "min-width";
    /**
     * The style property for max-width.
     * 
     * @since 1.3
     */
    public static final String STYLE_MAX_WIDTH = "max-width";
    /**
     * The style property for height.
     */
    public static final String STYLE_HEIGHT = "height";
    /**
     * The style property for min-height.
     * 
     * @since 1.3
     */
    public static final String STYLE_MIN_HEIGHT = "min-height";
    /**
     * The style property for max-height.
     * 
     * @since 1.3
     */
    public static final String STYLE_MAX_HEIGHT = "max-height";
    /**
     * The style property for background.
     * 
     * @since 24.3
     */
    public static final String STYLE_BACKGROUND = "background";
    /**
     * The style property for background-color.
     * 
     * @since 24.3
     */
    public static final String STYLE_BACKGROUND_COLOR = "background-color";
    /**
     * The style property for background-image.
     * 
     * @since 24.3
     */
    public static final String STYLE_BACKGROUND_IMAGE = "background-image";
    /**
     * The style property for background-position.
     * 
     * @since 24.9
     */
    public static final String STYLE_BACKGROUND_POSITION = "background-position";
    /**
     * The style property for background-size.
     * 
     * @since 24.9
     */
    public static final String STYLE_BACKGROUND_SIZE = "background-size";
    /**
     * The style property for color.
     */
    public static final String STYLE_COLOR = "color";
    /**
     * The style property for border.
     * 
     * @since 24.3
     */
    public static final String STYLE_BORDER = "border";
    /**
     * The style property for border-left.
     * 
     * @since 24.3
     */
    public static final String STYLE_BORDER_LEFT = "border-left";
    /**
     * The style property for border-right.
     * 
     * @since 24.3
     */
    public static final String STYLE_BORDER_RIGHT = "border-right";
    /**
     * The style property for border-top.
     * 
     * @since 24.3
     */
    public static final String STYLE_BORDER_TOP = "border-top";
    /**
     * The style property for border-bottom.
     * 
     * @since 24.3
     */
    public static final String STYLE_BORDER_BOTTOM = "border-bottom";
    /**
     * The style property for border-radius.
     * 
     * @since 24.3
     */
    public static final String STYLE_BORDER_RADIUS = "border-radius";
    /**
     * The style property for box-sizing.
     * 
     * @since 24.3
     */
    public static final String STYLE_BOX_SIZING = "box-sizing";
    /**
     * The style property for box-shadow.
     * 
     * @since 24.3
     */
    public static final String STYLE_BOX_SHADOW = "box-shadow";
    /**
     * The style property for clear.
     * 
     * @since 24.3
     */
    public static final String STYLE_CLEAR = "clear";
    /**
     * The style property for cursor.
     * 
     * @since 24.3
     */
    public static final String STYLE_CURSOR = "cursor";
    /**
     * The style property for color-scheme.
     * 
     * @since 25.0
     */
    public static final String STYLE_COLOR_SCHEME = "color-scheme";
    /**
     * The style property for display.
     * 
     * @since 24.3
     */
    public static final String STYLE_DISPLAY = "display";
    /**
     * The style property for float.
     * 
     * @since 24.3
     */
    public static final String STYLE_FLOAT = "float";
    /**
     * The style property for filter.
     * 
     * @since 24.9
     */
    public static final String STYLE_FILTER = "filter";
    /**
     * The style property for font.
     * 
     * @since 24.3
     */
    public static final String STYLE_FONT = "font";
    /**
     * The style property for gap.
     * 
     * @since 24.9
     */
    public static final String STYLE_GAP = "gap";
    /**
     * The style property for margin.
     * 
     * @since 24.3
     */
    public static final String STYLE_MARGIN = "margin";
    /**
     * The style property for margin-left.
     * 
     * @since 24.3
     */
    public static final String STYLE_MARGIN_LEFT = "margin-left";
    /**
     * The style property for margin-right.
     * 
     * @since 24.3
     */
    public static final String STYLE_MARGIN_RIGHT = "margin-right";
    /**
     * The style property for margin-top.
     * 
     * @since 24.3
     */
    public static final String STYLE_MARGIN_TOP = "margin-top";
    /**
     * The style property for margin-bottom.
     * 
     * @since 24.3
     */
    public static final String STYLE_MARGIN_BOTTOM = "margin-bottom";
    /**
     * The style property for margin-inline-start.
     * 
     * @since 24.3
     */
    public static final String STYLE_MARGIN_INLINE_START = "margin-inline-start";
    /**
     * The style property for margin-inline-end.
     * 
     * @since 24.3
     */
    public static final String STYLE_MARGIN_INLINE_END = "margin-inline-end";
    /**
     * The style property for outline.
     * 
     * @since 24.3
     */
    public static final String STYLE_OUTLINE = "outline";
    /**
     * The style property for opacity.
     * 
     * @since 24.3
     */
    public static final String STYLE_OPACITY = "opacity";
    /**
     * The style property for overflow.
     * 
     * @since 24.3
     */
    public static final String STYLE_OVERFLOW = "overflow";
    /**
     * The style property for padding.
     * 
     * @since 24.3
     */
    public static final String STYLE_PADDING = "padding";
    /**
     * The style property for padding-left.
     * 
     * @since 24.3
     */
    public static final String STYLE_PADDING_LEFT = "padding-left";
    /**
     * The style property for padding-right.
     * 
     * @since 24.3
     */
    public static final String STYLE_PADDING_RIGHT = "padding-right";
    /**
     * The style property for padding-top.
     * 
     * @since 24.3
     */
    public static final String STYLE_PADDING_TOP = "padding-top";
    /**
     * The style property for padding-bottom.
     * 
     * @since 24.3
     */
    public static final String STYLE_PADDING_BOTTOM = "padding-bottom";
    /**
     * The style property for position.
     * 
     * @since 24.3
     */
    public static final String STYLE_POSITION = "position";
    /**
     * The style property for scale.
     * 
     * @since 24.3
     */
    public static final String STYLE_SCALE = "scale";
    /**
     * The style property for rotate.
     * 
     * @since 24.9
     */
    public static final String STYLE_ROTATE = "rotate";
    /**
     * The style property for text-align.
     * 
     * @since 24.3
     */
    public static final String STYLE_TEXT_ALIGN = "text-align";
    /**
     * The style property for text-decoration.
     * 
     * @since 24.3
     */
    public static final String STYLE_TEXT_DECORATION = "text-decoration";
    /**
     * The style property for transform.
     * 
     * @since 24.3
     */
    public static final String STYLE_TRANSFORM = "transform";
    /**
     * The style property for transform-origin.
     * 
     * @since 24.4
     */
    public static final String STYLE_TRANSFORM_ORIGIN = "transform-origin";
    /**
     * The style property for transition.
     * 
     * @since 24.3
     */
    public static final String STYLE_TRANSITION = "transition";
    /**
     * The style property for view-transition-name.
     * 
     * @since 25.4.1
     */
    public static final String STYLE_VIEW_TRANSITION_NAME = "view-transition-name";
    /**
     * The style property for view-transition-class.
     * 
     * @since 25.4.1
     */
    public static final String STYLE_VIEW_TRANSITION_CLASS = "view-transition-class";
    /**
     * The style property for visibility.
     * 
     * @since 24.3
     */
    public static final String STYLE_VISIBILITY = "visibility";
    /**
     * The style property for white-space.
     * 
     * @since 24.3
     */
    public static final String STYLE_WHITE_SPACE = "white-space";
    /**
     * The style property for left.
     * 
     * @since 24.3
     */
    public static final String STYLE_LEFT = "left";
    /**
     * The style property for right.
     * 
     * @since 24.3
     */
    public static final String STYLE_RIGHT = "right";
    /**
     * The style property for top.
     * 
     * @since 24.3
     */
    public static final String STYLE_TOP = "top";
    /**
     * The style property for bottom.
     * 
     * @since 24.3
     */
    public static final String STYLE_BOTTOM = "bottom";
    /**
     * The style property for z-index.
     * 
     * @since 24.3
     */
    public static final String STYLE_Z_INDEX = "z-index";
    /**
     * The style property for font-weight.
     * 
     * @since 24.3
     */
    public static final String STYLE_FONT_WEIGHT = "font-weight";
    /**
     * The style property for font-size.
     * 
     * @since 24.3
     */
    public static final String STYLE_FONT_SIZE = "font-size";
    /**
     * The style property for line-height.
     * 
     * @since 24.3
     */
    public static final String STYLE_LINE_HEIGHT = "line-height";
    /**
     * The style property for align-items.
     * 
     * @since 24.3
     */
    public static final String STYLE_ALIGN_ITEMS = "align-items";
    /**
     * The style property for align-self.
     * 
     * @since 24.3
     */
    public static final String STYLE_ALIGN_SELF = "align-self";
    /**
     * The style property for flex-wrap.
     * 
     * @since 24.3
     */
    public static final String STYLE_FLEX_WRAP = "flex-wrap";
    /**
     * The style property for flex-grow.
     * 
     * @since 24.3
     */
    public static final String STYLE_FLEX_GROW = "flex-grow";
    /**
     * The style property for flex-shrink.
     * 
     * @since 24.3
     */
    public static final String STYLE_FLEX_SHRINK = "flex-shrink";
    /**
     * The style property for justify-content.
     * 
     * @since 24.3
     */
    public static final String STYLE_JUSTIFY_CONTENT = "justify-content";
    /**
     * The style property for flex-direction.
     * 
     * @since 24.3
     */
    public static final String STYLE_FLEX_DIRECTION = "flex-direction";
    /**
     * The style property for flex-basis.
     * 
     * @since 24.3
     */
    public static final String STYLE_FLEX_BASIS = "flex-basis";

    /**
     * The label property.
     * 
     * @since 4.0
     */
    public static final String LABEL_PROPERTY_NAME = "label";
    /**
     * The aria-label attribute.
     * 
     * @since 24.1
     */
    public static final String ARIA_LABEL_ATTRIBUTE_NAME = "aria-label";
    /**
     * The aria-labelledby attribute.
     *
     * @since 24.1
     */
    public static final String ARIA_LABELLEDBY_ATTRIBUTE_NAME = "aria-labelledby";
    /**
     * The aria-describedby attribute.
     *
     * @since 25.3
     */
    public static final String ARIA_DESCRIBEDBY_ATTRIBUTE_NAME = "aria-describedby";

    private ElementConstants() {
        // Constants only
    }

}
