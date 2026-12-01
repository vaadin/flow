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

import java.lang.ref.Reference;
import java.lang.ref.WeakReference;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import com.vaadin.flow.component.internal.PendingJavaScriptInvocation;
import com.vaadin.flow.component.trigger.internal.TriggerTestUtil;
import com.vaadin.flow.dom.DebouncePhase;
import com.vaadin.flow.dom.DomEvent;
import com.vaadin.flow.dom.ElementUtil;
import com.vaadin.flow.dom.JsFunction;
import com.vaadin.flow.dom.impl.ElementJsInitializerRegistration.InitializerJs;
import com.vaadin.flow.internal.ConstantPoolKey;
import com.vaadin.flow.internal.CurrentInstance;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.internal.change.MapPutChange;
import com.vaadin.flow.internal.nodefeature.ElementListenerMap;
import com.vaadin.flow.internal.nodefeature.ReturnChannelRegistration;
import com.vaadin.flow.js.JsCall;
import com.vaadin.flow.js.JsSnippets;
import com.vaadin.flow.server.MockVaadinServletService;
import com.vaadin.flow.shared.JsonConstants;
import com.vaadin.flow.signals.Signal;
import com.vaadin.tests.util.AlwaysLockedVaadinSession;
import com.vaadin.tests.util.MockUI;
import com.vaadin.tests.util.TestUtil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The cases that {@link Video} and {@link Audio} share, run for both of them
 * through the concrete subclasses of this class.
 */
abstract class MediaTest extends ComponentTest {

    private static final String REPORT_PLAYBACK_STATE_EVENT = "vaadin-report-playback-state";

    private static final List<String> PLAYBACK_STATE_EVENTS = List.of("play",
            "pause", "ended", "emptied", "seeked", REPORT_PLAYBACK_STATE_EVENT);

    private MockUI ui;

    @BeforeEach
    void setCurrentUi() {
        // adding a source from a DownloadHandler registers a resource in the
        // session of the current UI, which the mock UI becomes
        ui = new MockUI(
                new AlwaysLockedVaadinSession(new MockVaadinServletService()));
    }

    @AfterEach
    void tearDown() {
        CurrentInstance.clearAll();
    }

    @Override
    protected void addProperties() {
        // shown by default, and the generic cases expect the attribute only
        // for the non-default value; covered by its own test below
        whitelistProperty("controlsVisible");
        addProperty("autoplay", boolean.class, false, true, false, true);
        addProperty("loop", boolean.class, false, true, false, true);
        // a property rather than an attribute, and kept when set back to false
        // so that it unmutes a player that is already muted
        addProperty("muted", boolean.class, false, true, false, false);
        addProperty("preload", Media.Preload.class, null,
                Media.Preload.METADATA, false, true);
    }

    @Test
    @Override
    protected void testHasAriaLabelIsImplemented() {
        super.testHasAriaLabelIsImplemented();
    }

    /**
     * Creates the component under test with the given sources, through the
     * varargs constructor that both media components expose.
     */
    protected abstract Media createMedia(Source... sources);

    @Test
    void addSource_appendsSourcesInTheOrderTheyWereAdded() {
        Media media = (Media) getComponent();

        Source webm = media.addSource("/intro.webm", "video/webm");
        Source mp4 = media.addSource("/intro.mp4", "video/mp4");
        // fallback content is a child too, but not a source
        media.add(new Paragraph("Your browser cannot play this recording."));

        assertEquals(List.of(webm, mp4), media.getSources());
        assertEquals("/intro.webm", webm.getSrc());
        assertEquals("video/webm", webm.getType());
        assertSame(media, mp4.getParent().orElse(null));
    }

