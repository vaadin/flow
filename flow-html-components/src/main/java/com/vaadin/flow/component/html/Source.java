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

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.vaadin.flow.component.HtmlComponent;
import com.vaadin.flow.component.Tag;
import com.vaadin.flow.server.StreamResourceRegistry;
import com.vaadin.flow.server.streams.DownloadDisposition;
import com.vaadin.flow.server.streams.DownloadHandler;

/**
 * Component representing a <code>&lt;source&gt;</code> element — one of the
 * alternative files a {@link Video} or an {@link Audio} can play.
 * <p>
 * A media component lists the same recording in several formats, each as a
 * source of its own, and the browser plays the first one it can decode. The
 * {@link #setType(String) type} tells it which that is without downloading
 * anything, so give it whenever you know the format.
 * <p>
 * Sources are usually created through {@link Media#addSource(String, String)}
 * rather than directly.
 *
 * @see <a href=
 *      "https://developer.mozilla.org/en-US/docs/Web/HTML/Reference/Elements/source">MDN:
 *      &lt;source&gt;</a>
 * @since 25.4
 */
@NullMarked
@Tag(Tag.SOURCE)
public class Source extends HtmlComponent {

    private static final String SRC_ATTRIBUTE = "src";
    private static final String TYPE_ATTRIBUTE = "type";

    /**
     * Creates a new source without a URL.
     */
    public Source() {
        super();
    }

    /**
     * Creates a new source for the media file at the given URL.
     *
     * @param src
     *            the URL of the media file
     * @param type
     *            the MIME type of the media file, such as
     *            <code>video/mp4</code>, or <code>null</code> when it is not
     *            known
     * @see #setSrc(String)
     * @see #setType(String)
     */
    public Source(String src, @Nullable String type) {
        setSrc(src);
        setType(type);
    }

    /**
     * Creates a new source for the media file that the given download handler
     * serves.
     * <p>
     * The content is served inline, so that the browser shows it: a file name
     * the handler gives with
     * {@link com.vaadin.flow.server.streams.DownloadEvent#fileName(String)}, as
     * the built-in handlers do, is sent with a
     * <code>Content-Disposition: inline</code> header. A handler that asks for
     * <code>attachment</code> itself keeps that choice.
     *
     * @param downloadHandler
     *            the download handler that serves the media file, not
     *            <code>null</code>
     * @param type
     *            the MIME type of the media file, such as
     *            <code>video/mp4</code>, or <code>null</code> when it is not
     *            known
     * @see #setSrc(DownloadHandler)
     * @see #setType(String)
     */
    public Source(DownloadHandler downloadHandler, @Nullable String type) {
        setSrc(downloadHandler);
        setType(type);
    }

    /**
     * Sets the URL of the media file.
     * <p>
     * A player that is already attached keeps playing its old source until
     * {@link Media#load()} is called, because the browser picks a source only
     * when the player is created or loaded.
     *
     * @param src
     *            the URL of the media file, or <code>null</code> to remove the
     *            URL
     */
    public void setSrc(@Nullable String src) {
        if (src == null) {
            getElement().removeAttribute(SRC_ATTRIBUTE);
        } else {
            getElement().setAttribute(SRC_ATTRIBUTE, src);
        }
    }

    /**
     * Sets the URL of the media file to the URL of the given
     * {@link DownloadHandler} callback.
     * <p>
     * The content is served inline, so that the browser shows it: a file name
     * the handler gives with
     * {@link com.vaadin.flow.server.streams.DownloadEvent#fileName(String)}, as
     * the built-in handlers do, is sent with a
     * <code>Content-Disposition: inline</code> header. A handler that asks for
     * <code>attachment</code> itself keeps that choice.
     * <p>
     * The handler is wrapped with {@link DownloadHandler#allowDisabled()} so
     * that the media file is still served when the media component, or one of
     * its ancestors, is disabled. The browser fetches it as part of rendering
     * rather than as a user action, so blocking the request on the disabled
     * state would leave the player empty.
     * <p>
     * A player that is already attached keeps playing its old source until
     * {@link Media#load()} is called, because the browser picks a source only
     * when the player is created or loaded.
     *
     * @param downloadHandler
     *            the download handler that serves the media file, not
     *            <code>null</code>
     * @see #setSrc(String)
     */
    public void setSrc(DownloadHandler downloadHandler) {
        getElement().setAttribute(SRC_ATTRIBUTE,
                new StreamResourceRegistry.ElementStreamResource(
                        downloadHandler.allowDisabled(), getElement(),
                        DownloadDisposition.INLINE));
    }

    /**
     * Gets the URL of the media file.
     *
     * @return the URL of the media file, or <code>null</code> if none has been
     *         set
     * @see #setSrc(String)
     */
    public @Nullable String getSrc() {
        return getElement().getAttribute(SRC_ATTRIBUTE);
    }

    /**
     * Sets the MIME type of the media file, such as <code>video/mp4</code> or
     * <code>audio/mpeg</code>. A codec parameter may be included, as in
     * <code>video/webm; codecs="vp9, opus"</code>.
     * <p>
     * The browser skips a source whose type it cannot play without requesting
     * the file, so a type that is set saves a download on every browser that
     * plays one of the other sources.
     *
     * @param type
     *            the MIME type of the media file, or <code>null</code> to
     *            remove the type
     */
    public void setType(@Nullable String type) {
        if (type == null) {
            getElement().removeAttribute(TYPE_ATTRIBUTE);
        } else {
            getElement().setAttribute(TYPE_ATTRIBUTE, type);
        }
    }

    /**
     * Gets the MIME type of the media file.
     *
     * @return the MIME type, or <code>null</code> if none has been set
     * @see #setType(String)
     */
    public @Nullable String getType() {
        return getElement().getAttribute(TYPE_ATTRIBUTE);
    }
}
