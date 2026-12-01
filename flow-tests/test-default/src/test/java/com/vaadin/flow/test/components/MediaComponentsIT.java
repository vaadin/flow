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
package com.vaadin.flow.test.components;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.LongPredicate;

import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.Assertions;
import org.openqa.selenium.By;
import org.openqa.selenium.TimeoutException;
import org.openqa.selenium.WebElement;

import com.vaadin.flow.component.html.testbench.AudioElement;
import com.vaadin.flow.component.html.testbench.VideoElement;
import com.vaadin.flow.test.TestFor;
import com.vaadin.testbench.BrowserTest;

import static com.vaadin.flow.test.components.MediaComponentsView.POSTER_PAYLOAD;
import static com.vaadin.flow.test.components.MediaComponentsView.SAMPLE_COUNT;
import static com.vaadin.flow.test.components.MediaComponentsView.SAMPLE_RATE;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that the media components produce a player the browser can really
 * use: an audio file served by a download handler is decoded, a player can be
 * started by a click and paused and moved from the server, and a video whose
 * formats are all unavailable ends up reporting that it found nothing to play.
 */
@TestFor(MediaComponentsView.class)
public class MediaComponentsIT extends AbstractStreamResourceIT {

    @BrowserTest
    public void audioFromDownloadHandler_isDecodedByTheBrowser() {
        open();

        AudioElement audio = $(AudioElement.class).id("audio-player");
        assertTrue(audio.hasAttribute("controls"),
                "The audio player should show the browser controls");

        // HAVE_METADATA or more means the browser fetched the file and read it
        waitUntil(driver -> ((Number) executeScript(
                "return arguments[0].readyState", audio)).intValue() >= 1);

        double duration = ((Number) executeScript(
                "return arguments[0].duration", audio)).doubleValue();
        Assertions.assertEquals(SAMPLE_COUNT / (double) SAMPLE_RATE, duration,
                0.05,
                "The browser should have decoded the audio the download handler serves");
    }

    @BrowserTest
    public void videoWithoutAPlayableSource_reportsThatItFoundNothingToPlay() {
        open();

        VideoElement video = $(VideoElement.class).id("video-player");
        List<WebElement> sources = video.findElements(By.tagName("source"));
        Assertions.assertEquals(2, sources.size(),
                "Both sources should be rendered");
        Assertions.assertEquals("video/webm",
                sources.get(0).getAttribute("type"));
        Assertions.assertEquals("video/mp4",
                sources.get(1).getAttribute("type"));

        // NETWORK_NO_SOURCE, the state a media element ends in when none of its
        // sources can be played
        waitUntil(driver -> ((Number) executeScript(
                "return arguments[0].networkState", video)).intValue() == 3);
    }

    @BrowserTest
    public void videoSetMuted_mutesThePlayer() {
        open();

        VideoElement video = $(VideoElement.class).id("video-player");
        Assertions.assertEquals(Boolean.TRUE,
                executeScript("return arguments[0].muted", video),
                "The video should be muted, not only have the muted attribute");
    }

    @BrowserTest
    public void videoPoster_isServedByTheDownloadHandler() throws IOException {
        open();

        VideoElement video = $(VideoElement.class).id("video-player");
        String poster = video.getAttribute("poster");
        assertNotNull(poster, "The video should have a poster attribute");

        try (InputStream stream = download(poster)) {
            Assertions.assertEquals(POSTER_PAYLOAD,
                    IOUtils.toString(stream, StandardCharsets.UTF_8));
        }
    }

    @BrowserTest
    public void audioPlayBoundToClick_pauseAndSeekFromServer_driveThePlayer() {
        open();
        AudioElement audio = $(AudioElement.class).id("playback-audio");
        waitForText("audio-state", "PAUSED");

        // click(x, y) is a real click, unlike click(), which the browser does
        // not take as an interaction that may start a player with sound
        $("button").id("play-audio").click(5, 5);
        waitForText("audio-state", "PLAYING");
        assertTrue(audio.isPlaying());

        $("button").id("pause-audio").click();
        waitForText("audio-state", "PAUSED");
        Assertions.assertFalse(audio.isPlaying());

        // the browser considers a paused player at the end ended, and the
        // server learns it from the seeked event
        $("button").id("seek-audio-past-end").click();
        waitForText("audio-state", "ENDED");
        Assertions.assertFalse(audio.isPlaying());

        // moving away from the end makes it a paused player again
        $("button").id("seek-audio-to-end").click();
        waitForText("audio-state", "PAUSED");
        double position = audio.getPropertyDouble("currentTime");
        Assertions.assertTrue(position > 2.5 && position < 3, "" + position);
        $("button").id("play-audio").click(5, 5);
        waitForText("audio-state", "ENDED");
        Assertions.assertEquals("", $("span").id("audio-error").getText(),
                "No play request from a click should have been refused");
        checkLogsForErrors(MediaComponentsIT::isMissingVideoSource);
    }

