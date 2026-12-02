# Browser Integration

How to wrap a browser or JavaScript API in Java, where the client-side code
lives, and how the two sides talk to each other.

For the Javadoc expectations that come with a browser-API wrapper, see
[Documenting](documenting.md). The rules for client code are in the
Client-Side JavaScript section of
[`CONVENTIONS.md`](../CONVENTIONS.md#client-side-javascript); this chapter
explains them and shows the patterns around them.

## Supported browsers

Client code targets these browsers, with no fallbacks or polyfills for
anything else:

- Chrome (evergreen)
- Firefox (evergreen)
- Firefox Extended Support Release (ESR)
- Safari 17 or newer (latest minor version in each major series)
- Edge (Chromium, evergreen)

## JavaScript location and globals

- **A JavaScript file has three homes:**
  - `flow-client/src/main/frontend/Xxx.ts` imported from `Flow.ts`
    (`import './Xxx';`). Use this for platform-level features that
    need to be available before the bootstrap handshake (anything
    referenced from `collectBrowserDetails`, anything that must attach
    `document` / `window` listeners before the first user interaction).
    Precedents: `Geolocation.ts`, `PageVisibility.ts`.
  - `META-INF/frontend/xxx.js` loaded via `@JsModule("./xxx.js")` on
    `UI.java` or a component. Use this when the script is tied to a
    specific Java API surface and does not need to run at bootstrap
    time.
  - `META-INF/frontend/xxx.js` as an ES module whose exports a
    `@JsDefinition` names with `@JsDefinitionImport`. Use this when the
    script is only reached through calls of that definition: the module
    sets no global and is loaded the first time one of its methods is
    called. The call then waits for the module, so its JavaScript runs
    after the calls that follow it in the same round trip.
- **Globals.** Examples of state under `window.Vaadin.Flow` are
  `window.Vaadin.Flow.geolocation`, `window.Vaadin.Flow.pageVisibility` and
  `window.Vaadin.Flow.componentSizeObserver`. Use annotations on `UI.java`
  for scripts that need to run globally. A module that only
  `@JsDefinitionImport` definitions call needs no global, because its
  exports are what the definition calls.
- **Why `init(element)` has to be idempotent.** A facade may call
  `window.Vaadin.Flow.xxx.init(this)` more than once per UI element (lazy
  (re)arming from a signal accessor, navigation to a view that re-subscribes,
  etc.), and without the per-element tracking the element would carry
  duplicate listeners.

## `executeJs` parameter passing

For how an invocation is encoded, when it is actually sent, why an
expression must not vary from call to call, and when to declare the
JavaScript in a `@JsDefinition` interface that extends `JsInvokers`, or
`JsModuleInvokers` to call what a module exports, instead, see
[Wire Protocol](wire-protocol.md).

- Values are passed as parameters rather than concatenated into the
  expression because concatenation is a prompt for injection bugs and
  quoting nightmares — and, on the wire, a leak.
- Element parameters arrive on the client as DOM references (or `null`);
  plan for that on both sides.
- Return values from JS can be deserialised to Java records automatically;
  use a private record for the wire shape.
- A failed JS call usually means the feature is unavailable (user denied
  permission, API missing, insecure context), which is why its error is
  logged at `DEBUG`. The pattern is
  `.then(ok -> {}, err -> LOGGER.debug("X failed: {}", err))`.

## DOM event naming

- The `vaadin-` prefix (`vaadin-geolocation-position`, not
  `geolocation-position`) keeps the event namespace distinct and grepable.
- Event payloads travel as Jackson-annotated records. Keep the wire shape
  faithful to what the browser produces (e.g. `long timestamp` not
  `Instant`) and provide convenience accessors on the public type.

## Server ↔ client signalling patterns

For streaming and state-change wiring, keep DOM events as **transport**
and `Signal` as **state**. Applications should subscribe to the signal;
the DOM events are an implementation detail of the facade.

- **Event-to-Signal bridging.** The client dispatches a
  `vaadin-xxx-position` / `vaadin-xxx-error` CustomEvent per update; the
  server-side facade has a DOM listener that pulls the detail record
  and writes it to the private `ValueSignal`. Applications subscribe to
  the signal.
- **Client-initiated state-change bridge-back.** For state that changes
  without a server-initiated request (permission change, network
  online/offline, window resize), the client dispatches a
  `vaadin-xxx-change` event on `document.body` (which is the UI's root
  element on the server). The facade constructor registers a listener
  on `ui.getElement()` and forwards the detail into the same
  `UIInternals` signal the bootstrap path seeds. No polling required.
- **Stable client-side keys for async browser handles.** When the
  browser API returns an opaque id asynchronously (e.g.
  `watchPosition()`), don't try to round-trip it back to the server to
  later cancel. Pre-generate a UUID on the server, pass it as an
  `executeJs` parameter, and have the client's wrapper store its own
  `Map<key, browserId>`. Both sides then use the same key for
  subsequent operations (`clearWatch(key)` on the client looks up the
  browser-assigned id).

## Bootstrap-time data

If a feature needs an initial value before the first user interaction,
thread it through the bootstrap handshake rather than waiting for a
round-trip:

- Client collects the value in `collectBrowserDetails` (make that
  function async if needed) and appends it to the init request as a
  `v-xxx` parameter. The TS that produces the value must be imported
  from `Flow.ts` so it is loaded when `collectBrowserDetails` runs —
  `@JsModule` on `UI.java` loads too late for this path.
- Server reads it in `ExtendedClientDetails.fromJson` and seeds the
  appropriate `UIInternals` field / signal.
- The public Java signal picks up the value on UI attach — no
  additional round-trip required.
- Seed the server-side signal with a sentinel (`UNKNOWN`, `Pending`, …)
  so the brief window between attach and handshake completion is
  distinguishable from a genuine reading. Precedents:
  `GeolocationAvailability.UNKNOWN`.

## Feature-capability detection

A probe that calls the feature itself usually triggers a permission prompt,
which defeats the point of probing. Useful primitives that do not:

- `window.isSecureContext` — HTTPS or `localhost`. Most sensitive
  browser APIs require this.
- `document.featurePolicy?.allowsFeature("xxx")` — Chromium-only;
  Firefox and Safari don't expose a feature-policy introspection API.
  Absence of the API should be treated as "allowed", not "unsupported".
- `navigator.permissions.query({ name: "xxx" })` — returns a
  `PermissionStatus` whose `.state` is `"granted" | "denied" |
  "prompt"` and which also emits a `change` event. Safari may reject
  with a TypeError for specific permission names; catch and fall back
  to an `UNKNOWN` sentinel.
- Expose the result to the server via the bootstrap param pattern
  above, plus a `vaadin-xxx-availability-change` event for subsequent
  changes.

## Browser history and the client routers

The rules are in the Client-Side JavaScript section of
[`CONVENTIONS.md`](../CONVENTIONS.md#client-side-javascript). How Flow sits
between the browser and the router is in
[`flow-client/ARCHITECTURE.md`](../flow-client/ARCHITECTURE.md).

- **Why Flow moves between entries instead of writing them.** When the user
  presses back or forward, the browser has already moved to the target entry
  and shows its URL before Flow hears about it. If the server then postpones
  or cancels the navigation, rewriting the target entry with the active
  view's URL and pushing a new entry for it looks like a fix for one step
  back. It is not: after a cancelled forward the entries ahead are gone, after
  a cancelled `history.go(-2)` the entry in between is gone, and back leads to
  the target the user just cancelled. Going back to the active view's own
  entry with `history.go(delta)` and leaving the history alone on cancel
  keeps every entry, its URL and its state as they were.
- **Knowing how far the browser moved.** The History API does not say how
  many steps a `popstate` moved, so the entries carry their position in
  `history.state`, the way React Router stores `idx`. Flow records the
  position as each entry is created, by wrapping `history.pushState` and
  `history.replaceState`, rather than guessing from the router's events
  afterwards, which cannot tell a push from a replace.
- **Why state lives in the entry.** A reload keeps the session history but
  drops every client variable. A map from entry ids to the URLs Flow changed
  survives neither the reload nor a counter that starts again at 1, so the
  entry keeps the wrong URL for good.
- **Listener order on `window`.** A `popstate` event is dispatched at
  `window`, so every listener runs in the at-target phase and the capture flag
  does not change the order: the listener added first runs first. Code that
  has to see the event before the router does adds its listener when its own
  module loads, before an entry point can create the router.
- **One engine, two routers.** `Flow.ts` serves both React Router and
  vaadin-router, and React Router already returns the browser to the active
  entry itself. A fix for vaadin-router that also runs in React mode puts
  Flow's keys into React Router's `{usr, key, idx}` state, or pushes entries
  whose `idx` React Router cannot read. Deciding the mode by the shape of the
  route context works until someone changes how `Flow.tsx` calls the route,
  while an option in the generated `Flow.tsx` is visible to whoever edits it.
- **Overlapping navigations.** `flowNavigate` replaces the callbacks of the
  container on every navigation, so the server's answer to the first of two
  quick back presses runs the second navigation's callback. State taken from
  the navigation (its `from`) is then a postponed target, not the view that is
  shown. State kept for the active view, set when a navigation completes,
  stays right however many navigations overlap.
