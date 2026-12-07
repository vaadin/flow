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
package com.vaadin.flow.server.frontend;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JsDynamicImportsTest {

    @ParameterizedTest
    @ValueSource(strings = { "return import('./a.js');",
            "return import(\"./a.js\");", "return import(`./a.js`);",
            "return import ( /* lazy */ './a.js' // why\n );",
            "return import('./a.js', { with: { type: 'json' } });",
            "return x / 2 + import('./a.js');",
            "const s = `${import('./a.js')}`;",
            "const s = `${ { a: 1 }.a }`; import('./a.js');",
            "return /'/.test(s) && import('./a.js');",
            "return typeof /\"/ && import('./a.js');",
            // Found once, not again for the import around it
            "return import(`${await import('./a.js')}`);" })
    void literalModule_found(String code) {
        List<JsDynamicImports.Specifier> found = JsDynamicImports.find(code);

        assertEquals(1, found.size(), code);
        JsDynamicImports.Specifier specifier = found.get(0);
        assertEquals("./a.js", specifier.path());
        // What the build replaces is the literal, quotes included
        assertEquals("./a.js",
                code.substring(specifier.start() + 1, specifier.end() - 1));
    }

    @ParameterizedTest
    @ValueSource(strings = { "return import(name);",
            "return import(`./${name}.js`);", "return import('./a' + b);",
            "return loader.import('./a.js');",
            "return loader?.import('./a.js');", "return reimport('./a.js');",
            "// import('./a.js')", "/* import('./a.js') */",
            "return \"import('./a.js')\";", "return 'import(\\'./a.js\\')';",
            "return `import('./a.js')`;", "return /import('.\\/a.js')/;",
            "import './a.js';", "return import.meta.url;" })
    void noLiteralModule_notFound(String code) {
        assertEquals(List.of(), JsDynamicImports.find(code), code);
    }

    @Test
    void severalImports_foundInOrderWithEscapesRead() {
        List<JsDynamicImports.Specifier> found = JsDynamicImports
                .find("import('./a.js'); import(\"./it\\\"s.js\");");

        assertEquals(List.of("./a.js", "./it\"s.js"),
                found.stream().map(JsDynamicImports.Specifier::path).toList());
    }
}