    @Test
    void addSource_downloadHandler_srcPointsAtTheHandler() {
        Media media = (Media) getComponent();

        Source source = media.addSource(
                event -> event.getWriter().write("media bytes"), "audio/mpeg");

        assertTrue(source.getSrc().startsWith("VAADIN/dynamic/resource/-1/"),
                "The source should be served from a dynamic resource, was "
                        + source.getSrc());
        assertEquals("audio/mpeg", source.getType());
    }

    @Test
    void sourcesConstructor_addsTheSources() {
        Source source = new Source("/intro.mp4", "video/mp4");

        Media media = createMedia(source);

        assertEquals(List.of(source), media.getSources());
    }

    @Test
    void controlsVisible_shownByDefault_canBeHiddenAndShownAgain() {
        // checked through both constructors, since a player without controls
        // gives the visitor no way to start it
        for (Media media : List.of((Media) getComponent(),
                createMedia(new Source("/intro.mp4", "video/mp4")))) {
            assertTrue(media.isControlsVisible());
            assertTrue(media.getElement().hasAttribute("controls"));

            media.setControlsVisible(false);
            assertFalse(media.isControlsVisible());
            assertFalse(media.getElement().hasAttribute("controls"));

            media.setControlsVisible(true);
            assertTrue(media.isControlsVisible());
            assertTrue(media.getElement().hasAttribute("controls"));
        }
    }

    @Test
    void getPreload_matchesTheKeywordRegardlessOfCase() {
        Media media = (Media) getComponent();

        // preload is an HTML enumerated attribute, so its keywords are matched
        // ASCII case-insensitively
        media.getElement().setAttribute("preload", "NONE");
        assertEquals(Media.Preload.NONE, media.getPreload());

        media.getElement().setAttribute("preload", "Metadata");
        assertEquals(Media.Preload.METADATA, media.getPreload());
    }

    @Test
    void pauseSeekAndLoad_sendTheCommandsToThePlayer() {
        Media media = createMedia();
        ui.add(media);

        media.pause();
        assertEquals(new JsCall(Media.PlaybackJs.class, "pause", List.of()),
                ui.onlyScheduledJsCall());

        media.seek(Duration.ofSeconds(90, 500_000_000));
        assertEquals(new JsCall(Media.PlaybackJs.class, "seek", List.of(90.5)),
                ui.onlyScheduledJsCall());

        Duration negative = Duration.ofMillis(-1);
        assertThrows(IllegalArgumentException.class,
                () -> media.seek(negative));

        media.load();
        assertEquals(new JsCall(Media.PlaybackJs.class, "load", List.of()),
                ui.onlyScheduledJsCall());
    }

    @Test
    void play_reportsWhatTheBrowserRefused_notAnInterruptionOrSuccess() {
        Media media = createMedia();
        ui.add(media);
        ui.dumpPendingJsInvocations();
        List<Media.PlaybackError> errors = new ArrayList<>();

        // without a callback, a refusal or a failure is only logged, which
        // this checks only as far as that answering does not throw
        media.play();
        media.play();
        List<PendingJavaScriptInvocation> unobserved = ui
                .dumpPendingJsInvocations();
        assertEquals(
                new JsCall(Media.StartPlaybackJs.class, "play",
                        List.of(media.getElement())),
                unobserved.get(0).getInvocation().getJsCall());
        unobserved.get(0).complete(JacksonUtils.readTree("""
                {"name": "NotAllowedError", "message": "needs a gesture"}"""));
        unobserved.get(1)
                .completeExceptionally(JacksonUtils.createNode("failed"));

        for (int i = 0; i < 3; i++) {
            media.play(errors::add);
        }
        List<PendingJavaScriptInvocation> plays = ui.dumpPendingJsInvocations();
        assertEquals(3, plays.size());
        for (PendingJavaScriptInvocation play : plays) {
            assertEquals(
                    new JsCall(Media.StartPlaybackJs.class, "play",
                            List.of(media.getElement())),
                    play.getInvocation().getJsCall());
        }
        // the browser answers null for a playback that started or that pause()
        // interrupted; the mapping of the other error names is shared with the
        // click binding and tested there
        plays.get(0).complete(JacksonUtils.nullNode());
        // an error without a message gets an empty one
        plays.get(1).complete(JacksonUtils.readTree("""
                {"name": "NotAllowedError"}"""));
        plays.get(2).completeExceptionally(
                JacksonUtils.createNode("bridge failed"));

        assertEquals(2, errors.size(), "Errors were: " + errors);
        assertEquals(new Media.PlaybackError(
                Media.PlaybackErrorCode.NOT_ALLOWED, ""), errors.get(0));
        assertEquals(Media.PlaybackErrorCode.UNKNOWN, errors.get(1).code());
        assertTrue(errors.get(1).message().contains("bridge failed"),
                errors.get(1).message());
    }

