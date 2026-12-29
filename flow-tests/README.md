# Flow Tests

Integration and end-to-end test modules for the Vaadin Flow framework.

> **Restructuring in progress.** These modules are being consolidated into a
> smaller set organized by *setting* (which module) and *feature* (which
> package). See [MIGRATION.md](MIGRATION.md) for the full plan. Use the **target
> structure** below when adding new tests; the detailed list of the current
> modules follows further down.

## Where to add a new test

Most tests need only the **default configuration** (React, dev hotdeploy, root
context, default Lumo theme, npm, Spring Boot). Add those to **`test-default`**:

1. Add a `@Route` view under `com.vaadin.flow.test.<feature>` in `src/main`
   (e.g. `…test.routing`, `…test.dom`, `…test.components`, `…test.templates.lit`).
2. Add an IT in the same package in `src/test`, extending `AbstractDefaultIT`,
   annotated `@TestFor(TheView.class)`, with `@BrowserTest` methods (JUnit 6).

Pick a specialized module **only** if your test needs a specific *setting*. Each
specialized module pins one setting and holds only the tests that exercise it; its
package carries the setting as a prefix
(`com.vaadin.flow.test.<setting>.<feature>`), so e.g. `…test.routing` (default)
and `…test.vaadinrouter.routing` (legacy router) stay distinct.

A test has **exactly one home** — the first rule it matches below. If the same
behavior should *also* be checked under another setting (e.g. in production or
under the legacy router), that is a *permutation*: it is added by the specialized
module reusing `test-default`'s tests (`test-jar` / `pom-*.xml`), **not** by
copying the test. Never add the same test in two places.

### Which module? (first match wins)

1. Needs a non-Spring-Boot container? → plain `VaadinServlet` / custom servlet
   service: **test-plain-servlet**; Spring MVC without Boot: **test-plain-spring**;
   CDI: **vaadin-cdi-tests**.
2. Needs Spring Security? → **test-spring-security** (its url-mapping /
   context-path / method-security / route-path variants live here as profiles).
   Needs Spring Security together with the strict Content Security Policy
   (`contentSecurityPolicyOverride=strict`, production mode)? → **test-csp-strict-spring-security**.
3. Needs a specific theme setting? → custom application theme: **test-themes**;
   `@NoTheme`: **test-no-theme**; Tailwind: **test-tailwind**.
4. Needs a non-root / encoded context path (and not security)? → **test-contextpath**.
5. Needs the legacy client router? → **test-vaadin-router**.
6. Needs a custom/legacy frontend directory or a non-npm package manager? →
   **test-custom-frontend-directory** / **test-pnpm** / **test-bun**.
7. Is it about a setting-feature? → PWA: **test-pwa**; embedding: **test-embedding**;
   live reload: **test-livereload**; redeployment: **test-redeployment**; eager
   bootstrap: **test-eager-bootstrap**; strict Content Security Policy
   (`contentSecurityPolicyOverride=strict`, production mode): **test-csp-strict**; a string-based
   JavaScript API that throws with `contentSecurityPolicyOverride=strict` (`executeJs(String)`,
   `JsFunction.of`, `addJsInitializer(String)`, string filters and event
   data): **test-csp-off**.
8. Does it assert behavior that exists **only** in production / only with the dev
   bundle? → **test-production** / **test-dev-bundle**. (Otherwise these are *not*
   homes — a normal feature tested in prod is a permutation, see above.)
9. Otherwise → **test-default**, in the package for the feature.

### Target modules (pick by the setting your test needs)

