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
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.LoggerFactory;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.ComponentUtil;
import com.vaadin.flow.component.HasAriaLabel;
import com.vaadin.flow.component.HasComponents;
import com.vaadin.flow.component.HtmlComponent;
import com.vaadin.flow.component.page.PendingJavaScriptResult;
import com.vaadin.flow.dom.DisabledUpdateMode;
import com.vaadin.flow.dom.DomEventData;
import com.vaadin.flow.dom.DomListenerRegistration;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.function.SerializableConsumer;
import com.vaadin.flow.function.SerializableRunnable;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsInvokers;
import com.vaadin.flow.js.JsSnippets;
import com.vaadin.flow.server.streams.DownloadHandler;
import com.vaadin.flow.signals.Signal;
import com.vaadin.flow.signals.local.ValueSignal;

/**
 * Base class for the two media players the browser has built in: {@link Video}
 * (<code>&lt;video&gt;</code>) and {@link Audio} (<code>&lt;audio&gt;</code>).
 * Everything that does not depend on there being a picture — the playback
 * attributes and the list of {@link Source sources} — lives here.
 * <p>
 * A media component plays one recording, offered in as many file formats as you
 * care to provide. Each format is a source of its own, and the browser plays
 * the first one it can decode, which is why two or three sources are the normal
 * case: no single format plays everywhere.
 *
 * <pre>
 * Video video = new Video();
 * video.addSource("/intro.webm", "video/webm");
 * video.addSource("/intro.mp4", "video/mp4");
 * </pre>
 *
 * Besides the sources, the elements accept <code>&lt;track&gt;</code> elements
 * for subtitles and captions, and fallback content that a browser without media
 * support shows instead of the player. Both can be added as children too; HTML
 * expects them after the sources.
 * <p>
 * The application can also drive the player itself. {@link #pause()},
 * {@link #seek(Duration)} and {@link #load()} control it from the server, and
 * {@link #playbackStateSignal()} tells whether the player is playing, also when
 * the visitor started or stopped it through the browser's controls.
 * {@link #currentTimeSignal()}, {@link #durationSignal()},
 * {@link #mutedSignal()} and {@link #volumeSignal()} follow the position, the
 * length, and the sound of the player in the same way, which is what custom
 * controls are built from.
 * <p>
 * There are two ways to start the playback, because browsers only let a player
 * with sound start while they handle an interaction of the visitor, such as a
 * click:
 * <ul>
 * <li>{@link #onClick(Component) Media.onClick(button).play(media)} starts it
 * inside the browser's own click handler. Use it for every "Play" button: it is
 * the only way that reliably starts a player with sound, since Safari only
 * allows it for a few seconds after the click, which a server round trip may
 * exceed.</li>
 * <li>{@link #play()} starts it from the server. Use it when there is no click
 * to bind to: for a {@link #setMuted(boolean) muted} player, for moving on to
 * the next item of a playlist when one ends, or for a player the visitor has
 * already started once, which the browser then lets play again. A player with
 * sound that the visitor has not started is usually refused; use
 * {@link #play(SerializableConsumer)} to be told.</li>
 * </ul>
 *
 * <pre>
 * NativeButton playIntro = new NativeButton("Play intro");
 * Media.onClick(playIntro).play(video);
 * Signal.effect(video, () -&gt; {
 *     if (video.playbackStateSignal().get() == PlaybackState.ENDED) {
 *         showReplayButton();
 *     }
 * });
 * </pre>
 *
 * @see <a href=
 *      "https://developer.mozilla.org/en-US/docs/Web/HTML/Guides/Audio_and_video_delivery">MDN:
 *      Audio and video delivery</a>
 * @since 25.4
 */
