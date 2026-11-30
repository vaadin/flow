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
package com.vaadin.flow.component.html;

import java.io.Serializable;
import java.util.Objects;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.trigger.internal.ClickTrigger;
import com.vaadin.flow.component.trigger.internal.PromiseAction;
import com.vaadin.flow.component.trigger.internal.Trigger;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.dom.JsFunction;
import com.vaadin.flow.function.SerializableConsumer;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsSnippets;

/**
 * A playback request bound to clicks on a component, returned by
 * {@link Media#onClick(com.vaadin.flow.component.Component)}. Chain the player
 * to start:
 *
 * <pre>{@code
 * Media.onClick(playButton).play(video);
 * }</pre>
 *
 * The playback starts inside the browser's own click handler, so the browser
 * counts it as started by the visitor and lets a player with sound play.
 */
@NullMarked
public final class MediaBinding implements Serializable {

    private final Component component;

    // Created up front so that an onClick(...) without a play(...) is
    // reported by the trigger's check for a trigger that has no action
    private @Nullable Trigger unusedTrigger;

    MediaBinding(Component component) {
        this.component = Objects.requireNonNull(component);
        unusedTrigger = new ClickTrigger(component);
    }

    /**
     * Starts the playback of the given player, or resumes it where it was
     * paused, when the component is clicked. A player that has reached the end
     * starts over from the beginning.
     * <p>
     * Safe to call before {@code media} is attached: the click starts it once
     * it is. While the player is detached, a click does nothing. Use
     * {@link #play(Media, SerializableConsumer)} to be told when the browser
     * refuses to start the playback.
     *
     * @param media
     *            the player to start, not <code>null</code>
     */
    public void play(Media media) {
        Objects.requireNonNull(media, "media must not be null");
        bind(media, new PlayAction(media));
    }

    /**
     * Starts the playback of the given player, or resumes it where it was
     * paused, when the component is clicked, and reports to the given callback
     * when the browser refuses to. A play request that {@link Media#pause()} or
     * a change of sources interrupts is not an error, and the callback does not
     * run for it.
     *
     * @param media
     *            the player to start, not <code>null</code>
     * @param onError
     *            the callback to run on the UI thread if the browser refuses to
     *            start the playback, not <code>null</code>
     */
    public void play(Media media,
            SerializableConsumer<Media.PlaybackError> onError) {
        Objects.requireNonNull(media, "media must not be null");
        Objects.requireNonNull(onError, "onError must not be null");
        bind(media, new PlayAction(media, onError));
    }

    /*
     * The click handler holds the DOM node of the player, and a player that is
     * attached again gets a new one, so the handler is installed anew on each
     * attach and removed on detach rather than left pointing at a node that is
     * no longer on the page. The same action is installed each time, so that it
     * keeps using the one return channel it has registered on the clicked
     * component.
     */
    private void bind(Media media, PlayAction action) {
        Trigger trigger = takeTrigger();
        boolean[] detached = { false };
        if (media.isAttached()) {
            trigger.triggers(action);
        } else {
            trigger.triggers(media, () -> action);
        }
        media.getElement().addDetachListener(event -> {
            trigger.remove();
            detached[0] = true;
        });
        media.getElement().addAttachListener(event -> {
            if (detached[0]) {
                detached[0] = false;
                trigger.triggers(action);
            }
        });
    }

    private Trigger takeTrigger() {
        Trigger trigger = unusedTrigger;
        if (trigger == null) {
            return new ClickTrigger(component);
        }
        unusedTrigger = null;
        return trigger;
    }

    private static final class PlayAction extends PromiseAction<Void> {

        private static final PlayJs PLAY_JS = JsSnippets.of(PlayJs.class);

        private final Media media;

        PlayAction(Media media) {
            this.media = media;
        }

        PlayAction(Media media,
                SerializableConsumer<Media.PlaybackError> onError) {
            super(Void.class, ignored -> {
            }, error -> onError.accept(toPlaybackError(error)));
            this.media = media;
        }

        private static Media.PlaybackError toPlaybackError(
                PromiseAction.Error error) {
            Media.PlaybackErrorCode code = switch (error.name()) {
            case "NotAllowedError" -> Media.PlaybackErrorCode.NOT_ALLOWED;
            case "NotSupportedError" -> Media.PlaybackErrorCode.NOT_SUPPORTED;
            default -> Media.PlaybackErrorCode.UNKNOWN;
            };
            return new Media.PlaybackError(code, error.message());
        }

        @Override
        protected JsFunction toPromiseJs(Trigger trigger) {
            // Built on each attach of the player, which is when the visibility
            // that decides whether the element reaches the browser is known
            warnIfNotVisible(media, "Media.onClick(...).play()");
            return PLAY_JS.play(media.getElement());
        }
    }

    /**
     * How the playback is started on click, as snippets for
     * {@link JsSnippets#of(Class)}.
     */
    @JsDefinition
    public interface PlayJs extends JsSnippets {

        /**
         * An action that starts the playback of a player. A request that the
         * browser interrupts, reported as an <code>AbortError</code> when the
         * playback is paused or the source changes before it has started, is
         * the expected outcome of those calls, so the promise resolves for it.
         *
         * @param media
         *            the media element to start
         * @return the action function, which returns the promise of the request
         */
        @JsExpression("return $0.play().catch(e => { if (e.name !== 'AbortError') { throw e; } })")
        JsFunction play(Element media);
    }
}
