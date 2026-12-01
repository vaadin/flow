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

import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

import com.vaadin.flow.component.html.Audio;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Media;
import com.vaadin.flow.component.html.Media.Preload;
import com.vaadin.flow.component.html.NativeButton;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.html.Video;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.server.streams.DownloadHandler;
import com.vaadin.flow.server.streams.DownloadResponse;

@Route("media-components")
public class MediaComponentsView extends Div {

    static final int SAMPLE_RATE = 8000;
    // long enough to see the player playing and to pause it before it ends
    static final int SAMPLE_COUNT = SAMPLE_RATE * 3;

    static final String POSTER_PAYLOAD = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 16 16">\
            <rect width="16" height="16" fill="#1676f3"/></svg>""";

    public MediaComponentsView() {
        Audio audio = new Audio();
        audio.setId("audio-player");
        audio.setPreload(Preload.AUTO);
        audio.addSource(DownloadHandler.fromInputStream(event -> {
            byte[] wav = createSilentWav();
            return new DownloadResponse(new ByteArrayInputStream(wav),
                    "silence.wav", "audio/wav", wav.length);
        }), "audio/wav");

        // A data URL rather than the download handler, because the browser
        // only seeks in a file it can fetch any part of, and the download
        // handler does not serve ranges
        Audio playback = new Audio();
        playback.setId("playback-audio");
        playback.setPreload(Preload.AUTO);
        playback.addSource(
                "data:audio/wav;base64,"
                        + Base64.getEncoder().encodeToString(createSilentWav()),
                "audio/wav");

        Span audioState = new Span(
                playback.playbackStateSignal().map(Enum::name));
        audioState.setId("audio-state");
        Span audioError = new Span();
        audioError.setId("audio-error");
        NativeButton play = new NativeButton("Play");
        play.setId("play-audio");
        Media.onClick(play).play(playback,
                error -> audioError.setText(error.code().name()));
        NativeButton pause = new NativeButton("Pause",
                event -> playback.pause());
        pause.setId("pause-audio");
        NativeButton seekToEnd = new NativeButton("Seek to end",
                event -> playback.seek(Duration
                        .ofMillis(SAMPLE_COUNT * 1000L / SAMPLE_RATE - 200)));
        seekToEnd.setId("seek-audio-to-end");
        // past the end, which the browser clamps to the end
        NativeButton seekPastEnd = new NativeButton("Seek past end",
                event -> playback.seek(Duration.ofMinutes(1)));
        seekPastEnd.setId("seek-audio-past-end");

        // A player of its own, started as soon as the view opens, before the
        // visitor has interacted with the page, so the browser refuses to play
        // the sound. Disabled, since the refusal is reported also then.
        Audio autoplayed = new Audio();
        autoplayed.setId("autoplayed-audio");
        autoplayed.getElement().setEnabled(false);
        autoplayed.addSource(
                "data:audio/wav;base64,"
                        + Base64.getEncoder().encodeToString(createSilentWav()),
                "audio/wav");
        Span autoplayError = new Span();
        autoplayError.setId("autoplay-error");
        autoplayed.play(error -> autoplayError.setText(error.code().name()));

        Span serverPlayError = new Span();
        serverPlayError.setId("server-play-error");
        NativeButton serverPlay = new NativeButton("Play from the server",
                event -> playback.play(
                        error -> serverPlayError.setText(error.code().name())));
        serverPlay.setId("server-play-audio");
        // load() makes the player wait for data, so the pause interrupts the
        // play request before it settles
        NativeButton serverPlayInterrupted = new NativeButton(
                "Play and pause from the server", event -> {
                    playback.load();
                    playback.play(error -> serverPlayError
                            .setText(error.code().name()));
                    playback.pause();
                });
        serverPlayInterrupted.setId("server-play-interrupted");
        NativeButton playFromTwoSeconds = new NativeButton("Play from 0:02");
        playFromTwoSeconds.setId("play-audio-from-two-seconds");
        Media.onClick(playFromTwoSeconds).play(playback, Duration.ofSeconds(2),
                error -> audioError.setText(error.code().name()));
        NativeButton reload = new NativeButton("Reload",
                event -> playback.load());
        reload.setId("reload-audio");

        Span audioTime = new Span(playback.currentTimeSignal()
                .map(position -> position instanceof Media.Position.Known known
                        ? String.valueOf(known.position().toMillis())
                        : "unknown"));
        audioTime.setId("audio-time");
        Span audioDuration = new Span(playback.durationSignal()
                .map(length -> length instanceof Media.Length.Known known
                        ? String.valueOf(known.duration().toMillis())
                        : length.getClass().getSimpleName()));
        audioDuration.setId("audio-duration");
        Span audioMuted = new Span(playback.mutedSignal().map(String::valueOf));
        audioMuted.setId("audio-muted");
        Span audioVolume = new Span(
                playback.volumeSignal().map(String::valueOf));
        audioVolume.setId("audio-volume");
        NativeButton halfVolume = new NativeButton("Half volume",
                event -> playback.setVolume(0.5));
        halfVolume.setId("half-volume");
        NativeButton unmute = new NativeButton("Unmute",
                event -> playback.setMuted(false));
        unmute.setId("unmute-audio");

        // None of the sources can be played, so the browser has to end up
        // reporting that it found nothing to play
        Video video = new Video();
        video.setId("video-player");
        video.setMuted(true);
        video.setPreload(Preload.METADATA);
        video.setPoster(DownloadHandler.fromInputStream(event -> {
            byte[] bytes = POSTER_PAYLOAD.getBytes(StandardCharsets.UTF_8);
            return new DownloadResponse(new ByteArrayInputStream(bytes),
                    "poster.svg", "image/svg+xml", bytes.length);
        }));
        video.addSource("there-is-no-such-file.webm", "video/webm");
        video.addSource("there-is-no-such-file.mp4", "video/mp4");

        add(audio, playback, audioState, audioError, play, pause, seekToEnd,
                seekPastEnd, serverPlayError, serverPlay, serverPlayInterrupted,
                playFromTwoSeconds, reload, audioTime, audioDuration,
                audioMuted, audioVolume, halfVolume, unmute, autoplayed,
                autoplayError, video);
    }

    /**
     * Builds three seconds of silence as an 8-bit mono PCM WAVE file, so that
     * the view has a media file the browser really can decode without one being
     * committed to the repository.
     */
    private static byte[] createSilentWav() {
        int dataSize = SAMPLE_COUNT;
        ByteBuffer wav = ByteBuffer.allocate(44 + dataSize)
                .order(ByteOrder.LITTLE_ENDIAN);
        wav.put("RIFF".getBytes(StandardCharsets.US_ASCII));
        wav.putInt(36 + dataSize);
        wav.put("WAVE".getBytes(StandardCharsets.US_ASCII));
        wav.put("fmt ".getBytes(StandardCharsets.US_ASCII));
        wav.putInt(16); // size of the format chunk
        wav.putShort((short) 1); // uncompressed PCM
        wav.putShort((short) 1); // one channel
        wav.putInt(SAMPLE_RATE);
        wav.putInt(SAMPLE_RATE); // bytes per second
        wav.putShort((short) 1); // bytes per sample frame
        wav.putShort((short) 8); // bits per sample
        wav.put("data".getBytes(StandardCharsets.US_ASCII));
        wav.putInt(dataSize);
        for (int i = 0; i < dataSize; i++) {
            // the midpoint of the unsigned 8-bit range is silence
            wav.put((byte) 128);
        }
        return wav.array();
    }
}