| Module | Use when the test needs… |
|---|---|
| **test-default** | nothing special — the default configuration (most tests) |
| **test-plain-servlet** | a plain `VaadinServlet` / custom servlet service (no Spring Boot) |
| **test-production** | production mode (`productionMode=true`) |
| **test-dev-bundle** | the dev bundle instead of hotdeploy (`vaadin.frontend.hotdeploy=false`) |
| **test-vaadin-router** | the legacy client router (`reactEnable=false`) |
| **test-contextpath** | a non-root / encoded servlet context path |
| **test-eager-bootstrap** | eager server load (`eagerServerLoad=true`) |
| **test-custom-frontend-directory** | a custom / legacy `frontendDirectory` |
| **test-pnpm** / **test-bun** | the pnpm / bun package manager |
| **test-themes** | a custom application theme (reusable/parent themes, Aura, no-Polymer) |
| **test-no-theme** | theming suppressed (`@NoTheme`) |
| **test-tailwind** | the Tailwind CSS feature flag |
| **test-pwa** | a PWA (`@PWA`, offline, web push) |
| **test-csp-strict** | the strict Content Security Policy setting (`contentSecurityPolicyOverride=strict`, production mode) |
| **test-csp-strict-spring-security** | `contentSecurityPolicyOverride=strict` together with Spring Security: which `Content-Security-Policy` a response carries |
| **test-csp-off** | a string-based JavaScript API, which throws in the `contentSecurityPolicyOverride=strict` mode that every other module runs in (`contentSecurityPolicyOverride=off`) |
| **test-embedding** | Flow embedded as a web component |
| **test-plain-spring** | Spring without Boot (Spring MVC) |
| **test-spring-security** | Spring Security (auth, url-mapping, method / route-path checks) |
| **test-livereload** | live reload |
| **test-redeployment** | Spring DevTools restart |
| **vaadin-cdi-tests** | the CDI container (deploys to a real application server, so it runs only under a container profile) |

Some tests need irreducible special infrastructure and keep their own modules:
`servlet-containers` (non-Jetty containers), `test-multi-war`,
`test-commercial-banner`, the proxy-based fault-tolerance tests,
`test-npm-performance-regression`, and `test-devloop` (one multi-module Maven
reactor per shape of application, and the dev-loop daemon owns the application
process instead of a Maven plugin — see
[test-devloop/README.md](test-devloop/README.md)).

---

The sections below describe the **current** modules (being consolidated into the
target structure above).

## Always-Built Modules

These modules are built regardless of `-DskipTests`.

| Module | Description |
|--------|-------------|
| **test-resources** | Shared JAR providing static frontend and Java resources (JS modules, Flow bootstrap files, test component classes) reused across multiple test modules. Contains no runnable tests. |
| **test-common** | Shared JAR providing common base classes and utilities for UI integration tests, such as `AbstractDivView`, servlet helpers, and dependency-loading base views. |
| **test-util-junit6** | Shared JAR (`flow-test-util-junit6`) with `AbstractBrowserIT`, the JUnit 6 base class for ITs on the JUnit Platform: headless Chrome driver, server port and root URL, `open(path)`. The JUnit Platform counterpart of `flow-test-util`; internal to this repository and not deployed. |
| **test-lumo** | Test-only Lumo theme implementation (`AbstractTheme`) pulling in Vaadin Lumo npm packages and JS modules. Consumed by other test modules needing Lumo support. |
| **test-express-build** | Parent POM aggregating tests for Vaadin's "express build" feature (pre-built dev bundles and production bundles that skip full Vite/npm builds). Sub-modules cover dev bundle creation, production bundle validation, add-on scenarios, reusable themes, and embedding. |

## Shared Modules (`it-shared-modules` profile)

Built with `-DsharedModules` so they can be installed before running tests separately (e.g. in CI).

| Module | Description |
|--------|-------------|
| **test-root-context** | Main broad integration test WAR covering a large range of Flow features deployed at root context in NPM dev mode: UI components, routing, push, event handling, Lit and Polymer templates, error handling, serialization, and more. |
| **test-embedding** | Tests for embedding Flow applications as web components into non-Vaadin host pages. Sub-modules cover generic embedding, theme variants, production-mode embedding, application themes, and reusable themes. See [test-embedding/README.md](test-embedding/README.md). |
| **test-frontend** | Parent POM aggregating tests for the frontend build pipeline (Vite, npm, pnpm, optionally bun). Sub-modules test Vite basics, production builds, context paths, PWA support, embedded web component resync, and package-manager-specific builds. |
| **test-application-theme** | Tests for Flow's application theme system: reusable themes as a parent theme, live reload of application and component theme CSS changes via Vite, and theme inheritance scenarios. |
| **test-multi-war** | Tests deploying two separate Flow WAR applications simultaneously in the same server to verify they function independently, including views and embedded web components working side by side. |
| **vaadin-spring-tests** | Large aggregator of integration test modules covering Flow's Spring and Spring Boot integration: Spring Boot (plain, WAR, JAR, contextpath, reverse proxy), Spring MVC, Spring Security (access control, URL mapping, WebSocket, route access checkers), classpath scanning, and live reload performance. |

## Test Modules (`it-test-modules` profile)

Active when `-DskipTests` is **not** set (the default).

### Core Framework

