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

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ContentSecurityPolicyTest {

    @Test
    void toHeaderValue_directivesInFirstSetOrder() {
        ContentSecurityPolicy policy = new ContentSecurityPolicy()
                .setDirective("Default-Src", "'self'")
                .setDirective("img-src", "'self'")
                .setDirective("upgrade-insecure-requests")
                .addSources("IMG-SRC", "data:", "'self'")
                .setDirective("default-src", "'none'")
                .addSources("frame-src", "https://maps.example.com")
                .removeDirective("upgrade-insecure-requests");

        assertEquals(
                "default-src 'none'; img-src 'self' data:; frame-src https://maps.example.com",
                policy.toHeaderValue());
        assertEquals(List.of("'self'", "data:"), policy.getSources("img-src"));
        assertEquals(List.of(), policy.getSources("script-src"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            // The browser falls back to default-src
            "default-src 'self'; style-src 'self' | frame-src | frame-src 'self' https://x.example.com",
            // ... after child-src
            "default-src 'self'; child-src blob: | frame-src | frame-src blob: https://x.example.com",
            "default-src 'self'; script-src 'nonce-n' 'strict-dynamic' | worker-src | worker-src 'nonce-n' 'strict-dynamic' https://x.example.com",
            "default-src 'self' 'unsafe-eval'; script-src 'nonce-n' | script-src-elem | script-src-elem 'nonce-n' https://x.example.com",
            "default-src 'self'; style-src 'self' 'unsafe-inline' | style-src-attr | style-src-attr 'self' 'unsafe-inline' https://x.example.com",
            // 'none' only allows nothing, which the added source widens
            "default-src 'NONE' | media-src | media-src https://x.example.com",
            // The first fallback that is set wins, even when it is 'none'
            "default-src 'self'; child-src 'none' | frame-src | frame-src https://x.example.com",
            // Nothing to fall back to
            "style-src 'self' | img-src | img-src https://x.example.com",
            // Not a fetch directive, so it does not fall back to default-src
            "default-src 'self' | form-action | form-action https://x.example.com" })
    void addSources_directiveNotSet_startsWithSourcesItFallsBackTo(
            String policy, String directive, String expected) {
        ContentSecurityPolicy csp = new ContentSecurityPolicy();
        for (String part : policy.split("; ")) {
            String[] tokens = part.split(" ");
            csp.setDirective(tokens[0],
                    Arrays.copyOfRange(tokens, 1, tokens.length));
        }

        csp.addSources(directive, "https://x.example.com");

        assertEquals(policy + "; " + expected, csp.toHeaderValue());
    }

    @Test
    void addSources_directiveNotSet_laterFallbackChangeNotCopied() {
        ContentSecurityPolicy policy = new ContentSecurityPolicy()
                .setDirective("default-src", "'self'")
                .addSources("media-src", "https://x.example.com")
                .addSources("default-src", "https://y.example.com");

        assertEquals(List.of("'self'", "https://x.example.com"),
                policy.getSources("media-src"));
    }

    @Test
    void toHeaderValue_directiveWithoutSources_writtenAsName() {
        assertEquals("upgrade-insecure-requests; base-uri 'self'",
                new ContentSecurityPolicy()
                        .setDirective("upgrade-insecure-requests")
                        .setDirective("base-uri", "'self'").toHeaderValue());
    }

    @Test
    void toString_headerValueInClassName() {
        assertEquals("ContentSecurityPolicy[base-uri 'self']",
                new ContentSecurityPolicy().setDirective("base-uri", "'self'")
                        .toString());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '"', nullValues = "NULL", value = {
            "NULL | is null", "\"\" | is empty",
            "'self' data: | contains whitespace",
            "'self'; | contains whitespace", "a,b | contains whitespace" })
    void addSources_invalidSource_throwsAndLeavesPolicyUnchanged(String source,
            String problem) {
        ContentSecurityPolicy policy = new ContentSecurityPolicy();
        Class<? extends RuntimeException> expected = source == null
                ? NullPointerException.class
                : IllegalArgumentException.class;
        RuntimeException exception = assertThrows(expected,
                () -> policy.addSources("img-src", "'self'", source));
        assertTrue(exception.getMessage().startsWith(
                "Source at index 1 of Content Security Policy directive 'img-src' "
                        + problem),
                exception.getMessage());
        assertEquals("", policy.toHeaderValue());
    }

    @Test
    void setDirective_invalidName_throws() {
        ContentSecurityPolicy policy = new ContentSecurityPolicy();
        assertThrows(IllegalArgumentException.class,
                () -> policy.setDirective("img-src; a"));
    }
}
