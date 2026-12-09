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

import { Console } from '../../Console';
import { hasOwnJsProperty } from '../../WidgetUtil';

/**
 * Access to what the generated bundle registers for the JavaScript that
 * `@JsDefinition` interfaces declare: a function per method that runs its
 * JavaScript when called, a function per method that declares a snippet, the
 * modules that the functions import with what loads them, and, outside
 * production, what a developer wrote for each of them.
 */

type DeclaredFunction = (this: unknown, ...args: unknown[]) => unknown;

/**
 * What loads the modules of a function: a loader per module, by the path the
 * module is registered under.
 */
type ModuleLoaders = Record<string, () => Promise<unknown>>;

type DeclaredJavaScript = {
  jsDefinitions?: Record<string, DeclaredFunction>;
  jsDefinitionsWithExecutionContext?: Record<string, DeclaredFunction>;
  jsSnippets?: Record<string, DeclaredFunction>;
  jsDefinitionNames?: Record<string, string>;
  jsDefinitionModules?: Record<string, unknown>;
  jsDefinitionModuleLoaders?: Record<string, ModuleLoaders>;
};

// What is loading, by the path of the module, so that the calls of several
// messages that need the same module wait for one load
const loadingModules = new Map<string, Promise<void>>();

// The paths of the modules that failed to load. They are not loaded again, so
// that a module that can not load, for instance after the application was
// deployed again, does not hold every message that calls it until the page is
// reloaded.
const failedModules = new Set<string>();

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
 * Starts loading the modules that the function with the given identifier
 * imports and that are not loaded yet, and registers each one where the
 * function takes it from when it has loaded. A module that fails to load is
 * logged and not loaded again until the page is reloaded.
 *
 * @param functionId - the identifier of the function
 * @returns what completes when a module that this starts or that is already
 *          loading has loaded or failed, one per module; empty when the
 *          function imports nothing or every module it imports is loaded or
 *          has failed to load
 */
export function loadModulesOf(functionId: string): Array<Promise<void>> {
  const declared = getDeclaredJavaScript();
  const loaders = getOwnEntry(declared.jsDefinitionModuleLoaders, functionId);
  if (loaders === undefined) {
    return [];
  }
  declared.jsDefinitionModules ??= {};
  const modules = declared.jsDefinitionModules;
  const loading: Array<Promise<void>> = [];
  for (const path of Object.keys(loaders)) {
    if (hasOwnJsProperty(modules, path) || failedModules.has(path)) {
      continue;
    }
    let load = loadingModules.get(path);
    if (load === undefined) {
      load = loaders[path]().then(
        (module) => {
          modules[path] = module;
          loadingModules.delete(path);
        },
        (error: unknown) => {
          Console.error(`Could not load ${path} for ${getNameOf(functionId)}: ${error}`);
          failedModules.add(path);
          loadingModules.delete(path);
        }
      );
      loadingModules.set(path, load);
    }
    loading.push(load);
  }
  return loading;
}

/**
 * Finds a module that the function with the given identifier imports and that
 * is not loaded, which the function would read as `undefined`.
 *
 * @param functionId - the identifier of the function
 * @returns the path of the module, or `undefined` when every module the
 *          function imports is loaded
 */
export function findMissingModule(functionId: string): string | undefined {
  const declared = getDeclaredJavaScript();
  const loaders = getOwnEntry(declared.jsDefinitionModuleLoaders, functionId);
  if (loaders === undefined) {
    return undefined;
  }
  return Object.keys(loaders).find(
    (path) => declared.jsDefinitionModules === undefined || !hasOwnJsProperty(declared.jsDefinitionModules, path)
  );
}