| Module | Description |
|--------|-------------|
| **test-default** | Home for ITs that need only the default configuration (Spring Boot, React, dev hotdeploy, root context, npm), on JUnit 6. Holds the routing suite, the DOM suite (Element API, DOM events and filters, shadow root, visibility, `Page`), the components suite (HTML components, composites, drag and drop, dialogs and shortcuts, popovers, inert and enabled state, loading indicator, upload, download handlers and media) and the dev-mode ITs (dependency loading order, Vite communication, browser logging, dev-mode URL validation, exported JS functions, stream resources, Vite websocket logout handling) — see [test-default/README.md](test-default/README.md). |
| **test-csp-strict** | Production-mode Spring Boot application with `contentSecurityPolicyOverride=strict`, on JUnit 6: Vaadin sends the nonce-based `Content-Security-Policy`, the browser enforces it, and one view per scenario checks that ordinary Flow usage works without a policy violation. An IT for a scenario that does not work yet is disabled with the blocking issue — see [test-csp-strict/README.md](test-csp-strict/README.md). |
| **test-csp-strict-spring-security** | Production-mode Spring Boot application with `contentSecurityPolicyOverride=strict` and Spring Security, where Spring Security is configured with a `Content-Security-Policy` of its own, on JUnit 6 without a browser. Pins which policy each kind of response carries. A module of its own because the Spring Security modules do not run in production mode with `contentSecurityPolicyOverride=strict`, and adding Spring Security to **test-csp-strict** would change the conditions of every scenario there — see [test-csp-strict-spring-security/README.md](test-csp-strict-spring-security/README.md). |
| **test-csp-off** | Spring Boot application with `contentSecurityPolicyOverride=off`, on JUnit 6, for the APIs that send JavaScript to the browser as a string: `executeJs(String)` and its return values, `JsFunction.of`, `addDynamicImport(String)`, `addJsInitializer(String)`, string event filters and computed event data on element listeners, and string shortcut locators. Every other module runs with `contentSecurityPolicyOverride=strict`, which the `vaadin.contentSecurityPolicyOverride` property of the flow-tests POM sets, and in which these APIs throw — see [test-csp-off/README.md](test-csp-off/README.md). |
| **test-push-startup** | Tests that a push connection arriving while the Vaadin service is still initializing is held and then served, instead of being dropped. Uses a deliberately slow service init listener, so it needs its own module. |
| **test-devloop** | End-to-end tests for the `vaadin-dev` CLI and the dev-loop daemon: apply/restart/deletion, frontend and CSS changes, POM edits, multi-module projects and daemon survival. |
| **test-servlet** | Tests that the Flow servlet registers and deploys correctly, verifying a basic navigation target is accessible and renders content via the standard servlet mechanism. |
| **test-misc** | Catch-all module for miscellaneous integration tests in **production mode** (it runs `build-frontend`, which sets `productionMode=true`): compressed resource serving, exception logging, i18n/translation, `@PreserveOnRefresh`, production-mode config, partial route matching, and themed component rendering. |
| **test-eager-bootstrap** | Tests the "eager bootstrap" (eager server load) feature where the initial UIDL is embedded in the first HTTP response, verifying the page includes the UIDL payload and basic view rendering works. |
| **test-custom-route-registry** | Tests using a custom `RouteRegistry` implementation in place of the default `ApplicationRouteRegistry`, verifying custom routes, error handling, and not-found views resolve through the user-provided registry. |
| **test-client-queue** | Tests the client-side message queue under adverse server conditions: slow responses, missing responses, and re-sync loops. Verifies the client queues requests correctly and avoids duplicate processing. |
| **test-commercial-banner** | Tests that when a commercial Vaadin add-on is present without a valid license, the commercial licensing banner is correctly displayed in the browser's shadow DOM. |

### Routing

| Module | Description |
|--------|-------------|
| **test-vaadin-router** | Integration tests for client-side routing using `vaadin-router`: navigation lifecycle events, forwarding/redirecting, history manipulation, query parameters, back-navigation, and postponed navigation. Also has a production-mode build variant. |
| **test-react-adapter** | Tests the `flow-react` adapter bridging server-side Flow components with client-side React components: bidirectional state synchronization and embedding Flow server views inside React component trees. Also has a production-mode build variant. |
| **test-router-custom-context** | Tests that the Flow Router and dependency injection work correctly when deployed under a non-root servlet context path (`/custom-context-router`). Also tests encoded URL parameters and offline behavior. |
| **test-router-custom-context-encoded** | Same tests as `test-router-custom-context` but deployed under a context path with URL-encodable and regex-special characters (spaces, `$`, `{`, `}`), verifying correct location computation in dev mode. |
| **test-router-custom-context-encoded-prod** | Identical to `test-router-custom-context-encoded` but in production mode, ensuring encoded context path handling works with a production-compiled frontend bundle. |
| **test-ccdm** | Tests the Client-side Development Mode (CCDM) setup — TypeScript/Lit client router with server-side Java views — covering index HTML handling, server-side navigation lifecycle, push, app theme, and exception handling. Also has a production-mode build variant. |
| **test-ccdm-flow-navigation** | Tests bidirectional navigation between TypeScript client-side views and Java server-side Flow views in a CCDM app under a non-root context path, including special-character routes and service worker behavior. Also has a production-mode build variant. |