    @Test
    void play_runsInOrderWithTheOtherCalls_andOnceAttached() {
        Media media = createMedia();
        media.play();
        assertEquals(List.of(), ui.dumpPendingJsInvocations());

        ui.add(media);
        assertEquals(
                List.of(new JsCall(Media.StartPlaybackJs.class, "play",
                        List.of(media.getElement()))),
                ui.dumpPendingJsInvocations().stream().map(
                        invocation -> invocation.getInvocation().getJsCall())
                        .filter(call -> call != null
                                && call.methodName().equals("play"))
                        .toList());

        media.load();
        media.play();
        media.pause();
        assertEquals(List.of("load", "play", "pause"),
                ui.dumpPendingJsInvocations().stream()
                        .map(invocation -> invocation.getInvocation()
                                .getJsCall().methodName())
                        .toList());

        // waits with the other calls while the player is hidden
        media.setVisible(false);
        media.load();
        media.play();
        assertEquals(List.of(), ui.dumpPendingJsInvocations());
        media.setVisible(true);
        assertEquals(List.of("load", "play"),
                ui.dumpPendingJsInvocations().stream()
                        .map(invocation -> invocation.getInvocation())
                        .filter(invocation -> invocation.getJsCall() != null)
                        .map(invocation -> invocation.getJsCall().methodName())
                        .toList());

        // through the page while the player is disabled, since Flow drops the
        // answers of a disabled element; the browser test covers that
        media.getElement().setEnabled(false);
        ui.dumpPendingJsInvocations();
        media.load();
        media.play();
        media.pause();
        List<PendingJavaScriptInvocation> calls = ui.dumpPendingJsInvocations();
        assertEquals(List.of("load", "play", "pause"),
                calls.stream().map(invocation -> invocation.getInvocation()
                        .getJsCall().methodName()).toList());
        assertSame(ui.getElement().getNode(), calls.get(1).getOwner());
    }

    @Test
    void onClickPlayFrom_setsThePositionInTheClickHandler() {
        Media media = createMedia();
        NativeButton button = new NativeButton();
        ui.add(button, media);

        Media.onClick(button).play(media, Duration.ofMillis(12_500));
        JsFunction action = onlyInstalledAction(clickHandlerCalls(button));
        assertEquals("playFrom",
                TriggerTestUtil.snippetOf(MediaBinding.PlayJs.class, action));
        assertEquals(List.of(media.getElement(), 12.5), action.getCaptures());

        List<Media.PlaybackError> errors = new ArrayList<>();
        Media.onClick(button).play(media, Duration.ofSeconds(3), errors::add);
        List<JsCall> calls = clickHandlerCalls(button);
        JsFunction reported = (JsFunction) onlyInstalledAction(calls)
                .getCaptures().get(0);
        assertEquals("playFrom",
                TriggerTestUtil.snippetOf(MediaBinding.PlayJs.class, reported));
        assertEquals(List.of(media.getElement(), 3.0), reported.getCaptures());
        returnChannel(calls).invoke(outcome("""
                {"ok": false, "error": {"name": "NotAllowedError",
                                        "message": "denied"}}"""));
        assertEquals(
                List.of(new Media.PlaybackError(
                        Media.PlaybackErrorCode.NOT_ALLOWED, "denied")),
                errors);

        Duration negative = Duration.ofMillis(-1);
        MediaBinding binding = Media.onClick(button);
        assertThrows(IllegalArgumentException.class,
                () -> binding.play(media, negative));
        assertThrows(IllegalArgumentException.class,
                () -> binding.play(media, negative, errors::add));
        // a binding without any play is reported as a mistake
        binding.play(media);
        ui.dumpPendingJsInvocations();
    }

