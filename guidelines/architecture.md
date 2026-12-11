# Architecture

How the core pieces of Flow fit together, and what to keep in mind when
touching them.

The more involved features have their own architecture notes next to the code:

| Feature                               | Note                                                         |
| ------------------------------------- | ------------------------------------------------------------ |
| Client-side bootstrap and routing     | [`flow-client/ARCHITECTURE.md`](../flow-client/ARCHITECTURE.md) |
| Connection state and loading indicator | [`flow-client/ARCHITECTURE.md`](../flow-client/ARCHITECTURE.md#connection-state-and-loading-indicator) |
| React component adapter               | [`flow-react/ARCHITECTURE.md`](../flow-react/ARCHITECTURE.md) |
| `@PWA` and the offline service worker | [`vite-plugin-service-worker/ARCHITECTURE.md`](../flow-build-tools/src/main/resources/plugins/vite-plugin-service-worker/ARCHITECTURE.md) |
| Translations for Hilla views          | [`rollup-plugin-vaadin-i18n/ARCHITECTURE.md`](../flow-build-tools/src/main/resources/plugins/rollup-plugin-vaadin-i18n/ARCHITECTURE.md) |
| Spring Security for client-side views | [`vaadin-spring/.../security/ARCHITECTURE.md`](../vaadin-spring/src/main/java/com/vaadin/flow/spring/security/ARCHITECTURE.md) |
| Stateless authentication with JWT     | [`vaadin-spring/.../security/stateless/ARCHITECTURE.md`](../vaadin-spring/src/main/java/com/vaadin/flow/spring/security/stateless/ARCHITECTURE.md) |
| npm dependency pinning                | [`flow-build-tools/ARCHITECTURE.md`](../flow-build-tools/ARCHITECTURE.md#npm-dependency-pinning) |
| Tailwind CSS                          | [`flow-build-tools/ARCHITECTURE.md`](../flow-build-tools/ARCHITECTURE.md#tailwind-css) |
| `vaadin-dev` dev loop daemon          | [`flow-devloop-daemon/README.md`](../flow-devloop-daemon/README.md), and the [Dev Loop](dev-loop.md) chapter |

## State management

Flow keeps the server-side representation of the UI in a tree and synchronizes
changes to the client automatically:

- `StateNode` — the state of a single component or element on the server.
- `StateTree` — the whole application state tree for one UI.
- `NodeFeature` — an aspect of a node's state (properties, children, listeners,
  …). A node carries only the features it needs.

Changes made to the tree during a request are collected and sent to the client
at the end of the request. Nothing needs to be pushed manually.

## DOM abstraction

`Element` and `Node` are the server-side mirror of the browser DOM. Components
build on top of them:

- `Element` for low-level DOM manipulation.
- `@Synchronize` to synchronize a client-side property back to the server.
- `@DomEvent` to map a DOM event to a server-side component event.
- `@ClientCallable` to expose a server-side method to client-side code.

An element's `nodeId` is assigned on attach and is `-1` before that, which is
why the Code Style section of [`CONVENTIONS.md`](../CONVENTIONS.md#code-style)
rules it out as a stable identifier. While the node is attached, the node id
is how the framework itself identifies it on the wire (see
[`wire-protocol.md`](wire-protocol.md)).

## Client-server communication

`JacksonCodec` handles serialization between Java and JavaScript:

- Parameters: Java objects → JSON → JavaScript variables (`$0`, `$1`, …).
- Return values: JavaScript objects → JSON → Java records or beans.
- `Element` instances are sent as DOM references (or `null`).
- Arbitrary objects are supported via Jackson serialization.

Values that would otherwise be sent again and again — DOM event settings
shared by many state nodes, and what each `executeJs` invocation runs — are
sent once through the shared constant pool and referenced by id.

See [Browser Integration](browser-integration.md) for the patterns of calling
into the browser, and [Wire Protocol](wire-protocol.md) for what the response
actually contains and what that means for new code.

Push uses a WebSocket-based connection (`PushConnection`,
`AtmospherePushConnection`).

## Routing

`Router` and `RouteConfiguration` implement navigation, with a lifecycle of
before-leave, before-enter and after-navigation observers. Route resolution is
driven by `@Route` annotations, discovered at startup or registered
programmatically.

In the browser, the router of the application (React Router by default) owns
the URL, and server-side routes are its catch-all fallback. See
[Client-side bootstrap and routing](../flow-client/ARCHITECTURE.md).

The React Router bridge in `Flow.tsx` tracks in-flight navigation state with
refs (`skipServer`, `commitPending`) and one module-level flag
(`navigateInProgress`) shared by every mounted `Flow` instance. Each
describes a single pending operation, and each operation has more than one
way out: a blocked navigation that is later proceeded, one that is instead
reset, one that completes without ever being blocked, and the component
unmounting while one is still in flight. A flag cleared on only the first of
those paths is still set — or, for `navigateInProgress`, still `true` for
the *next* mounted instance — when the next navigation starts, and a
self-rescheduling `setTimeout` loop that never checks whether its component
is still mounted keeps running after it unmounts, since a cleanup function
only stops future effect runs, not a callback already queued. See the rule
in the Client-Side JavaScript section of
[`CONVENTIONS.md`](../CONVENTIONS.md#client-side-javascript).

## Instantiation and lookup

`Instantiator` creates the objects Flow needs (views, listeners, converters) so
that a DI container can take over. `Lookup` resolves the SPI implementations
available in the current environment. Prefer going through these rather than
constructing implementations directly.

## Frontend build

- Vite-based development mode with hot reload.
- Production bundling, with a pre-built default bundle when the application
  does not need a custom one.
- TypeScript support with generated type definitions.
- Lit and React template support.
- Theme system built on CSS custom properties.

## Accessing the UI

`UI.getCurrent()` reads a thread local that is only set while a request or an
`access` task for that UI runs. The component and its events always know their
UI, which is why the Code Style section of
[`CONVENTIONS.md`](../CONVENTIONS.md#code-style) asks to go through them.

## Session lock and current instances

The rules are in the Session Lock and Current Instances section of
[`CONVENTIONS.md`](../CONVENTIONS.md#session-lock-and-current-instances).

`UI.getCurrent()` is a promise to the code that reads it: the UI is safe to
touch from this thread right now. Application code relies on that promise
without checking it. A current UI without the lock breaks that promise
silently: the code mutates the state tree concurrently with the thread that
does hold the lock, and nothing fails until the data is corrupted. Signal
effects are the exception: they run inline only when their UI is current and
its session is locked by this thread, and otherwise go through `UI.access`, so
they stay correct even when the promise is broken.

`UI.accessSynchronously` and `VaadinSession.accessSynchronously` show the shape
to copy: lock the session, set the current instances with
`CurrentInstance.setCurrent`, run the work, then unlock and restore the
previous instances with `CurrentInstance.restoreInstances` in a `finally`
block. Restoring right after `unlock()` keeps the session current for as long
as the lock is held. The window in between is harmless: the access tasks that
`unlock()` runs set their own instances under the lock, and the lock clears the
current UI while it fires `SessionLockReleasedEvent`, whose listeners run
after the release. A request
handler that sets the current UI while it holds the lock — to find the UI of a
UIDL or heartbeat request, or to bootstrap a page — is no different: everything
after it unlocks, from writing the response to the request end callbacks, runs
without the lock, so a UI left current there would break the promise.

The current `VaadinSession` is a weaker promise. It is set for the whole
request, including phases that run without the lock, such as download and
upload handlers that transfer data while other requests use the session. Being
able to reach the session therefore says nothing about holding its lock.

The opposite direction is a promise, though, because deadlock detection relies
on it. Flow avoids deadlocks between sessions by refusing to lock a session
while the thread holds the lock of another one
(`VaadinService.verifyNoOtherSessionLocked`), and it finds that other session
only through `VaadinSession.getCurrent()`. A thread that locks session A
without making it current can go on to lock session B unchallenged, while
another thread does the same in the opposite order, and both wait forever.
The `access` methods avoid this by setting the session as current together
with the UI; a direct call to `lock()` outside a request does not.

Whether a callback runs with the lock is part of its contract, and a contract
that depends on the request is no contract at all. A request end callback also
fires for requests that never used a session, so taking the lock only to fire
it would add lock contention to every request, and it would still have no lock
to take for the sessionless ones. Code in such a callback that needs the UI or
the session gets the lock through `access`.

## Calling application code

The rule is in the Calling Application Code section of
[`CONVENTIONS.md`](../CONVENTIONS.md#calling-application-code).

A `throws` clause is enforced only by the Java compiler, not by the JVM. Code
that casts a checked exception to an unchecked type parameter and throws it —
the "sneaky throw" pattern — throws an `IOException` from a method that
declares nothing, and so do Lombok's `@SneakyThrows`, Kotlin, which has no
checked exceptions, and a reflective call that unwraps an
`InvocationTargetException`. Flow cannot know what the application does, so
from Flow's side any `Exception` can come out of application code.

A `catch (RuntimeException e)` block silently misses such an exception: the
listener isolation that should route the failure to the `ErrorHandler` and go
on with the next listener lets it escape instead, and the rollback or the
restored field value that should run before rethrowing is skipped, leaving
Flow's own state inconsistent. Nothing fails at the point of the mistake; the
symptom shows up later, somewhere else, and only for applications that use the
pattern.

Undoing state and handling the exception are the two reasons a `catch` exists
here. For cleanup that is needed only on failure, set a flag at the end of the
`try` block and check it in the `finally` block; unlike a `catch (Exception
e)`, that also runs for an `Error`. Catching `Exception` and rethrowing it with
`throw e` is cheap thanks to precise rethrow: `throw e` rethrows only the checked
exceptions that the code in the `try` block can throw, so the method signature
stays as it was.

The rule is limited to application code because that is the only code whose
exceptions Flow cannot know. Flow's own code and a library such as a parser
that reports bad input with an unchecked exception have a known contract, and
narrowing the `catch` to it keeps unexpected failures from being swallowed.
That contract ends where the call hands control to the application: a Flow
method that fires listeners or calls an overridable method without handling
what they throw passes it on, so a `catch` around it
is a `catch` around application code.