@NullMarked
public abstract class Media extends HtmlComponent
        implements HasComponents, HasAriaLabel {

    private static final String AUTOPLAY_ATTRIBUTE = "autoplay";
    private static final String CONTROLS_ATTRIBUTE = "controls";
    private static final String LOOP_ATTRIBUTE = "loop";
    private static final String MUTED_PROPERTY = "muted";
    private static final String PRELOAD_ATTRIBUTE = "preload";

    private static final String VOLUME_PROPERTY = "volume";

    private static final PlayerStateJs STATE_JS = JsSnippets
            .of(PlayerStateJs.class);

    private static final DomEventData<PlaybackState> PLAYBACK_STATE = STATE_JS
            .readPlaybackState();

    private static final DomEventData<Double> CURRENT_TIME = STATE_JS
            .readCurrentTime();

    private static final DomEventData<String> DURATION = STATE_JS
            .readDuration();

    private static final Duration DEFAULT_TIME_UPDATE_INTERVAL = Duration
            .ofSeconds(1);

    /*
     * Fired on the player by PlaybackJs.reportState(), which declares the same
     * name, to make it report its state. An event rather than a return value,
     * so that the answer gets through also while the player is disabled.
     */
    private static final String REPORT_STATE_EVENT = "vaadin-report-media-state";

    private static final String SEEKED_EVENT = "seeked";

    private static final String EMPTIED_EVENT = "emptied";

    private static final int DRAG_DEBOUNCE_MILLIS = 100;

    private static final String VOLUME_CHANGE_EVENT = "volumechange";

    /*
     * The events after which paused or ended may have changed: a source change
     * fires emptied, and seeking away from the end clears ended without a play
     * or pause event. Also the event that asks the player for its state.
     */
    private static final List<String> PLAYBACK_STATE_EVENTS = List.of("play",
            "pause", "ended", EMPTIED_EVENT, SEEKED_EVENT, REPORT_STATE_EVENT);

    /*
     * The events after which the position may have changed in other ways than
     * by playing on, so that the throttled timeupdate would report it late or
     * not at all. Also the event that asks the player for its state.
     */
    private static final List<String> CURRENT_TIME_EVENTS = List.of("pause",
            "ended", EMPTIED_EVENT, SEEKED_EVENT, REPORT_STATE_EVENT);

    private static final List<String> DURATION_EVENTS = List
            .of("durationchange", EMPTIED_EVENT, REPORT_STATE_EVENT);

    private @Nullable Signal<PlaybackState> playbackState;

    private @Nullable Signal<Position> currentTime;

    private @Nullable Signal<Length> lengthSignal;

    private @Nullable Signal<Boolean> muted;

    private @Nullable Signal<Double> volume;

    private Duration timeUpdateInterval = DEFAULT_TIME_UPDATE_INTERVAL;

    private @Nullable DomListenerRegistration timeUpdateRegistration;

    private boolean reportsStateOnAttach;

    private boolean reportPending;

    private boolean syncsSound;

    private int reportRequest;

    private boolean cancelsPendingReportOnDetach;

    /**
     * How much of the media file the browser should fetch before playback is
     * asked for.
     * <p>
     * This is a hint and nothing more: a browser is free to ignore it, and what
     * it does when no preload is set differs between browsers. Use it to keep a
     * page with several players from downloading all of them at once, not to
     * guarantee that a file is or is not fetched.
     *
     * @see Media#setPreload(Preload)
     */
    public enum Preload {
        /**
         * The browser may download the whole file even if the visitor never
         * plays it.
         */
        AUTO("auto"),

        /**
         * Only the metadata — duration, dimensions, the first frame — is
         * fetched. Playback then starts with a short delay, but the player can
         * already show how long the recording is.
         */
        METADATA("metadata"),

        /**
         * Nothing is fetched until playback starts. The cheapest option for a
         * page that embeds a player the visitor is not expected to use.
         */
        NONE("none");

        private final String value;

        Preload(String value) {
            this.value = value;
        }

        /**
         * Gets the value used for the {@code preload} attribute.
         *
         * @return the attribute value
         */
        public String getValue() {
            return value;
        }

        /**
         * Resolves an attribute value to its constant. The comparison ignores
         * case, because {@code preload} is an HTML enumerated attribute and its
         * keywords are matched ASCII case-insensitively, so an element that
         * arrived with {@code preload="NONE"} has to read back as
         * {@link #NONE}.
         */
        private static @Nullable Preload fromValue(@Nullable String value) {
            return Stream.of(values())
                    .filter(preload -> preload.value.equalsIgnoreCase(value))
                    .findFirst().orElse(null);
        }
    }

    /**
     * Whether the player is playing, as {@link #playbackStateSignal()} reports
     * it.
     */
    public enum PlaybackState {
        /**
         * The component is not attached, so there is no player in the browser,
         * or the browser has not reported the state yet.
         * <p>
         * Whether the player is playing is not known then; it may already be,
         * such as an autoplaying player during the first round trip. A
         * play/pause button usually treats this state like {@link #PAUSED} and
         * offers to play, which is the right choice in most cases.
         */
        UNKNOWN,

        /**
         * Playback is stopped before the end of the recording: it has not
         * started yet, or it has been paused.
         */
        PAUSED,

        /**
         * Playback has been started and not paused since. The player may still
         * be waiting for data before the picture or the sound actually moves.
         * <p>
         * This is what the browser reports, also for a player that was told to
         * play but none of whose sources can be loaded: such a player stays in
         * this state without ever moving, and Chrome does not report the play
         * request as failed either.
         */
        PLAYING,

        /**
         * The position is at the end of the recording, so the playback has
         * stopped: it played to the end, or a paused player was moved there,
         * for example with {@link Media#seek(Duration)} or the browser's
         * timeline. Moving the position away from the end leaves this state. A
         * player that {@link Media#setLoop(boolean) loops} never ends.
         */
        ENDED
    }

    /**
     * The position of the playback, as {@link #currentTimeSignal()} reports it:
     * {@link Unknown} until the browser has reported it, or {@link Known} with
     * the position.
     */
    public sealed interface Position extends Serializable {

        /**
         * The browser has not reported the position yet, or the component is
         * not attached.
         */
        record Unknown() implements Position {
        }

        /**
         * The position of the playback.
         *
         * @param position
         *            the position, counted from the beginning of the recording,
         *            not <code>null</code>
         */
        record Known(Duration position) implements Position {

            /**
             * Creates a known position.
             *
             * @param position
             *            the position, not <code>null</code>
             */
            public Known {
                Objects.requireNonNull(position, "position must not be null");
            }
        }
    }

    /**
     * The length of the recording, as {@link #durationSignal()} reports it:
     * {@link Unknown} until the browser knows it, {@link Live} for a live
     * stream, which has no length, or {@link Known} with the length.
     *
     * <pre>
     * String text = switch (video.durationSignal().get()) {
     * case Media.Length.Known known -&gt; format(known.duration());
     * case Media.Length.Live live -&gt; "Live";
     * case Media.Length.Unknown unknown -&gt; "";
     * };
     * </pre>
     */
    public sealed interface Length extends Serializable {

        /**
         * The browser does not know the length yet, or the component is not
         * attached.
         */
        record Unknown() implements Length {
        }

        /**
         * The recording is a live stream, which has no length.
         */
        record Live() implements Length {
        }

        /**
         * The length of a recording.
         *
         * @param duration
         *            the length, not <code>null</code>
         */
        record Known(Duration duration) implements Length {

            /**
             * Creates a known length.
             *
             * @param duration
             *            the length, not <code>null</code>
             */
            public Known {
                Objects.requireNonNull(duration, "duration must not be null");
            }
        }
    }

    /**
     * Why the browser refused to start the playback, as reported to the
     * callback of {@link Media#play(SerializableConsumer)},
     * {@link MediaBinding#play(Media, SerializableConsumer)} and
     * {@link MediaBinding#play(Media, Duration, SerializableConsumer)}.
     */
    public enum PlaybackErrorCode {
        /**
         * The browser did not allow the playback to start. This is what happens
         * to a player with sound that {@link Media#play()} starts without the
         * visitor having started it first, and it can also come from the
         * browser's autoplay settings or a policy of the page. Muting the
         * player, or starting it from a click with
         * {@link Media#onClick(Component)}, lets it start.
         */
        NOT_ALLOWED,

        /**
         * None of the sources can be played, because the files cannot be loaded
         * or the browser cannot decode any of the formats.
         */
        NOT_SUPPORTED,

        /**
         * The playback failed for a reason that does not match a more specific
         * code. See {@link PlaybackError#message()} for what the browser said.
         */
        UNKNOWN
    }

    /**
     * The reason why the browser refused to start the playback, as reported to
     * the callback of {@link Media#play(SerializableConsumer)},
     * {@link MediaBinding#play(Media, SerializableConsumer)} and
     * {@link MediaBinding#play(Media, Duration, SerializableConsumer)}.
     *
     * @param code
     *            the reason, not <code>null</code>
     * @param message
     *            the browser's description of the failure, for diagnostics; not
     *            <code>null</code> but may be empty
     */
    public record PlaybackError(PlaybackErrorCode code,
            String message) implements Serializable {

        /**
         * Creates a playback error.
         *
         * @param code
         *            the reason, not <code>null</code>
         * @param message
         *            the browser's description of the failure, not
         *            <code>null</code>
         */
        public PlaybackError {
            Objects.requireNonNull(code, "code must not be null");
            Objects.requireNonNull(message, "message must not be null");
        }
    }

    /*
     * What the browser answers to a play request from the server: null when the
     * playback started or was interrupted, otherwise the name and message of
     * the error.
     */
    private record PlayResult(@Nullable String name,
            @Nullable String message) implements Serializable {
    }

    /**
     * Creates a media component without any source. The browser's playback
     * controls are shown.
     */
    protected Media() {
        super();
        getElement().setAttribute(CONTROLS_ATTRIBUTE, true);
    }

    /**
     * Creates a media component that plays the first of the given sources the
     * browser can decode. The browser's playback controls are shown.
     *
     * @param sources
     *            the same recording in one or more file formats
     */
    protected Media(Source... sources) {
        this();
        add(sources);
    }

    /**
     * Adds a source for the media file at the given URL.
     * <p>
     * The browser picks one of the sources only when the player is created or
     * {@link #load() loaded}, so a player that is already attached keeps
     * playing its old source until {@link #load()} is called.
     *
     * @param src
     *            the URL of the media file
     * @param type
     *            the MIME type of the media file, such as
     *            <code>video/mp4</code>, or <code>null</code> when it is not
     *            known
     * @return the source that was added, so that it can be configured further
     * @see #addSource(DownloadHandler, String)
     */
    public Source addSource(String src, @Nullable String type) {
        Source source = new Source(src, type);
        add(source);
        return source;
    }

    /**
     * Adds a source for the media file that the given download handler serves.
     * This is the version to use for a file the application produces itself,
     * rather than one that is served from a URL of its own.
     * <p>
     * The browser picks one of the sources only when the player is created or
     * {@link #load() loaded}, so a player that is already attached keeps
     * playing its old source until {@link #load()} is called.
     *
     * @param downloadHandler
     *            the download handler that serves the media file, not
     *            <code>null</code>
     * @param type
     *            the MIME type of the media file, such as
     *            <code>video/mp4</code>, or <code>null</code> when it is not
     *            known
     * @return the source that was added, so that it can be configured further
     * @see #addSource(String, String)
     */
    public Source addSource(DownloadHandler downloadHandler,
            @Nullable String type) {
        Source source = new Source(downloadHandler, type);
        add(source);
        return source;
    }

    /**
     * Returns the sources of this media component, in the order the browser
     * considers them. Other children, such as tracks or fallback content, are
     * left out.
     *
     * @return the sources of this media component
     */
    public List<Source> getSources() {
        return ComponentUtil.getChildrenOfType(this, Source.class).toList();
    }

    /**
     * Sets whether the browser shows its own playback controls — a play button,
     * a timeline, a volume slider. The controls are shown by default. Without
     * them, the visitor cannot start the playback through the player itself, so
     * hide them only when something else starts it: a button bound with
     * {@link #onClick(Component)}, {@link #play()} from the server, or
     * {@link #setAutoplay(boolean) autoplay}, such as for a muted background
     * video.
     * <p>
     * The controls are the browser's, so they do not look the same everywhere
     * and cannot be styled through the application theme.
     *
     * @param controlsVisible
     *            <code>true</code> to show the playback controls,
     *            <code>false</code> to hide them
     */
    public void setControlsVisible(boolean controlsVisible) {
        getElement().setAttribute(CONTROLS_ATTRIBUTE, controlsVisible);
    }

    /**
     * Gets whether the browser shows its own playback controls.
     *
     * @return <code>true</code> if the playback controls are shown
     * @see #setControlsVisible(boolean)
     */
    public boolean isControlsVisible() {
        return getElement().hasAttribute(CONTROLS_ATTRIBUTE);
    }

    /**
     * Sets whether playback starts as soon as enough of the media file has
     * loaded, without waiting for the visitor.
     * <p>
     * Browsers block autoplay of a recording that has sound until the visitor
     * has interacted with the site, so a player that is expected to start on
     * its own also has to be {@link #setMuted(boolean) muted}.
     *
     * @param autoplay
     *            <code>true</code> to start playback automatically
     */
    public void setAutoplay(boolean autoplay) {
        getElement().setAttribute(AUTOPLAY_ATTRIBUTE, autoplay);
    }

    /**
     * Gets whether playback starts automatically.
     *
     * @return <code>true</code> if playback starts automatically
     * @see #setAutoplay(boolean)
     */
    public boolean isAutoplay() {
        return getElement().hasAttribute(AUTOPLAY_ATTRIBUTE);
    }

    /**
     * Sets whether playback starts over from the beginning when the end of the
     * recording is reached.
     *
     * @param loop
     *            <code>true</code> to play the recording in a loop
     */
    public void setLoop(boolean loop) {
        getElement().setAttribute(LOOP_ATTRIBUTE, loop);
    }

    /**
     * Gets whether the recording is played in a loop.
     *
     * @return <code>true</code> if the recording is played in a loop
     * @see #setLoop(boolean)
     */
    public boolean isLoop() {
        return getElement().hasAttribute(LOOP_ATTRIBUTE);
    }

    /**
     * Sets whether the player is muted. The change takes effect right away,
     * also on a player that is already playing. A player that should
     * {@link #setAutoplay(boolean) autoplay} usually has to be muted, because
     * most browsers block autoplay with sound.
     * <p>
     * The visitor can still mute and unmute the player through the browser's
     * controls. That change is sent to the server only once
     * {@link #mutedSignal()} or {@link #volumeSignal()} has been asked for;
     * until then, {@link #isMuted()} keeps returning the value set here, and
     * setting the same value again does not undo what the visitor chose. The
     * value is applied again whenever the browser creates the element anew,
     * such as when the component is removed and added back.
     *
     * @param muted
     *            <code>true</code> to mute the player
     */
    public void setMuted(boolean muted) {
        // Not the muted attribute: it only sets the default muted state, which
        // the browser applies when it parses HTML, not to an element created
        // by script as Flow does
        getElement().setProperty(MUTED_PROPERTY, muted);
    }

    /**
     * Gets whether the player has been muted with {@link #setMuted(boolean)}. A
     * change the visitor makes through the browser's controls is reflected here
     * only once {@link #mutedSignal()} or {@link #volumeSignal()} has been
     * asked for.
     *
     * @return <code>true</code> if the player has been muted
     * @see #setMuted(boolean)
     */
    public boolean isMuted() {
        return getElement().getProperty(MUTED_PROPERTY, false);
    }

    /**
     * Sets how much of the media file the browser should fetch before playback
     * is asked for. Passing <code>null</code> removes the hint and leaves the
     * decision to the browser.
     *
     * @param preload
     *            how much to fetch in advance, or <code>null</code> to let the
     *            browser decide
     */
    public void setPreload(@Nullable Preload preload) {
        if (preload == null) {
            getElement().removeAttribute(PRELOAD_ATTRIBUTE);
        } else {
            getElement().setAttribute(PRELOAD_ATTRIBUTE, preload.getValue());
        }
    }

    /**
     * Gets how much of the media file the browser is asked to fetch in advance.
     *
     * @return the preload hint, or <code>null</code> if none has been set
     * @see #setPreload(Preload)
     */
    public @Nullable Preload getPreload() {
        return Preload.fromValue(getElement().getAttribute(PRELOAD_ATTRIBUTE));
    }

    /**
     * Starts a playback request bound to clicks on the given component — the
     * entry point for "Play" buttons. Chain the player to start onto the
     * returned {@link MediaBinding}:
     *
     * <pre>{@code
     * NativeButton play = new NativeButton("Play");
     * Media.onClick(play).play(video);
     * }</pre>
     *
     * The browser only lets a player with sound start while it is handling an
     * interaction of the visitor, such as a click. Safari only allows it for a
     * few seconds after the click, so starting the playback from a server-side
     * click listener fails when the round trip is slow. Binding the request
     * here makes it run inside the browser's own click handler, where the
     * interaction is still valid. To start the playback where there is no
     * click, use {@link #play()}.
     * <p>
     * For a single button that both plays and pauses, bind the play to it and
     * pause from a click listener while the player is playing. Starting a
     * player that is already playing does nothing, so only the pause has an
     * effect then:
     *
     * <pre>{@code
     * NativeButton toggle = new NativeButton();
     * Media.onClick(toggle).play(video);
     * toggle.addClickListener(event -> {
     *     if (video.playbackStateSignal().peek() == PlaybackState.PLAYING) {
     *         video.pause();
     *     }
     * });
     * Signal.effect(toggle, () -> toggle.setText(
     *         video.playbackStateSignal().get() == PlaybackState.PLAYING ? "Pause"
     *                 : "Play"));
     * }</pre>
     *
     * @param component
     *            the component whose clicks start the playback, not
     *            <code>null</code>
     * @return a binding for chaining the player to start on click, not
     *         <code>null</code>
     * @see MediaBinding
     */
    public static MediaBinding onClick(Component component) {
        Objects.requireNonNull(component, "component must not be null");
        return new MediaBinding(component);
    }

    /**
     * Starts the playback from the server, or resumes it where it was paused. A
     * player that has reached the end starts over from the beginning.
     * <p>
     * Use this where there is no click to start the playback from: for a
     * {@link #setMuted(boolean) muted} player, for moving on to the next item
     * of a playlist when one ends, or for a player the visitor has already
     * started once. For a "Play" button, use {@link #onClick(Component)}
     * instead: the browser only lets a player with sound start while it handles
     * an interaction of the visitor, and Safari only for a few seconds after
     * the click, which a server round trip may exceed.
     * <p>
     * This method ignores a refusal; use {@link #play(SerializableConsumer)} to
     * be told about it, and {@link #playbackStateSignal()} to see what the
     * player is doing. When the component is not attached, the playback starts
     * once it is.
     *
     * @see #pause()
     */
    public void play() {
        startPlayback(null);
    }

    /**
     * Starts the playback from the server, or resumes it where it was paused,
     * and reports to the given callback when the browser refuses to. A player
     * that has reached the end starts over from the beginning.
     * <p>
     * See {@link #play()} for when to use this rather than
     * {@link #onClick(Component)}. When the browser refuses, the callback runs
     * with the reason, typically {@link PlaybackErrorCode#NOT_ALLOWED} for a
     * player with sound that the visitor has not started. A play request that
     * {@link #pause()} or a change of sources interrupts is not an error, and
     * the callback does not run for it.
     * <p>
     * A refusal is reported also for a player that is disabled when this method
     * is called, but not for one that becomes disabled only later, before the
     * browser has answered. For a player that is disabled when this method is
     * called, the request is also sent while the player is hidden, without
     * waiting for its other calls, such as {@link #load()}, that do wait.
     *
     * @param onError
     *            the callback to run, with the session lock held, if the
     *            browser refuses to start the playback, not <code>null</code>
     */
    public void play(SerializableConsumer<PlaybackError> onError) {
        Objects.requireNonNull(onError, "onError must not be null");
        startPlayback(onError);
    }

    private void startPlayback(
            @Nullable SerializableConsumer<PlaybackError> onError) {
        if (getElement().isEnabled()) {
            // Like the player's other calls, so that it waits with them while
            // the player is hidden and runs in the order they were made
            handlePlayResult(getElement().executeJs(StartPlaybackJs.class)
                    .play(getElement()), onError);
        } else {
            // Through the page, because the answer to a call of a disabled
            // element is dropped while the player plays on. Queued the way the
            // element's own calls are, so that the calls run in the order they
            // were made, such as load() before play(). Unlike those, it does
            // not wait while the player is hidden.
            getElement().getNode()
                    .runWhenAttached(ui -> ui.beforeClientResponse(this,
                            context -> handlePlayResult(ui.getPage()
                                    .executeJs(StartPlaybackJs.class)
                                    .play(getElement()), onError)));
        }
    }

    private void handlePlayResult(PendingJavaScriptResult pending,
            @Nullable SerializableConsumer<PlaybackError> onError) {
        pending.then(PlayResult.class, result -> {
            if (result == null) {
                return;
            }
            PlaybackError playbackError = toPlaybackError(result.name(),
                    result.message());
            if (onError != null) {
                onError.accept(playbackError);
            } else {
                LoggerFactory.getLogger(Media.class).debug(
                        "The browser refused to start the playback: {}",
                        playbackError);
            }
        }, error -> {
            if (onError != null) {
                onError.accept(
                        new PlaybackError(PlaybackErrorCode.UNKNOWN, error));
            } else {
                LoggerFactory.getLogger(Media.class)
                        .debug("Starting the playback failed: {}", error);
            }
        });
    }

    /*
     * Maps the name of the DOMException that a play request was rejected with
     * to the reason reported to the application.
     */
    static PlaybackError toPlaybackError(@Nullable String name,
            @Nullable String message) {
        PlaybackErrorCode code;
        if ("NotAllowedError".equals(name)) {
            code = PlaybackErrorCode.NOT_ALLOWED;
        } else if ("NotSupportedError".equals(name)) {
            code = PlaybackErrorCode.NOT_SUPPORTED;
        } else {
            code = PlaybackErrorCode.UNKNOWN;
        }
        return new PlaybackError(code, message == null ? "" : message);
    }

    /**
     * Pauses the playback, keeping the position so that starting it again
     * resumes where it stopped. Pausing a player that is not playing does
     * nothing.
     *
     * @see #play()
     * @see #onClick(Component)
     */
    public void pause() {
        getElement().executeJs(PlaybackJs.class).pause();
    }

    /**
     * Moves the playback to the given position, counted from the beginning of
     * the recording. A player that is playing goes on playing from there, and a
     * paused one stays paused. Moving a paused player to the end of the
     * recording makes {@link #playbackStateSignal()} report
     * {@link PlaybackState#ENDED ENDED}, as the browser considers the playback
     * ended whenever the position is at the end.
     * <p>
     * The browser clamps a position past the end of the recording to the end.
     * When the browser does not yet know how long the recording is, the move
     * happens once it does.
     *
     * @param position
     *            the position to move to, not <code>null</code> nor negative
     * @throws IllegalArgumentException
     *             if the position is negative
     */
    public void seek(Duration position) {
        getElement().executeJs(PlaybackJs.class)
                .seek(toSeconds(position, "position"));
    }

    /*
     * Converts a position to the seconds that currentTime takes, after checking
     * that it is a position at all. The name is the one of the parameter the
     * position was passed in, for the exception messages.
     */
    static double toSeconds(Duration position, String name) {
        Objects.requireNonNull(position, name + " must not be null");
        if (position.isNegative()) {
            throw new IllegalArgumentException(
                    name + " must not be negative: " + position);
        }
        return position.getSeconds() + position.getNano() / 1e9;
    }

    /**
     * Makes the player load its sources again, from the start. Call this after
     * changing the sources of a player that is attached: the browser picks one
     * of the sources only when the player is created or loaded, so it keeps
     * playing the old one until then.
     * <p>
     * Loading stops the playback and moves the position to the beginning. A
     * player that {@link #setAutoplay(boolean) autoplays} starts again once
     * loaded; otherwise start it with {@link #play()}, which also works right
     * after this call. A play request that is still pending when the player
     * loads is interrupted, which is not reported as an error.
     *
     * <pre>
     * video.getSources().forEach(video::remove);
     * video.addSource(nextEpisode.url(), "video/mp4");
     * video.load();
     * video.play();
     * </pre>
     */
    public void load() {
        getElement().executeJs(PlaybackJs.class).load();
    }

    /**
     * Returns a read-only signal that tells whether the player is playing. It
     * follows what the player in the browser does, whether the playback was
     * started by a click {@link #onClick(Component) bound} to it, by
     * {@link #play()} from the server, by the visitor through the browser's
     * controls, or by {@link #setAutoplay(boolean) autoplay}.
     * <p>
     * The signal is {@link PlaybackState#UNKNOWN UNKNOWN} while the component
     * is not attached and until the browser has reported the state, which takes
     * a round trip after the component is attached or after the signal is first
     * asked for. The browser only reports changes once the signal has been
     * asked for, so a player whose state nobody observes causes no extra
     * traffic.
     * <p>
     * Use {@code Signal.effect(owner, ...)} to react to changes, and
     * {@code peek()} for a snapshot outside a reactive context:
     *
     * <pre>
     * Signal.effect(this, () -&gt; playButton.setText(
     *         video.playbackStateSignal().get() == PlaybackState.PLAYING ? "Pause"
     *                 : "Play"));
     * </pre>
     *
     * @return the read-only playback state signal, not <code>null</code>
     */
    public Signal<PlaybackState> playbackStateSignal() {
        if (playbackState == null) {
            ValueSignal<PlaybackState> state = new ValueSignal<>(
                    PlaybackState.UNKNOWN);
            playbackState = state.asReadonly();
            trackPlaybackState(state);
        }
        return playbackState;
    }

    private void trackPlaybackState(ValueSignal<PlaybackState> state) {
        for (String event : PLAYBACK_STATE_EVENTS) {
            listen(event, PLAYBACK_STATE, reported -> {
                if (reported != null) {
                    state.set(reported);
                }
            });
        }
        reportStateOnAttach(() -> state.set(PlaybackState.UNKNOWN));
    }

    /**
     * Returns a read-only signal with the current position of the playback,
     * counted from the beginning of the recording.
     * <p>
     * While the player is playing, the browser reports the position several
     * times a second, and the signal follows it at most once per
     * {@link #setTimeUpdateInterval(Duration) time update interval}, one second
     * by default. When the position changes in other ways — the playback is
     * paused, moved with {@link #seek(Duration)} or the browser's timeline,
     * reaches the end, or the player is loaded again — the signal gets the
     * exact position right away. Use it for a time display or to remember where
     * the visitor stopped:
     *
     * <pre>
     * Signal.effect(this, () -&gt; {
     *     if (video.playbackStateSignal().get() == PlaybackState.PAUSED
     *             &amp;&amp; video.currentTimeSignal()
     *                     .get() instanceof Media.Position.Known known) {
     *         savePosition(known.position());
     *     }
     * });
     * </pre>
     * <p>
     * The signal is {@link Position.Unknown} while the component is not
     * attached and until the browser has reported the position. The browser
     * only reports the position once the signal has been asked for. Use
     * {@code Signal.effect(owner, ...)} or a binding to react to changes, and
     * {@code peek()} for a snapshot outside a reactive context.
     *
     * @return the read-only position signal, not <code>null</code>
     * @see #seek(Duration)
     */
    public Signal<Position> currentTimeSignal() {
        if (currentTime == null) {
            ValueSignal<Position> time = new ValueSignal<>(
                    new Position.Unknown());
            currentTime = time.asReadonly();
            SerializableConsumer<@Nullable Double> update = seconds -> {
                if (seconds != null) {
                    time.set(new Position.Known(toDuration(seconds)));
                }
            };
            timeUpdateRegistration = listen("timeupdate", CURRENT_TIME, update)
                    .throttle(toMillis(timeUpdateInterval));
            for (String event : CURRENT_TIME_EVENTS) {
                listen(event, CURRENT_TIME, update);
            }
            reportStateOnAttach(() -> time.set(new Position.Unknown()));
        }
        return currentTime;
    }

    /**
     * Sets how often {@link #currentTimeSignal()} follows the position while
     * the player is playing. Each update is a round trip to the server, so a
     * longer interval means less traffic. One second, the default, suits a time
     * display that shows whole seconds; remembering where the visitor stopped
     * is fine with a longer one, since pausing, seeking and reaching the end
     * always update the position right away.
     *
     * @param interval
     *            the shortest time between two updates while playing, not
     *            <code>null</code>, at least one millisecond
     * @throws IllegalArgumentException
     *             if the interval is shorter than a millisecond
     */
    public void setTimeUpdateInterval(Duration interval) {
        Objects.requireNonNull(interval, "interval must not be null");
        if (interval.compareTo(Duration.ofMillis(1)) < 0) {
            throw new IllegalArgumentException(
                    "interval must be at least one millisecond: " + interval);
        }
        timeUpdateInterval = interval;
        if (timeUpdateRegistration != null) {
            timeUpdateRegistration.throttle(toMillis(interval));
        }
    }

    /**
     * Gets how often {@link #currentTimeSignal()} follows the position while
     * the player is playing.
     *
     * @return the time update interval, not <code>null</code>
     * @see #setTimeUpdateInterval(Duration)
     */
    public Duration getTimeUpdateInterval() {
        return timeUpdateInterval;
    }

    /**
     * Returns a read-only signal with the length of the recording.
     * <p>
     * The signal is {@link Length.Unknown} until the browser has loaded enough
     * of the file to know the length, and while the component is not attached;
     * it is {@link Length.Live} for a live stream, which has no length. The
     * browser only reports the length once the signal has been asked for; set
     * {@link #setPreload(Preload) preload} to {@link Preload#METADATA} or
     * {@link Preload#AUTO} to have it known before the playback starts.
     * <p>
     * Use {@code Signal.effect(owner, ...)} or a binding to react to changes,
     * and {@code peek()} for a snapshot outside a reactive context.
     *
     * @return the read-only length signal, not <code>null</code>
     */
    public Signal<Length> durationSignal() {
        if (lengthSignal == null) {
            ValueSignal<Length> length = new ValueSignal<>(
                    new Length.Unknown());
            lengthSignal = length.asReadonly();
            for (String event : DURATION_EVENTS) {
                listen(event, DURATION, reported -> {
                    if (reported != null) {
                        length.set(toLength(reported));
                    }
                });
            }
            reportStateOnAttach(() -> length.set(new Length.Unknown()));
        }
        return lengthSignal;
    }

    /*
     * Reads the length as the browser reports it: the duration property as a
     * string, so that a live stream's Infinity and an unknown length's NaN get
     * through.
     */
    private static Length toLength(String reported) {
        if ("Infinity".equals(reported)) {
            return new Length.Live();
        }
        try {
            double seconds = Double.parseDouble(reported);
            return Double.isFinite(seconds)
                    ? new Length.Known(toDuration(seconds))
                    : new Length.Unknown();
        } catch (NumberFormatException e) {
            return new Length.Unknown();
        }
    }

    /**
     * Returns a read-only signal that tells whether the player is muted. It
     * follows {@link #setMuted(boolean)}, and also the visitor muting or
     * unmuting the player through the browser's controls: once this signal or
     * {@link #volumeSignal()} has been asked for, such a change is sent to the
     * server, so {@link #isMuted()} returns it as well and a later
     * {@link #setMuted(boolean)} can undo it.
     * <p>
     * Use {@code Signal.effect(owner, ...)} or a binding to react to changes,
     * and {@code peek()} for a snapshot outside a reactive context.
     *
     * @return the read-only muted signal, not <code>null</code>
     */
    public Signal<Boolean> mutedSignal() {
        if (muted == null) {
            ValueSignal<Boolean> live = new ValueSignal<>(isMuted());
            muted = live.asReadonly();
            syncFromPlayer(MUTED_PROPERTY, () -> live.set(isMuted()));
        }
        return muted;
    }

    /**
     * Sets the volume of the player, from <code>0</code> for silent to
     * <code>1</code> for full volume, the default. The visitor can still change
     * it through the browser's controls; {@link #volumeSignal()} follows that.
     * Muting the player with {@link #setMuted(boolean)} keeps the volume.
     * <p>
     * Some browsers, such as Safari on iOS, do not let a page change the volume
     * and always play at full volume; muting works there.
     *
     * @param volume
     *            the volume, from <code>0</code> to <code>1</code>
     * @throws IllegalArgumentException
     *             if the volume is not between <code>0</code> and
     *             <code>1</code>
     */
    public void setVolume(double volume) {
        if (!(volume >= 0 && volume <= 1)) {
            throw new IllegalArgumentException(
                    "volume must be between 0 and 1: " + volume);
        }
        getElement().setProperty(VOLUME_PROPERTY, volume);
    }

    /**
     * Gets the volume set with {@link #setVolume(double)}. A change the visitor
     * makes through the browser's controls is reflected here only once
     * {@link #mutedSignal()} or {@link #volumeSignal()} has been asked for.
     *
     * @return the volume, from <code>0</code> to <code>1</code>
     */
    public double getVolume() {
        // The browser keeps the volume between 0 and 1, but the value
        // synchronized from it is not checked otherwise
        double value = getElement().getProperty(VOLUME_PROPERTY, 1.0);
        return Double.isFinite(value) ? Math.clamp(value, 0.0, 1.0) : 1.0;
    }

    /**
     * Returns a read-only signal with the volume of the player, from
     * <code>0</code> to <code>1</code>. It follows {@link #setVolume(double)},
     * and also the visitor changing the volume through the browser's controls:
     * once this signal or {@link #mutedSignal()} has been asked for, such a
     * change is sent to the server, so {@link #getVolume()} returns it as well
     * and a later {@link #setVolume(double)} can undo it. Muting does not
     * change the volume; see {@link #mutedSignal()}.
     * <p>
     * Use {@code Signal.effect(owner, ...)} or a binding to react to changes,
     * and {@code peek()} for a snapshot outside a reactive context.
     *
     * @return the read-only volume signal, not <code>null</code>
     */
    public Signal<Double> volumeSignal() {
        if (volume == null) {
            ValueSignal<Double> live = new ValueSignal<>(getVolume());
            volume = live.asReadonly();
            syncFromPlayer(VOLUME_PROPERTY, () -> live.set(getVolume()));
        }
        return volume;
    }

    /*
     * Runs the given update whenever the property changes, from the server or
     * the browser, and makes the browser send the muted and volume properties,
     * which the visitor can change through the browser's controls. They are
     * synchronized rather than set on the server, so that a value is not sent
     * back to the browser, where it could undo a newer change by the visitor.
     */
    private void syncFromPlayer(String property, SerializableRunnable update) {
        getElement().addPropertyChangeListener(property, event -> update.run());
        if (!syncsSound) {
            syncsSound = true;
            // The browser fires volumechange for both. Also on the event that
            // asks for the state, as the visitor may have changed the sound
            // before the signal was asked for.
            for (String event : List.of(VOLUME_CHANGE_EVENT,
                    REPORT_STATE_EVENT)) {
                // Not debounced or throttled like seeked, although dragging
                // the volume slider fires volumechange over and over: the
                // client then loses property values it buffers for the event
                getElement().addEventListener(event, domEvent -> {
                }).synchronizeProperty(MUTED_PROPERTY)
                        .synchronizeProperty(VOLUME_PROPERTY).allowInert()
                        .setDisabledUpdateMode(DisabledUpdateMode.ALWAYS);
            }
        }
        if (isAttached()) {
            reportState();
        }
    }

    /*
     * Listens to an event of the player and hands the value it reports to the
     * given consumer. The value is reported also behind a modal dialog and
     * while the player is disabled, since the player keeps playing then.
     */
    private <T> DomListenerRegistration listen(String event,
            DomEventData<T> data, SerializableConsumer<@Nullable T> onValue) {
        DomListenerRegistration registration = getElement().addEventListener(
                event, domEvent -> onValue.accept(domEvent.getEventData(data)));
        if (SEEKED_EVENT.equals(event)) {
            // Dragging the browser's timeline fires seeked over and over. The
            // client sends a pending seeked before any other event, so the
            // order of the reported values is kept.
            registration.debounce(DRAG_DEBOUNCE_MILLIS);
        }
        return registration.addEventData(data).allowInert()
                .setDisabledUpdateMode(DisabledUpdateMode.ALWAYS);
    }

    /*
     * Asks the browser for the state of the player now, if it is attached, and
     * each time it is attached again, because a reattached component gets a new
     * player and a component moved within the page keeps playing without firing
     * any event. The given reset runs on detach.
     */
    private void reportStateOnAttach(SerializableRunnable reset) {
        addDetachListener(event -> reset.run());
        if (!reportsStateOnAttach) {
            reportsStateOnAttach = true;
            addAttachListener(event -> reportState());
        }
        if (isAttached()) {
            reportState();
        }
    }

    /*
     * One report serves every signal in use, so the requests made during one
     * round trip, such as by asking for several signals at once, are merged
     * into one.
     */
    private void reportState() {
        if (reportPending) {
            return;
        }
        reportPending = true;
        int request = ++reportRequest;
        if (!cancelsPendingReportOnDetach) {
            cancelsPendingReportOnDetach = true;
            // A request still waiting for the response is either dropped,
            // when the component moves to another UI, or run on a later
            // attach, which asks again anyway
            addDetachListener(event -> {
                reportPending = false;
                reportRequest++;
            });
        }
        getElement().getNode().runWhenAttached(
                ui -> ui.beforeClientResponse(this, context -> {
                    if (request == reportRequest) {
                        reportPending = false;
                        getElement().executeJs(PlaybackJs.class).reportState();
                    }
                }));
    }

    private static Duration toDuration(double seconds) {
        // Also a NaN, which no comparison matches
        if (Double.isNaN(seconds) || seconds <= 0) {
            return Duration.ZERO;
        }
        return Duration.ofNanos(Math.round(seconds * 1e9));
    }

    private static int toMillis(Duration interval) {
        Duration longest = Duration.ofMillis(Integer.MAX_VALUE);
        return interval.compareTo(longest) > 0 ? Integer.MAX_VALUE
                : (int) interval.toMillis();
    }

    /**
     * How a media component starts the playback from the server, as a
     * JavaScript definition for {@link Element#executeJs(Class)} and, while the
     * player is disabled,
     * {@link com.vaadin.flow.component.page.Page#executeJs(Class)}, through
     * which the answer gets through also then.
     */
    @JsDefinition
    public interface StartPlaybackJs extends JsInvokers {

        /**
         * Starts the playback of a player. An interrupted request, which the
         * browser reports as an <code>AbortError</code> when the playback is
         * paused or the source changes before it has started, is the expected
         * outcome of those calls, not a failure.
         *
         * @param media
         *            the media element to start
         * @return the pending result, which answers with <code>null</code> when
         *         the playback started or was interrupted, or else with the
         *         name and the message of the error
         */
        @JsExpression("return $0.play().then(() => null, e => e.name === 'AbortError' ? null : { name: e.name, message: e.message });")
        PendingJavaScriptResult play(Element media);
    }

    /**
     * The playback operations of a media component, as JavaScript definitions
     * for {@link Element#executeJs(Class)}.
     */
    @JsDefinition
    public interface PlaybackJs extends JsInvokers {

        /**
         * Pauses the playback.
         */
        @JsExpression("this.pause()")
        void pause();

        /**
         * Moves the playback to a position.
         *
         * @param seconds
         *            the position in seconds from the beginning
         */
        @JsExpression("this.currentTime = $0")
        void seek(double seconds);

        /**
         * Loads the sources of the player again.
         */
        @JsExpression("this.load()")
        void load();

        /**
         * Makes the player report its state, by firing an event on it that the
         * component listens to while any of its state signals, such as
         * {@link Media#playbackStateSignal()}, is in use.
         */
        @JsExpression("this.dispatchEvent(new Event('vaadin-report-media-state'))")
        void reportState();
    }

    /**
     * The event data a media component sends with the events after which the
     * state of the player may have changed, as JavaScript definitions for
     * {@link JsSnippets#of(Class)}.
     */
    @JsDefinition
    public interface PlayerStateJs extends JsSnippets {

        /**
         * Event data that reads whether the player is playing.
         *
         * @return the event data, which is the name of a {@link PlaybackState}
         *         constant
         */
        @JsExpression("return element.ended ? 'ENDED' : element.paused ? 'PAUSED' : 'PLAYING';")
        DomEventData<PlaybackState> readPlaybackState();

        /**
         * Event data that reads the position of the playback.
         *
         * @return the event data, which is the position in seconds from the
         *         beginning
         */
        @JsExpression("return element.currentTime;")
        DomEventData<Double> readCurrentTime();

        /**
         * Event data that reads the length of the recording.
         *
         * @return the event data, which is the length in seconds as a string:
         *         <code>NaN</code> while it is not known, and
         *         <code>Infinity</code> for a live stream
         */
        @JsExpression("return String(element.duration);")
        DomEventData<String> readDuration();
    }
}