    @Test
    void onClickPlay_startsThePlayerInTheClickHandler_whileItIsAttached() {
        Media media = createMedia();
        NativeButton button = new NativeButton();
        ui.add(button);

        Media.onClick(button).play(media);
        assertEquals(List.of(), clickHandlerCalls(button),
                "Nothing should be wired before the player is attached");

        ui.add(media);
        assertStartsPlayer(media, clickHandlerCalls(button));

        ui.remove(media);
        assertEquals(List.of("dispose"),
                clickHandlerCalls(button).stream().map(JsCall::methodName)
                        .toList(),
                "A detached player should not be started by a click");

        // a reattached player has a new DOM node, which the click has to start
        ui.add(media);
        assertStartsPlayer(media, clickHandlerCalls(button));
    }

    @Test
    void onClickPlay_buttonDetached_playerDoesNotKeepTheButton()
            throws InterruptedException {
        Media media = createMedia();
        ui.add(media);

        WeakReference<NativeButton> removedButton = bindAndRemoveButton(media);

        assertTrue(TestUtil.isGarbageCollected(removedButton));
        Reference.reachabilityFence(media);
    }

    @Test
    void onClickPlay_buttonAttachedAgain_followsThePlayerAgain() {
        Media media = createMedia();
        NativeButton button = new NativeButton();
        ui.add(button, media);
        Media.onClick(button).play(media);
        ui.dumpPendingJsInvocations();

        ui.remove(button);
        ui.remove(media);
        ui.add(media);
        // what a detached button keeps is not sent, so only the garbage
        // collection test can tell whether the player still refers to it
        ui.dumpPendingJsInvocations();

        ui.add(button);
        assertStartsPlayer(media, clickHandlerCalls(button));

        ui.remove(media);
        assertEquals(List.of("dispose"), clickHandlerCalls(button).stream()
                .map(JsCall::methodName).toList());
        ui.add(media);
        assertStartsPlayer(media, clickHandlerCalls(button));
    }

    @Test
    void onClickPlay_boundBeforeAttach_buttonAttachedFirst_startsThePlayerOnceItIsAttached() {
        Media media = createMedia();
        NativeButton button = new NativeButton();
        Media.onClick(button).play(media);

        ui.add(button);
        assertEquals(List.of(), installedHandlers(clickHandlerCalls(button)),
                "Nothing should be wired before the player is attached");
        ui.add(media);
        assertStartsPlayer(media, clickHandlerCalls(button));
    }

    @Test
    void onClickPlay_boundBeforeAttach_playerAttachedFirst_startsThePlayer() {
        Media media = createMedia();
        NativeButton button = new NativeButton();
        Media.onClick(button).play(media);

        ui.add(media);
        ui.add(button);
        assertStartsPlayer(media, clickHandlerCalls(button));
    }

    @Test
    void onClickPlay_buttonAttachedAgainWhilePlayerIsAway_startsThePlayerOnceItIsBack() {
        Media media = createMedia();
        NativeButton button = new NativeButton();
        ui.add(button, media);
        Media.onClick(button).play(media);
        ui.dumpPendingJsInvocations();

        ui.remove(button);
        ui.remove(media);
        ui.add(button);
        assertEquals(List.of(), installedHandlers(clickHandlerCalls(button)));

        ui.add(media);
        assertStartsPlayer(media, clickHandlerCalls(button));
    }

