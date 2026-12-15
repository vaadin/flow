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
package com.vaadin.flow.server;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.vaadin.flow.internal.ToStringBuilder;

/**
 * A mutable Content Security Policy, i.e. a set of directives and the sources
 * of each directive, that is serialized as the value of a
 * {@code Content-Security-Policy} or
 * {@code Content-Security-Policy-Report-Only} HTTP header.
 * <p>
 * Directive names are case-insensitive and kept in lower case. Directives are
 * written to the header in the order they were first set. Sources are written
 * as given, so keywords need their quotes, for example {@code "'self'"} or
 * {@code "'none'"}.
 * <p>
 * In the {@link ContentSecurityPolicyMode#STRICT} and
 * {@link ContentSecurityPolicyMode#WARN} modes, Vaadin creates the policy for
 * each index HTML response and exposes it through
 * {@link com.vaadin.flow.server.communication.IndexHtmlResponse#getContentSecurityPolicy()},
 * so that an
 * {@link com.vaadin.flow.server.communication.IndexHtmlRequestListener} can
 * adjust it before the header is sent. In that policy, {@code script-src} holds
 * the nonce of the response and should be left unchanged, see
 * {@link com.vaadin.flow.server.communication.IndexHtmlResponse#getContentSecurityPolicy()}.
 * <p>
 * Vaadin creates no policy when an integration with a security framework, such
 * as the one for Spring Security in vaadin-spring, sends the policy itself. The
 * policy is then adjusted in the security framework.
 *
 * @since 25.4
 */
public class ContentSecurityPolicy implements Serializable {

    private static final Pattern DIRECTIVE_NAME = Pattern.compile("[a-z0-9-]+");
    private static final Pattern INVALID_SOURCE = Pattern.compile("[\\s;,]");

    private static final String NONE = "'none'";
    private static final String DEFAULT_SRC = "default-src";
    private static final String SCRIPT_SRC = "script-src";
    private static final String STYLE_SRC = "style-src";
    private static final String CHILD_SRC = "child-src";
    private static final String FRAME_SRC = "frame-src";

    // The directives a browser uses for a fetch directive that is not set, in
    // the order it tries them, from the directive fallback list of Content
    // Security Policy Level 3
    private static final Map<String, List<String>> FALLBACKS = Map.ofEntries(
            Map.entry("script-src-elem", List.of(SCRIPT_SRC, DEFAULT_SRC)),
            Map.entry("script-src-attr", List.of(SCRIPT_SRC, DEFAULT_SRC)),
            Map.entry("style-src-elem", List.of(STYLE_SRC, DEFAULT_SRC)),
            Map.entry("style-src-attr", List.of(STYLE_SRC, DEFAULT_SRC)),
            Map.entry("worker-src",
                    List.of(CHILD_SRC, SCRIPT_SRC, DEFAULT_SRC)),
            Map.entry("fenced-frame-src",
                    List.of(FRAME_SRC, CHILD_SRC, DEFAULT_SRC)),
            Map.entry(FRAME_SRC, List.of(CHILD_SRC, DEFAULT_SRC)),
            Map.entry(CHILD_SRC, List.of(DEFAULT_SRC)),
            Map.entry(SCRIPT_SRC, List.of(DEFAULT_SRC)),
            Map.entry(STYLE_SRC, List.of(DEFAULT_SRC)),
            Map.entry("connect-src", List.of(DEFAULT_SRC)),
            Map.entry("font-src", List.of(DEFAULT_SRC)),
            Map.entry("img-src", List.of(DEFAULT_SRC)),
            Map.entry("manifest-src", List.of(DEFAULT_SRC)),
            Map.entry("media-src", List.of(DEFAULT_SRC)),
            Map.entry("object-src", List.of(DEFAULT_SRC)));

    private final Map<String, List<String>> directives = new LinkedHashMap<>();

    /**
     * Sets the sources of a directive, replacing any sources it had before.
     * Passing no sources sets a directive without a value, such as
     * {@code upgrade-insecure-requests}.
     *
     * @param directive
     *            the directive name, e.g. {@code "img-src"}, not null
     * @param sources
     *            the sources, e.g. {@code "'self'"} or
     *            {@code "https://cdn.example.com"}, not null
     * @return this policy, for chaining
     * @throws IllegalArgumentException
     *             if the directive name or a source is not valid in a header
     */
    public ContentSecurityPolicy setDirective(String directive,
            String... sources) {
        String name = normalizeDirective(directive);
        validateSources(name, sources);
        List<String> list = new ArrayList<>();
        appendSources(list, sources);
        directives.put(name, list);
        return this;
    }

