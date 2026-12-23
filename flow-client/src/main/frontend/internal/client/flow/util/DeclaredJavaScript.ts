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

import { hasOwnJsProperty } from '../../WidgetUtil';

/**
 * Access to what the generated bundle registers for the JavaScript that
 * `@JsDefinition` interfaces declare: a function per method that runs its
 * JavaScript when called, a function per method that declares a snippet, and,
 * outside production, what a developer wrote for each of them.
 */

type DeclaredFunction = (this: unknown, ...args: unknown[]) => unknown;

type DeclaredJavaScript = {
  jsDefinitions?: Record<string, DeclaredFunction>;
  jsDefinitionsWithExecutionContext?: Record<string, DeclaredFunction>;
  jsSnippets?: Record<string, DeclaredFunction>;
  jsDefinitionNames?: Record<string, string>;
};

/**
 * Reads an entry of a registry by the identifier the server sent, only when
 * the registry has it as its own property, so that an identifier such as
 * `constructor` or `__proto__` does not resolve to something inherited.
 */
function getOwnEntry<T>(registry: Record<string, T> | undefined, functionId: string): T | undefined {
  return registry !== undefined && hasOwnJsProperty(registry, functionId) ? registry[functionId] : undefined;
}

function getDeclaredJavaScript(): DeclaredJavaScript {
  return (window as unknown as { Vaadin?: { Flow?: DeclaredJavaScript } }).Vaadin?.Flow ?? {};
}

/**
 * Looks up the function that the build generated for a method that runs its
 * JavaScript when called.
 */
export function findDeclaredFunction(functionId: string): DeclaredFunction | undefined {
  return getOwnEntry(getDeclaredJavaScript().jsDefinitions, functionId);
}

/**
 * Looks up the function that the build generated for a method that runs its
 * JavaScript when called and gets the execution context, which it takes as
 * its first parameter. The build registers such a function apart from the
 * others, so where it is found is what decides that it gets the context, not
 * anything in the message that calls it.
 */
export function findDeclaredFunctionWithExecutionContext(functionId: string): DeclaredFunction | undefined {
  return getOwnEntry(getDeclaredJavaScript().jsDefinitionsWithExecutionContext, functionId);
}

/**
 * Looks up the function that the build generated for a method that declares a
 * snippet, which takes the captures and returns the value of the snippet.
 */
export function findDeclaredSnippet(functionId: string): DeclaredFunction | undefined {
  return getOwnEntry(getDeclaredJavaScript().jsSnippets, functionId);
}

/**
 * What to call a function in a message: what a developer wrote, which a
 * development bundle registers next to the function itself, and the identifier
 * of the function when it does not, as in production.
 */
export function getNameOf(functionId: string): string {
  return getOwnEntry(getDeclaredJavaScript().jsDefinitionNames, functionId) ?? functionId;
}

/**
 * The message for a function that the bundle does not have.
 */
export function describeMissingFunction(functionId: string): string {
  return `No JavaScript in the bundle for ${getNameOf(functionId)}. The build collects the JavaScript of @JsDefinition interfaces, @EventData values and @DomEvent filters, but did not collect this one.`;
}

/**
 * The functions compiled from the source that the server sends for a snippet
 * whose function the bundle lacks, by that source, so that each is compiled
 * once.
 */
const compiledSnippets = new Map<string, DeclaredFunction | string>();

function compileSnippet(source: string): DeclaredFunction | string {
  let compiled = compiledSnippets.get(source);
  if (compiled === undefined) {
    try {
      // In strict mode, as the module of the bundle runs it
      // eslint-disable-next-line @typescript-eslint/no-implied-eval -- a @JsDefinition snippet that the bundle lacks, sent as a string like JsFunction.of
      compiled = new Function(`'use strict'; return ${source};`)() as DeclaredFunction;
    } catch (exception) {
      compiled = `Could not compile the JavaScript of a snippet that the bundle does not have: ${String(exception)}. The JavaScript was:\n${source}`;
    }
    compiledSnippets.set(source, compiled);
  }
  return compiled;
}

/**
 * Compiles the function that the bundle would register for a snippet, from the
 * source the server sends when the bundle lacks it. The server sends it only
 * when the Content Security Policy mode lets the browser compile a string. The
 * function takes the captures and returns the value of the snippet, as one
 * that {@link findDeclaredSnippet} finds does.
 *
 * A source that does not compile, such as one with a syntax error or one that
 * a policy of the page refuses, gives a function whose value throws when it is
 * called. So it fails where the snippet runs, rather than in the decoding of
 * everything else. A caller that must not throw, such as the handler of a DOM
 * event, checks {@link findSnippetSourceError} first.
 */
export function compileSnippetSource(source: string): DeclaredFunction {
  const compiled = compileSnippet(source);
  if (typeof compiled === 'string') {
    return () => () => {
      throw new Error(compiled);
    };
  }
  return compiled;
}

/**
 * Tells why the given snippet source does not compile, see
 * {@link compileSnippetSource}.
 *
 * @returns the message that names the source, or undefined if it compiles
 */
export function findSnippetSourceError(source: string): string | undefined {
  const compiled = compileSnippet(source);
  return typeof compiled === 'string' ? compiled : undefined;
}