    @Test
    void onClickPlay_boundToDetachedPlayer_buttonRemoved_playerDoesNotKeepTheButton()
            throws InterruptedException {
        Media media = createMedia();

        WeakReference<NativeButton> removedButton = bindAndRemoveButton(media);

        assertTrue(TestUtil.isGarbageCollected(removedButton));
        Reference.reachabilityFence(media);
    }

    /*
     * Binds a new button to the player, then removes the button. Only the
     * returned reference refers to the button once this returns.
     */
    private WeakReference<NativeButton> bindAndRemoveButton(Media media) {
        NativeButton button = new NativeButton();
        ui.add(button);
        Media.onClick(button).play(media);
        ui.dumpPendingJsInvocations();

        ui.remove(button);
        ui.dumpPendingJsInvocations();
        ui.getInternals().getStateTree().collectChanges(change -> {
        });
        return new WeakReference<>(button);
    }

    @Test
    void onClickPlay_playerAndButtonDetachedThenAttachedTogether_installsOneHandler() {
        Media media = createMedia();
        NativeButton button = new NativeButton();
        ui.add(button, media);
        Media.onClick(button).play(media);
        ui.dumpPendingJsInvocations();

        // attach listeners run in tree order, so try both orders
        for (boolean buttonFirst : List.of(true, false)) {
            media.removeFromParent();
            button.removeFromParent();
            ui.dumpPendingJsInvocations();
            ui.add(buttonFirst ? new Div(button, media)
                    : new Div(media, button));
            assertStartsPlayer(media, clickHandlerCalls(button));
        }
    }