    /**
     * Adds sources to a directive, keeping the sources it already has. A source
     * the directive already has is not added again.
     * <p>
     * The directive is created if it is not set. A fetch directive that is not
     * set falls back to another directive in the browser, such as
     * {@code frame-src} to {@code child-src} and then to {@code default-src}.
     * The new directive then starts with the sources of the first of those
     * directives that is set, so that adding sources does not block what the
     * fallback allowed before. For example, with {@code default-src 'self'},
     * adding {@code https://maps.example.com} to {@code frame-src} gives
     * {@code frame-src 'self' https://maps.example.com}. {@code 'none'} is not
     * copied, since it must be the only source of a directive: with
     * {@code default-src 'none'}, the same call gives
     * {@code frame-src https://maps.example.com}. The sources are copied when
     * the directive is created, and later changes to the directive it falls
     * back to do not change it. When no fallback directive is set, or for a
     * directive that does not fall back, such as {@code form-action}, the
     * browser allows any source until the directive is set, and the new
     * directive allows only the added sources. A new {@code script-src-elem} or
     * {@code script-src-attr} copies {@code 'strict-dynamic'} from
     * {@code script-src} when it has it, and the browser then ignores host
     * sources added to it. Use {@link #setDirective(String, String...)} to set
     * only the given sources.
     *
     * @param directive
     *            the directive name, e.g. {@code "connect-src"}, not null
     * @param sources
     *            the sources to add, not null
     * @return this policy, for chaining
     * @throws IllegalArgumentException
     *             if the directive name or a source is not valid in a header
     */
    public ContentSecurityPolicy addSources(String directive,
            String... sources) {
        String name = normalizeDirective(directive);
        validateSources(name, sources);
        appendSources(
                directives.computeIfAbsent(name, this::collectFallbackSources),
                sources);
        return this;
    }

    /**
     * Removes a directive. Nothing happens if the directive is not set.
     *
     * @param directive
     *            the directive name, not null
     * @return this policy, for chaining
     */
    public ContentSecurityPolicy removeDirective(String directive) {
        directives.remove(normalizeDirective(directive));
        return this;
    }

    /**
     * Gets the sources of a directive.
     *
     * @param directive
     *            the directive name, not null
     * @return an unmodifiable list of the sources, empty if the directive is
     *         not set or has no value
     */
    public List<String> getSources(String directive) {
        List<String> sources = directives.get(normalizeDirective(directive));
        return sources == null ? List.of()
                : Collections.unmodifiableList(sources);
    }

    /**
     * Serializes the policy to the value of a {@code Content-Security-Policy}
     * header.
     *
     * @return the header value, empty if no directive is set
     */
    public String toHeaderValue() {
        return directives.entrySet().stream().map(entry -> {
            if (entry.getValue().isEmpty()) {
                return entry.getKey();
            }
            return entry.getKey() + " " + String.join(" ", entry.getValue());
        }).collect(Collectors.joining("; "));
    }

    @Override
    public String toString() {
        return ToStringBuilder.of(this).addValue(toHeaderValue()).toString();
    }

    private static String normalizeDirective(String directive) {
        Objects.requireNonNull(directive, "Directive must not be null");
        String name = directive.toLowerCase(Locale.ENGLISH);
        if (!DIRECTIVE_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException(
                    "Invalid Content Security Policy directive name '"
                            + directive + "'");
        }
        return name;
    }

    // Validates all sources before any is added, so that a rejected call
    // leaves the policy unchanged
    private static void validateSources(String directive, String[] sources) {
        Objects.requireNonNull(sources, () -> "Sources of directive '"
                + directive + "' must not be null");
        for (int i = 0; i < sources.length; i++) {
            String source = sources[i];
            String problem;
            if (source == null) {
                throw new NullPointerException(describeInvalidSource(directive,
                        sources, i, "is null"));
            } else if (source.isEmpty()) {
                problem = "is empty";
            } else if (INVALID_SOURCE.matcher(source).find()) {
                problem = "contains whitespace, ';' or ','";
            } else {
                continue;
            }
            throw new IllegalArgumentException(
                    describeInvalidSource(directive, sources, i, problem));
        }
    }

    private static String describeInvalidSource(String directive,
            String[] sources, int index, String problem) {
        return String.format(
                "Source at index %d of Content Security Policy directive '%s' %s: %s",
                index, directive, problem, Arrays.toString(sources));
    }

    // The sources a directive that is not set has in the browser. 'none' is
    // left out, since it must be the only source of a directive
    private List<String> collectFallbackSources(String directive) {
        for (String fallback : FALLBACKS.getOrDefault(directive, List.of())) {
            List<String> fallbackSources = directives.get(fallback);
            if (fallbackSources != null) {
                return fallbackSources.stream()
                        .filter(source -> !NONE.equalsIgnoreCase(source))
                        .collect(Collectors.toCollection(ArrayList::new));
            }
        }
        return new ArrayList<>();
    }

    private static void appendSources(List<String> target, String[] sources) {
        for (String source : sources) {
            if (!target.contains(source)) {
                target.add(source);
            }
        }
    }
}