    @BrowserTest
    public void audioStartedInTheBrowser_isReportedToTheServer() {
        open();
        AudioElement audio = $(AudioElement.class).id("playback-audio");
        waitForText("audio-state", "PAUSED");
        // any real click lets the page play sound, as a click on the
        // browser's own play button would
        $("button").id("pause-audio").click(5, 5);

        audio.play();
        waitForText("audio-state", "PLAYING");

        audio.pause();
        waitForText("audio-state", "PAUSED");
        checkLogsForErrors(MediaComponentsIT::isMissingVideoSource);
    }

    @BrowserTest
    public void playInterruptedByPause_isNotReportedAsAnError() {
        open();
        waitForText("audio-state", "PAUSED");
        // a real click first, so that the page may play sound from then on
        $("button").id("pause-audio").click(5, 5);

        // pausing before the play request has settled makes the browser
        // reject it with an AbortError; load() makes the player wait for data
        // again, as otherwise the request settles before the pause
        executeScript("""
                const [button, audio] = arguments;
                const play = audio.play;
                audio.play = function () {
                    const request = play.call(this);
                    request.catch(e => window.playRejection = e.name);
                    // a promise of its own, which stays unhandled unless the
                    // player code handles the rejection
                    return request.then(value => value);
                };
                audio.load();
                button.click();
                audio.pause();
                """, $("button").id("play-audio"),
                $(AudioElement.class).id("playback-audio"));
        // a round trip after the rejection has been sent to the server
        $("button").id("pause-audio").click();

        waitForText("audio-state", "PAUSED");
        Assertions.assertEquals("AbortError",
                executeScript("return window.playRejection"),
                "The browser should have interrupted the play request");
        Assertions.assertEquals("", $("span").id("audio-error").getText(),
                "An interrupted play request should not be an error");
        checkLogsForErrors(MediaComponentsIT::isMissingVideoSource);
    }

    @BrowserTest
    public void serverPlay_refusedBeforeAnyInteraction_startsAfterOne() {
        open();
        AudioElement audio = $(AudioElement.class).id("playback-audio");
        // the view starts a player before any interaction, which the
        // browser's default autoplay policy refuses: the test browser is not
        // started with a policy that allows sound without a gesture
        waitForText("autoplay-error", "NOT_ALLOWED");
        waitForText("audio-state", "PAUSED");

        // once the visitor has interacted with the page, Chrome lets the
        // server start the sound too
        $("button").id("pause-audio").click(5, 5);
        $("button").id("server-play-audio").click();
        waitForText("audio-state", "PLAYING");
        assertTrue(audio.isPlaying());
        Assertions.assertEquals("",
                $("span").id("server-play-error").getText());
        checkLogsForErrors(MediaComponentsIT::isMissingVideoSource);
    }

    @BrowserTest
    public void serverPlayInterruptedByPause_isNotReportedAsAnError() {
        open();
        waitForText("audio-state", "PAUSED");
        executeScript("""
                const audio = arguments[0];
                const play = audio.play;
                audio.play = function () {
                    const request = play.call(this);
                    request.catch(e => window.playRejection = e.name);
                    // a promise of its own, which stays unhandled unless the
                    // player code handles the rejection
                    return request.then(value => value);
                };
                """, $(AudioElement.class).id("playback-audio"));

        $("button").id("server-play-interrupted").click(5, 5);
        // a round trip after the rejection has been sent to the server
        $("button").id("pause-audio").click();

        waitForText("audio-state", "PAUSED");
        Assertions.assertEquals("AbortError",
                executeScript("return window.playRejection"),
                "The browser should have interrupted the play request");
        Assertions.assertEquals("", $("span").id("server-play-error").getText(),
                "An interrupted play request should not be an error");
        checkLogsForErrors(MediaComponentsIT::isMissingVideoSource);
    }