    @Test
    void onClickWithoutPlay_isReported() {
        NativeButton button = new NativeButton();
        ui.add(button);

        Media.onClick(button);

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> ui.dumpPendingJsInvocations());
        assertTrue(
                exception.getMessage().contains(
                        "ClickTrigger was created but no action was assigned"),
                exception.getMessage());
    }

    @Test
    void onClickPlay_twoPlayers_eachKeepsItsOwnClickHandler() {
        Media first = createMedia();
        Media second = createMedia();
        NativeButton button = new NativeButton();
        ui.add(button, first, second);

        MediaBinding binding = Media.onClick(button);
        binding.play(first);
        binding.play(second);
        assertEquals(2, clickHandlerCalls(button).size());

        ui.remove(first);
        assertEquals(List.of("dispose"),
                clickHandlerCalls(button).stream().map(JsCall::methodName)
                        .toList(),
                "Only the handler of the detached player should be removed");

        ui.add(first);
        assertStartsPlayer(first, clickHandlerCalls(button));
    }

    @Test
    void onClickPlay_reportsWhatTheBrowserRefused() {
        Media media = createMedia();
        NativeButton button = new NativeButton();
        ui.add(button, media);
        List<Media.PlaybackError> errors = new ArrayList<>();

        Media.onClick(button).play(media, errors::add);
        ReturnChannelRegistration channel = returnChannel(
                clickHandlerCalls(button));
        // reattaching the player reinstalls the click handler, which keeps
        // reporting through the same channel instead of adding one each time
        ui.remove(media);
        ui.add(media);
        assertSame(channel, returnChannel(clickHandlerCalls(button)));

        channel.invoke(outcome("""
                {"ok": true}"""));
        channel.invoke(outcome("""
                {"ok": false, "error": {"name": "NotAllowedError",
                                        "message": "denied"}}"""));
        channel.invoke(outcome("""
                {"ok": false, "error": {"name": "NotSupportedError",
                                        "message": "no source"}}"""));
        channel.invoke(outcome("""
                {"ok": false, "error": {"name": "SecurityError",
                                        "message": "other"}}"""));

        assertEquals(List.of(
                new Media.PlaybackError(Media.PlaybackErrorCode.NOT_ALLOWED,
                        "denied"),
                new Media.PlaybackError(Media.PlaybackErrorCode.NOT_SUPPORTED,
                        "no source"),
                new Media.PlaybackError(Media.PlaybackErrorCode.UNKNOWN,
                        "other")),
                errors);
    }

    @Test
    void playbackStateSignal_notAskedFor_playerSendsNothing() {
        Media media = createMedia();
        ui.add(media);
        assertEquals(List.of(), ui.dumpPendingJsInvocations(),
                "An attached player should not be asked for its state");
        ElementListenerMap listeners = media.getElement().getNode()
                .getFeature(ElementListenerMap.class);
        for (String eventType : PLAYBACK_STATE_EVENTS) {
            assertEquals(Set.of(), listeners.getSnippetEntries(eventType),
                    eventType + " should not be sent to the server");
        }

        media.playbackStateSignal();
        String playbackStateKey = ElementListenerMap.getEventDataKey(
                JsSnippets.of(Media.PlaybackStateJs.class).readPlaybackState());
        for (String eventType : PLAYBACK_STATE_EVENTS) {
            assertEquals(Set.of(playbackStateKey),
                    listeners.getSnippetEntries(eventType).stream()
                            .map(ElementListenerMap.SnippetEntry::key)
                            .collect(Collectors.toSet()),
                    eventType + " should be sent with the playback state");
        }
    }

    @Test
    void playbackStateSignal_onlySeekedIsDebounced() {
        Media media = createMedia();
        media.playbackStateSignal();

        Map<String, Integer> debounces = new HashMap<>();
        media.getElement().getNode().getFeature(ElementListenerMap.class)
                .collectChanges(change -> {
                    MapPutChange put = (MapPutChange) change;
                    ObjectNode constants = JacksonUtils.createObjectNode();
                    ((ConstantPoolKey) put.getValue()).export(constants);
                    JsonNode settings = constants
                            .get(JacksonUtils.getKeys(constants).get(0));
                    debounces.put(put.getKey(),
                            settings.path(ElementListenerMap.ALWAYS_TRUE_FILTER)
                                    .path(0).path(0).asInt(0));
                });

        Map<String, Integer> expected = new HashMap<>();
        PLAYBACK_STATE_EVENTS.forEach(eventType -> expected.put(eventType,
                eventType.equals("seeked") ? 100 : 0));
        assertEquals(expected, debounces);
    }

    @Test
    void playbackStateSignal_followsThePlayerWhileAttached() {
        Media media = createMedia();
        Signal<Media.PlaybackState> state = media.playbackStateSignal();
        assertSame(state, media.playbackStateSignal());
        assertEquals(Media.PlaybackState.UNKNOWN, state.peek());

        // a player that appears is asked for its state, since it may already
        // be playing
        ui.add(media);
        assertReportRequested(media, "PLAYING");
        assertEquals(Media.PlaybackState.PLAYING, state.peek());

        String reported = "ENDED";
        for (String eventType : PLAYBACK_STATE_EVENTS) {
            reported = reported.equals("ENDED") ? "PAUSED" : "ENDED";
            fireWithPlaybackState(media, eventType, reported);
            assertEquals(Media.PlaybackState.valueOf(reported), state.peek(),
                    "after " + eventType);
        }

        // the player keeps playing behind a modal dialog and while disabled
        ElementUtil.setInert(ui.getElement(), true);
        // the inert state takes effect when the changes are sent
        ui.getInternals().getStateTree().collectChanges(change -> {
        });
        fireWithPlaybackState(media, "play", "PLAYING");
        assertEquals(Media.PlaybackState.PLAYING, state.peek(),
                "while the UI is inert");
        ElementUtil.setInert(ui.getElement(), false);
        // the inert state takes effect when the changes are sent
        ui.getInternals().getStateTree().collectChanges(change -> {
        });
        media.getElement().setEnabled(false);
        fireWithPlaybackState(media, "ended", "ENDED");
        assertEquals(Media.PlaybackState.ENDED, state.peek(),
                "while the player is disabled");

        ui.remove(media);
        assertEquals(Media.PlaybackState.UNKNOWN, state.peek());

        // a reattached player is a new one in the browser, so it is asked again
        ui.add(media);
        assertReportRequested(media, "PAUSED");
        assertEquals(Media.PlaybackState.PAUSED, state.peek());
    }

    @Test
    void playbackStateSignal_askedForWhileAttachedAndDisabled_readsTheState() {
        Media media = createMedia();
        ui.add(media);
        media.getElement().setEnabled(false);
        ui.dumpPendingJsInvocations();

        // a disabled player still plays, for example with autoplay
        Signal<Media.PlaybackState> state = media.playbackStateSignal();
        assertReportRequested(media, "PLAYING");
        assertEquals(Media.PlaybackState.PLAYING, state.peek());
    }

    private void assertReportRequested(Media media, String reported) {
        assertEquals(new JsCall(Media.PlaybackJs.class, "reportPlaybackState",
                List.of()), ui.onlyScheduledJsCall());
        fireWithPlaybackState(media, REPORT_PLAYBACK_STATE_EVENT, reported);
    }

    /*
     * The calls that install or remove click handlers on the button since the
     * last call.
     */
    private List<JsCall> clickHandlerCalls(NativeButton button) {
        List<JsCall> calls = new ArrayList<>();
        for (PendingJavaScriptInvocation invocation : ui
                .dumpPendingJsInvocations()) {
            JsCall call = invocation.getInvocation().getJsCall();
            if (call != null && call.definitionType() == InitializerJs.class) {
                assertSame(button.getElement().getNode(), invocation.getOwner(),
                        "The click handler should be on the button");
                calls.add(call);
            }
        }
        return calls;
    }

    private static JsFunction onlyInstalledAction(List<JsCall> calls) {
        List<JsCall> installs = calls.stream()
                .filter(call -> call.methodName().equals("init")).toList();
        assertEquals(1, installs.size(), "Expected one click handler");
        JsFunction install = (JsFunction) installs.get(0).arguments().get(1);
        return (JsFunction) install.getCaptures().get(0);
    }

    private static List<JsCall> installedHandlers(List<JsCall> calls) {
        return calls.stream().filter(call -> call.methodName().equals("init"))
                .toList();
    }

    private static void assertStartsPlayer(Media media, List<JsCall> calls) {
        JsFunction action = onlyInstalledAction(calls);
        assertEquals("play",
                TriggerTestUtil.snippetOf(MediaBinding.PlayJs.class, action));
        assertSame(media.getElement(), action.getCaptures().get(0));
    }

    private static ReturnChannelRegistration returnChannel(List<JsCall> calls) {
        return onlyInstalledAction(calls).getCaptures().stream()
                .filter(ReturnChannelRegistration.class::isInstance)
                .map(ReturnChannelRegistration.class::cast).findFirst()
                .orElseThrow();
    }

    private static ArrayNode outcome(String json) {
        return JacksonUtils.createArrayNode().add(JacksonUtils.readTree(json));
    }

    private static void fireWithPlaybackState(Media media, String eventType,
            String reported) {
        String key = ElementListenerMap.getEventDataKey(
                JsSnippets.of(Media.PlaybackStateJs.class).readPlaybackState());
        ObjectNode eventData = JacksonUtils.createObjectNode().put(key,
                reported);
        if (eventType.equals("seeked")) {
            // seeked is debounced, so the client sends it when it settles
            eventData.put(JsonConstants.EVENT_DATA_PHASE,
                    DebouncePhase.TRAILING.getIdentifier());
        }
        media.getElement().getNode().getFeature(ElementListenerMap.class)
                .fireEvent(
                        new DomEvent(media.getElement(), eventType, eventData));
    }
}
