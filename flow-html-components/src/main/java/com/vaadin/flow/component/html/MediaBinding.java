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
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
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
import com.vaadin.flow.shared.Registration;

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
 * counts it as started by the visitor and lets a player with sound play. To
 * start the playback where there is no click, use {@link Media#play()}.
 */
@NullMarked
public final class MediaBinding implements Serializable {

    private static final String MEDIA_NOT_NULL = "media must not be null";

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
        Objects.requireNonNull(media, MEDIA_NOT_NULL);
        bind(media, new PlayAction(media, null));
    }

    /**
     * Starts the playback of the given player from the given position when the
     * component is clicked, such as for a chapter list. The position is set in
     * the same click handler, right before the playback starts, so the player
     * does not play from its old position first, as it would with a
     * {@link Media#seek(Duration)} from a click listener.
     * <p>
     * Safe to call before {@code media} is attached: the click starts it once
     * it is. While the player is detached, a click does nothing. Use
     * {@link #play(Media, Duration, SerializableConsumer)} to be told when the
     * browser refuses to start the playback.
     *
     * @param media
     *            the player to start, not <code>null</code>
     * @param from
     *            the position to start from, counted from the beginning of the
     *            recording, not <code>null</code> nor negative
     * @throws IllegalArgumentException
     *             if the position is negative
     */
    public void play(Media media, Duration from) {
        Objects.requireNonNull(media, MEDIA_NOT_NULL);
        bind(media, new PlayAction(media, Media.toSeconds(from, "from")));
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
     *            the callback to run, with the session lock held, if the
     *            browser refuses to start the playback, not <code>null</code>
     */
    public void play(Media media,
            SerializableConsumer<Media.PlaybackError> onError) {
        Objects.requireNonNull(media, MEDIA_NOT_NULL);
        Objects.requireNonNull(onError, "onError must not be null");
        bind(media, new PlayAction(media, null, onError));
    }

    /**
     * Starts the playback of the given player from the given position when the
     * component is clicked, and reports to the given callback when the browser
     * refuses to. See {@link #play(Media, Duration)} for how the position is
     * applied. A play request that {@link Media#pause()} or a change of sources
     * interrupts is not an error, and the callback does not run for it.
     *
     * @param media
     *            the player to start, not <code>null</code>
     * @param from
     *            the position to start from, counted from the beginning of the
     *            recording, not <code>null</code> nor negative
     * @param onError
     *            the callback to run, with the session lock held, if the
     *            browser refuses to start the playback, not <code>null</code>
     * @throws IllegalArgumentException
     *             if the position is negative
     */
    public void play(Media media, Duration from,
            SerializableConsumer<Media.PlaybackError> onError) {
        Objects.requireNonNull(media, MEDIA_NOT_NULL);
        Objects.requireNonNull(onError, "onError must not be null");
        bind(media,
                new PlayAction(media, Media.toSeconds(from, "from"), onError));
    }

    private void bind(Media media, PlayAction action) {
        Trigger trigger = takeTrigger();
        // Arms the trigger, so that the check for a trigger without an action
        // passes. The handler this installs on the clicked component is
        // replaced right away by rewire(), which runs after it because attach
        // listeners run in the order they are added. Waiting for the clicked
        // component rather than the player leaves no listener on the player.
        trigger.triggers(component, () -> action);
        Wiring wiring = new Wiring(trigger, media, action);
        if (component.isAttached()) {
            wiring.rewire();
        }
        // The player only refers to the clicked component while that is on
        // the page, so a player that outlives its play buttons does not keep
        // them
        component.getElement().addAttachListener(event -> wiring.rewire());
        component.getElement().addDetachListener(event -> wiring.unwire());
    }

    /*
     * The click handler holds the DOM node of the player, and a player that is
     * attached again gets a new one, so the handler is installed anew on each
     * attach and removed on detach rather than left pointing at a node that is
     * no longer on the page. While the clicked component is detached, the
     * handler and the listeners on the player are removed, so that the player
     * keeps no reference to it, and they are added again when it is attached.
     * The same action is installed each time, so that it keeps using the one
     * return channel it has registered on the clicked component.
     */
    private static final class Wiring implements Serializable {

        private final Trigger trigger;
        private final Media media;
        private final PlayAction action;
        private final List<Registration> playerListeners = new ArrayList<>();
        private boolean playerDetached;

        private Wiring(Trigger trigger, Media media, PlayAction action) {
            this.trigger = trigger;
            this.media = media;
            this.action = action;
        }

        private void listenToPlayer() {
            playerListeners.add(media.getElement().addDetachListener(event -> {
                trigger.remove();
                playerDetached = true;
            }));
            playerListeners.add(media.getElement().addAttachListener(event -> {
                if (playerDetached) {
                    playerDetached = false;
                    trigger.triggers(action);
                }
            }));
        }

        private void rewire() {
            unwire();
            listenToPlayer();
            // Set either way, since it may still be true from a detach of the
            // player that came before the detach of the clicked component
            playerDetached = !media.isAttached();
            if (!playerDetached) {
                trigger.triggers(action);
            }
        }

        private void unwire() {
            trigger.remove();
            playerListeners.forEach(Registration::remove);
            playerListeners.clear();
        }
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
        // In seconds, or null to start from the current position
        private final @Nullable Double from;

        PlayAction(Media media, @Nullable Double from) {
            this.media = media;
            this.from = from;
        }

        PlayAction(Media media, @Nullable Double from,
                SerializableConsumer<Media.PlaybackError> onError) {
            super(Void.class, ignored -> {
            }, error -> onError.accept(
                    Media.toPlaybackError(error.name(), error.message())));
            this.media = media;
            this.from = from;
        }

        @Override
        protected JsFunction toPromiseJs(Trigger trigger) {
            // Built on each attach of the player, which is when the visibility
            // that decides whether the element reaches the browser is known
            warnIfNotVisible(media, "Media.onClick(...).play()");
            return from == null ? PLAY_JS.play(media.getElement())
                    : PLAY_JS.playFrom(media.getElement(), from);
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

        /**
         * An action that moves a player to a position and starts its playback
         * from there. An interrupted request is not a failure, as for
         * {@link #play(Element)}.
         *
         * @param media
         *            the media element to start
         * @param seconds
         *            the position to start from, in seconds from the beginning
         * @return the action function, which returns the promise of the request
         */
        @JsExpression("$0.currentTime = $1; return $0.play().catch(e => { if (e.name !== 'AbortError') { throw e; } })")
        JsFunction playFrom(Element media, double seconds);
    }
}