### Themes

| Module | Description |
|--------|-------------|
| **test-themes** | Tests Flow's application theme support in development (hot-deploy) mode: CSS loading, theme application to components, and hot-reloading of theme changes. Also has production-mode and devbundle build variants. |
| **test-no-theme** | Tests that a Flow application configured with `@NoTheme` correctly suppresses default theming, verifying standard browser default styles are applied instead of Lumo. (Tests disabled; included for Maven version plugin.) |
| **test-theme-no-polymer** | Tests that a custom application theme (Lumo utility class expansion) works in a project without Polymer components, ensuring theme utility CSS classes apply without requiring Polymer. |

### PWA

| Module | Description |
|--------|-------------|
| **test-pwa** | Tests the `@PWA` annotation end-to-end: correct PWA meta tags, web manifest, icons, service worker registration, and offline resources. Also has a production-mode build variant. |
| **test-pwa-disabled-offline** | Tests the `@PWA` annotation when offline mode is disabled, verifying no service worker is registered and no related errors are logged. Also has a production-mode build variant. |

### Build & Frontend Pipeline

| Module | Description |
|--------|-------------|
| **test-npm-only-features** | Parent module grouping sub-tests for NPM-specific features: external JS module loading, init listeners, builds without the build mojo, custom frontend directories, bytecode scanning, and startup performance checks. |
| **test-custom-frontend-directory** | Tests that Flow applications work correctly with a custom (non-default) frontend directory, verifying themes, CSS loading, and generated TypeScript resolve from the alternate directory. |
| **test-legacy-frontend** | Tests that custom Vaadin themes placed in the legacy `frontend/` folder (pre-24.x convention) still work, verifying Lumo utility class names resolve and apply correct CSS styles. |

### Live Reload & Redeployment

| Module | Description |
|--------|-------------|
| **test-live-reload** | Tests live-reload in dev mode for a single-module project: Java class change, frontend file change, theme changes, `@PreserveOnRefresh` interaction, and enable/disable via Dev Tools UI. |
| **test-live-reload-multimodule** | Tests live reload in a multi-module Maven project (library + UI + theme submodules) with hot-deploy enabled, verifying frontend changes from a dependency library trigger a live reload. |
| **test-live-reload-multimodule-devbundle** | Same multi-module scenario but with hot-deploy disabled (dev bundle mode), validating live reload works through the dev bundle pipeline. |
| **test-redeployment** | Tests Spring Boot DevTools-triggered redeployment: session preservation across reloads, dev-mode class cache picking up newly compiled views, and theme switching live-reload after redeployment. |
| **test-redeployment-no-cache** | Tests that when the dev-mode class cache is explicitly disabled, the cache is not populated, ensuring the no-cache configuration is respected during Spring Boot dev-mode restarts. |

### Servlet Containers & Embedding

| Module | Description |
|--------|-------------|
| **servlet-containers** | Aggregator that runs integration tests on servlet containers other than the default Jetty. Contains a `tomcat10` submodule deploying the root-context WAR onto Apache Tomcat 10 via the Cargo plugin. |
| **vaadin-cdi-tests** | Arquillian suite for the `vaadin-cdi` integration, deploying to TomEE, WildFly, JBoss EAP, Payara, Open Liberty and Tomcat+Weld: CDI scopes and contexts, the instantiator, push, i18n, templates and deployment validation. Every test needs an application server, so its tests are skipped unless one of the container profiles is active — see [vaadin-cdi-tests/README.md](vaadin-cdi-tests/README.md). |

## Nightly Profile

| Module | Description |
|--------|-------------|
| **test-webpush** | Integration tests for Flow's Web Push notification feature (`flow-webpush`): subscribing, unsubscribing, permission checking, and sending push notifications. |