    @BrowserTest
    public void playFromBoundToClick_startsAtThePosition() {
        open();
        AudioElement audio = $(AudioElement.class).id("playback-audio");
        waitForText("audio-state", "PAUSED");

        $("button").id("play-audio-from-two-seconds").click(5, 5);
        waitForText("audio-state", "PLAYING");
        double position = audio.getPropertyDouble("currentTime");
        assertTrue(position >= 2, "Started at " + position);
        checkLogsForErrors(MediaComponentsIT::isMissingVideoSource);
    }

    @BrowserTest
    public void load_stopsThePlayerAndRewindsIt() {
        open();
        AudioElement audio = $(AudioElement.class).id("playback-audio");
        waitForText("audio-state", "PAUSED");
        $("button").id("play-audio-from-two-seconds").click(5, 5);
        waitForText("audio-state", "PLAYING");

        $("button").id("reload-audio").click();
        waitForText("audio-state", "PAUSED");
        Assertions.assertEquals(0, audio.getPropertyDouble("currentTime"));
        checkLogsForErrors(MediaComponentsIT::isMissingVideoSource);
    }

    // The view's video has sources that do not exist, on purpose
    private static boolean isMissingVideoSource(String message) {
        return message.contains("there-is-no-such-file");
    }

    @BrowserTest
    public void timeAndDurationSignals_followThePlayer() {
        open();
        AudioElement audio = $(AudioElement.class).id("playback-audio");
        waitForText("audio-duration",
                String.valueOf(SAMPLE_COUNT * 1000L / SAMPLE_RATE));

        // the position is sent while playing, once per second by default
        $("button").id("play-audio").click(5, 5);
        waitForMillis("audio-time", "at least 900", millis -> millis >= 900);
        checkLogsForErrors(MediaComponentsIT::isMissingVideoSource);

        // pausing ends with the position at the pause
        $("button").id("pause-audio").click();
        waitForText("audio-state", "PAUSED");
        long position = Math
                .round(audio.getPropertyDouble("currentTime") * 1000);
        waitForMillis("audio-time", position + " ms",
                millis -> Math.abs(millis - position) <= 1);
        checkLogsForErrors(MediaComponentsIT::isMissingVideoSource);
    }

    @BrowserTest
    public void mutedAndVolumeSignals_followTheServerAndTheVisitor() {
        open();
        AudioElement audio = $(AudioElement.class).id("playback-audio");
        waitForText("audio-volume", "1.0");
        waitForText("audio-muted", "false");

        $("button").id("half-volume").click();
        waitForText("audio-volume", "0.5");
        Assertions.assertEquals(0.5, audio.getPropertyDouble("volume"));
        checkLogsForErrors(MediaComponentsIT::isMissingVideoSource);

        // as the visitor would through the browser's controls
        executeScript("arguments[0].muted = true; arguments[0].volume = 0.25;",
                audio);
        waitForText("audio-muted", "true");
        waitForText("audio-volume", "0.25");
        checkLogsForErrors(MediaComponentsIT::isMissingVideoSource);

        // the server knows of the visitor's change, so it can undo it
        $("button").id("unmute-audio").click();
        waitForText("audio-muted", "false");
        Assertions.assertFalse(audio.getPropertyBoolean("muted"));
        checkLogsForErrors(MediaComponentsIT::isMissingVideoSource);
    }

    private void waitForMillis(String id, String expected,
            LongPredicate condition) {
        try {
            waitUntil(driver -> {
                String text = $("span").id(id).getText();
                return text.matches("\\d+")
                        && condition.test(Long.parseLong(text));
            });
        } catch (TimeoutException e) {
            Assertions.fail("Expected " + expected + " in #" + id + " but was '"
                    + $("span").id(id).getText() + "'", e);
        }
    }

    private void waitForText(String id, String expected) {
        try {
            waitUntil(driver -> expected.equals($("span").id(id).getText()));
        } catch (TimeoutException e) {
            Assertions.fail("Expected '" + expected + "' in #" + id
                    + " but was '" + $("span").id(id).getText() + "'", e);
        }
    }
}
