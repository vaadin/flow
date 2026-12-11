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
package com.vaadin.flow.js.internal;

import java.io.Serializable;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Checks the names that declared JavaScript introduces into a generated
 * function, such as the parameters a snippet is called with and the names
 * imported from a module.
 * <p>
 * For internal use only. May be renamed or removed in any release.
 * 
 * @since 25.4
 */
public final class JsIdentifiers implements Serializable {

    /**
     * What a JavaScript identifier is made of. Unicode escapes, which an
     * identifier may also contain, are left out: nothing written in Java needs
     * them.
     */
    private static final Pattern IDENTIFIER = Pattern.compile(
            "[\\p{L}\\p{Nl}_$][\\p{L}\\p{Nl}\\p{Mn}\\p{Mc}\\p{Nd}\\p{Pc}$]*");

    /**
     * What a captured argument is named in the generated function, which a
     * parameter of the inner function would hide.
     */
    private static final Pattern CAPTURE_NAME = Pattern.compile("\\$\\d+");

    /**
     * The words that can not name a parameter of a function in a module, which
     * is what the generated file is, as it runs in strict mode.
     */
    private static final Set<String> RESERVED_WORDS = Set.of("arguments",
            "await", "break", "case", "catch", "class", "const", "continue",
            "debugger", "default", "delete", "do", "else", "enum", "eval",
            "export", "extends", "false", "finally", "for", "function", "if",
            "implements", "import", "in", "instanceof", "interface", "let",
            "new", "null", "package", "private", "protected", "public",
            "return", "static", "super", "switch", "this", "throw", "true",
            "try", "typeof", "var", "void", "while", "with", "yield");

    private JsIdentifiers() {
        // Only static helpers
    }

    /**
     * Checks whether the given name can name a parameter of a generated
     * function: it is a JavaScript identifier that is not a reserved word and
     * not one of <code>$0</code>, <code>$1</code>, &hellip;, which name the
     * arguments of the call.
     *
     * @param name
     *            the name to check, not <code>null</code>
     * @return <code>true</code> if the name can name a parameter,
     *         <code>false</code> otherwise
     */
    public static boolean isParameterName(String name) {
        return IDENTIFIER.matcher(name).matches()
                && !RESERVED_WORDS.contains(name)
                && !CAPTURE_NAME.matcher(name).matches();
    }
}
