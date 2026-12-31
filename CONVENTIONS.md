# Conventions

The canonical list of checkable conventions for this repository. Read it in
full when authoring or reviewing code.

## Conventions and Guidelines

This file decides; the chapters in `guidelines/` explain. Each holds what the
other does not, so a rule is written down once.

This file holds the rules, one per paragraph: something every change in its
scope has to follow and that a reviewer can check a diff against. Keep the
reason short, in the same breath as the rule; reasoning that needs more room
goes to a chapter. A rule lives here and nowhere else.

A chapter in `guidelines/` holds what does not fit in such a paragraph: the
reasoning behind a rule and the failure it prevents, how a part of Flow works,
worked examples, and the judgment calls of a design. It links to the rule it
explains instead of restating it. Its advice is the default approach and can
be departed from when the situation calls for it; anything every change in its
scope has to follow is a rule and belongs here. Read the chapters for the topic at hand, as
mapped in `guidelines/overview.md`.

When this file and a chapter disagree, this file applies and the chapter is
corrected.

To add guidance, write the rule here, in the section it belongs to, and end it
with "See `guidelines/<chapter>.md`." when the reasoning needs more room than a
sentence. Write that reasoning in the chapter. Build and test commands are in
`CLAUDE.md`; commit messages and pull request descriptions are covered by the
skill linked from the Commit & PR Hygiene section below. The guidelines bot in
`.github/workflows/guidelines-bot.md` follows the same division, and only edits
the files that workflow lists.

## Public API

Find the existing precedent before designing new API. Flow already has patterns
for per-UI facades, reactive signals, sealed result hierarchies, Jackson wire
records and browser-API wrappers — match the existing shape instead of
inventing a new one.

Expose observable state as a `Signal<T>` rather than as a listener API, and
name the accessor with a `Signal` suffix (`localeSignal()`,
`availabilitySignal()`).

Cache the read-only wrapper of a signal in a field instead of calling
`asReadonly()` per access. Every call allocates a fresh instance, so the
identity of the returned signal would otherwise be unstable.

Seed a signal with a meaningful default rather than `null`. When the initial
state is "no data yet", use a sentinel enum constant (e.g. `UNKNOWN`) or a
dedicated record (e.g. `Pending`) so callers can pattern match without a
`case null` arm.

Keep framework-only mutators off user-facing classes. The read surface belongs
on the user-facing class or facade, the write surface on `UIInternals` or an
equivalent internal-only class — a setter annotated "for framework use only" on
a class applications read from is a DX hazard.

Make the constructor of a stateful handle that an API hands out (e.g.
`GeolocationWatcher`) package-private, so application code can not bypass the
entry point that creates it.

Prefer an immutable record with a builder over a long parameter list for
tunable options, and validate in the compact constructor.

Do not introduce an interface and an abstract class as a pair speculatively.
Ship a single class named `Xyz` unless you can demonstrate today a useful
implementation that does not extend the abstract class. See
`guidelines/design.md` for the reasoning and the related cases.

Use a sealed interface with record subtypes for values that are "one of N
things", and design for exhaustive `switch` expressions — do not add `default:`
arms over a sealed set.

Tie resources that outlive a single request (watches, DOM listeners, timers,
client-side subscriptions) to a component's lifecycle by accepting a
`Component owner` and registering a `DetachListener`. Expose an explicit,
idempotent `stop()` for mid-view cancellation.

Renaming an existing public class is a breaking change. Add the new class,
deprecate the old one with a `@deprecated` pointer to the replacement, and
remove it in the next major.

Put a new type in the package that matches its scope, not in the package of its
first caller. A second entry point for the same capability is normal, and
moving a public type afterwards is a breaking change.

Declare a type that only one class uses as a nested type inside that class
instead of giving it a file of its own.

A method that does not touch the state of the class it sits on belongs
elsewhere — do not add it to a central class just because that class is its
first caller. Search for an existing utility before writing a helper, and when
the helper is genuinely new, put it in the util class it belongs to
(`ReflectTools`, `FrontendUtils`, …) instead of keeping it private where it is
needed first.

Keep the surface of an internal class to what its callers need — static helpers
that only sibling classes and tests call are package private.

When API accepts a type the application writes — an annotated interface, a
class following a convention — validate every assumption about it where it is
accepted and throw with the reason. What does not satisfy the contract has to
fail at the call that accepts the type, with a message naming what is wrong,
rather than at some later point of use. See `guidelines/design.md`.

## Naming

Every method name contains a verb that says what the method does. A name that
is only a noun or a category — `header(…)`, `names(…)`, `report(…)` — leaves
the reader to open the method; `writeHeader(…)`, `collectNames(…)`,
`warnAboutMissingFiles(…)` say what happens. This holds for TypeScript as much
as for Java.

Name a type after what it is, not after what the code around it does with it. A
type the application writes is named for what it declares, not for the
machinery that consumes it.

Name a boolean property after its positive state — `isEnabled()`, not
`isDisabled()` — so that a negated check never reads as a double negative.
The getter and setter share that polarity, and a wrapper flips it at the
element boundary when the HTML attribute is negative. New API that joins an
existing family with a negative name, such as `isInvalid()` from
`HasValidation`, keeps that polarity. See `guidelines/design.md`.

Name a component that wraps an HTML element after the element itself, and add
the `Native` prefix only when the plain name is taken or when it invites a
mistake that goes unnoticed. Do not introduce further `Html…` names. See
`guidelines/design.md`.

Do not expose two names for the same value — a record component and a `get…`
method beside it returning the same thing is one accessor too many.

A second way to do what an existing method already does is an overload of that
method, not a new name. An overload is found by everyone who already calls the
method, while a separate name has to be discovered on its own. Open the
Javadoc of each overload with the same sentence about what the method does, and
then say what is different about it. See `guidelines/design.md`.

## Nullability

Apply `@NullMarked` (JSpecify) at the package level for a new package, and
on the class for a new class in a package that is not null-marked yet.
Annotate only what genuinely may be null with `@Nullable`.

Return an empty collection, array, map or stream — never `null` — when there
are no values.

Return `@Nullable T`, not `Optional<T>`, from a getter whose value may be
unset, such as `getLabel()` or `getPlaceholder()`. Do not use a stand-in value
such as `""` or `-1` to mean "not set". See `guidelines/design.md`.

Model a "no data yet" state of a signal or a sealed result type as a named
value (`UNKNOWN`, `Pending`), not as `null`.

Jackson wire records may have `@Nullable` fields, because the wire format
permits omissions. Keep the wire record private and translate it to the public
shape at the boundary.

Put `@Nullable` on the declared type (`ValueSignal<@Nullable X>`). NullAway
infers it for the constructor, so no repeated type argument or type witness is
needed.

When annotating existing classes, put `@NullMarked` on each class you have
audited. Add it at the package level (in `package-info.java`) only once every
class in the package has been audited, because it opts the whole package in.
See `guidelines/design.md`.

Adding `@Nullable` or `@NullMarked` to existing public API can break Kotlin
code, which treats JSpecify annotations as strict. Mark such a change as
breaking even though Java callers without NullAway compile unchanged: a `!` in
the commit and pull request title and a ⚠️ Breaking change entry in the
description's risks, as the skill linked from the Commit & PR Hygiene section
describes. See `guidelines/design.md`.

Do not introduce a wildcard such as `? extends @Nullable T` into a parameter
type of an existing overridable method: overrides with the old signature stop
compiling. See `guidelines/design.md`.

Keep the existing delegation between overloads when annotating them. Do not
split overloads to give them different nullness. See `guidelines/design.md`.

When a generic parameter of an existing method needs a nullable type argument,
annotate the type argument (`SerializableFunction<UI, @Nullable Registration>`)
if callers usually pass a lambda. If they usually pass a variable of the
unannotated type, use a wildcard (`Signal<? extends @Nullable String>`) where
the wildcard rule above allows it. Use `@NullUnmarked` on the method only when
neither works, as with the overridable `Element.bindText(Signal<String>)`, and
add a short comment saying which value may be null and why it is not annotated.
See `guidelines/design.md`.

Give the same parameter the same nullness across sibling methods: all methods
that take JavaScript arguments as varargs, such as `callJsFunction`, either
accept a `null` array or reject it. See `guidelines/design.md`.

## `toString()`

Keep `toString()` for people — logs, debugger views, exception messages — and
never let code, a wire format, a CSS value or a JavaScript name depend on its
output. A string the program needs gets a named method (`getValue()`,
`getClientValue()`, `toJson()`), and callers use that method. See
`guidelines/design.md`.

Make `toString()` cheap, free of side effects and unable to throw. Read a
signal with `peek()` in it, never `get()`.

Start `toString()` with `getClass().getSimpleName()` rather than a literal
class name, and follow the `SimpleName[…]` shape; `ToStringBuilder` in
`com.vaadin.flow.internal` builds that shape. Keep `super.toString()` when the
identity hash is what tells instances apart.

Never put a password, token or other credential in `toString()`.

## Session Lock and Current Instances

Run application code — listeners, callbacks, handlers, signal effects — with a
current `UI` only while holding the lock of that UI's session. Code that sets
the current `UI` for locked work restores the previous current instances
before any application code runs without the lock, instead of leaving them
for `CurrentInstance.clearAll()` at the end of the request. See
`guidelines/architecture.md`.

Keep the locked session current for as long as the lock is held: code that
locks a session sets it as the current `VaadinSession` if it is not already,
and restores the previous current instances in a `finally` block right after
`unlock()`. Deadlock detection
(`VaadinService.verifyNoOtherSessionLocked`) finds the other locked session
only through `VaadinSession.getCurrent()`. See `guidelines/architecture.md`.

Lock a session, or go through `access`, before touching its state, also when
it is the current `VaadinSession`. A current session does not mean the lock is
held: it stays current during request phases that run without the lock. See
`guidelines/architecture.md`.

Run a callback in the same lock state every time it fires. Do not acquire the
session lock only to fire an event: a callback that can fire for a request
that never touched a session, such as `RequestEndedEvent` listeners and
`VaadinRequestInterceptor.requestEnd`, is fired without the lock and without a
current `UI`, and its code reaches the session through its parameters.

State in the Javadoc of every new listener or callback API whether it runs
with the session lock held.

## Calling Application Code

Do not catch `RuntimeException` around a call into application code —
listeners, callbacks, handlers, overridable methods, lambdas and beans the
application provides. Application code can throw a checked exception it does
not declare, for example through a "sneaky throw", Lombok's `@SneakyThrows`
or Kotlin code, and that exception skips the `catch` block. Put cleanup
or state restoration in a `finally` block, and catch `Exception` when the
exception is handled, such as by passing it to the `ErrorHandler`; a `catch
(Exception e)` block can still `throw e`, and the method has to declare only the
checked exceptions that the code in the `try` block can throw. Catching `RuntimeException` around
Flow's own code or a library with known exceptions is fine, unless that call
runs application code before it returns and passes on what it throws, such as
attaching or detaching a component, which runs `onAttach`, `onDetach` and the
listeners. See `guidelines/architecture.md`.

## Client-Side JavaScript

Never concatenate values into an `executeJs` expression string. Pass them as
parameters and reference them positionally (`$0`, `$1`, …).

Do not send JavaScript as a string from Flow's own code, and do not compile a
string in `flow-client`, because a Content Security Policy without
`unsafe-eval` blocks both. The forbiddenapis signatures in
`forbidden-apis/string-javascript.txt` report the server APIs, and the ESLint
rules `no-eval` and `@typescript-eslint/no-implied-eval` report `eval` and
`new Function`. Only two kinds of code suppress them, with
`@SuppressForbidden` or an inline disable comment that names the reason: code
that keeps a string API working, and code that sends or runs declared
JavaScript that the bundle lacks while the Content Security Policy mode is
`off`. A new API that takes JavaScript as a string gets a signature in the
same file.

Never build JSON by string concatenation. Use Jackson for construction.

Log client-side `executeJs` errors at `DEBUG`, not at `WARN` or `ERROR`. A
failed JS call usually means the feature is unavailable, not that there is a
server bug.

Put non-trivial JavaScript in its own file rather than inlining it in a Java
string, and prefer TypeScript for new files. See
`guidelines/browser-integration.md` for which of the three homes to use.

Prefer declared JavaScript — an interface annotated with `@JsDefinition` —
over an expression string for new framework code. The pre-compiled bundles
carry the framework definitions. So they run under a content security policy
without `unsafe-eval` and send no JavaScript code over the wire at runtime.
They also keep Java names off the wire. With the Content Security Policy mode
`off`, a definition the bundle lacks is sent as code. A development bundle
that is not rebuilt can lack a new or changed framework definition. See
`guidelines/wire-protocol.md`.

Prefer a public `@JsDefinition` interface, also for one that only Flow uses.
A browserless test can then implement it in any package to simulate the
client-side behavior with `JsCall.invokeOn`. A package-private interface can
only be simulated from its own package. This applies to invoker
and snippet definitions alike: a `DomEventFilter` or `DomEventData` carries
its call too.
Mark an interface that is not application API "For internal use only. May be
renamed or removed in a future release." in its Javadoc.

Keep client-side global state and helper functions under `window.Vaadin.Flow`,
unless only `@JsDefinitionImport` definitions use them: such a module exports
them and sets no global.

Make `init(element)` installers idempotent. Track installations per element
with a `WeakMap` and dispose the previous listeners before attaching new ones.

Prefix custom DOM events with `vaadin-` (e.g. `vaadin-geolocation-position`).

Only write client code targeting the supported browsers listed in
`guidelines/browser-integration.md`. No fallbacks and no polyfills for anything
else.

Probe for feature availability without calling the feature itself, since
calling it usually triggers a permission prompt.

Update both sides in the same PR when a change touches the client-server
protocol or a DOM event contract.

Move the browser between the history entries that already exist, with
`history.go()`, instead of writing a URL into an entry or pushing an entry the
router did not ask for. Rewriting an entry loses the URL the user had there,
and a pushed entry drops every entry ahead of it. See
`guidelines/browser-integration.md`.

Keep what belongs to a history entry in that entry's `history.state`, not in
client memory, so that a reload leaves no entry behind with a wrong URL or
state.

Take a URL from the browser (`window.location` or the router's location),
never one rebuilt from the server's location, which re-encodes and reorders
the query and drops the fragment.

A change made for one client router leaves the behaviour of the other
unchanged. Turn code on or off for a router with an explicit option that the
generated entry point passes, as `Flow.tsx` passes `trackHistory: false`, not
by looking at what the router hands to Flow. Patch a browser global such as
`history.pushState` only behind such an option, never unconditionally in
client code both routers load. See `guidelines/browser-integration.md`.

Tie client-side navigation state to the view that is shown, not to the latest
navigation. A second back press or link click can start a navigation before
the server has answered the first one.

Give every wait for a browser event a timeout that releases what the wait
holds. An event that never comes must not block the application.

Prefer parameters over variants in anything the build generates for the
client: one parameterized entry rather than one entry per case, since every
entry is content the bundle carries and the client has to look up.

Never send a server-side class or method name to the browser. Key what the
client has to look up by a hash of the content it runs, so renaming changes
nothing the browser holds, and keep readable identifiers for development-only
debug output.

Look up a registry entry keyed by a server-sent id with `Object.hasOwn()` —
the shared `hasOwnJsProperty` helper in `WidgetUtil.ts` — never with a plain
property or `in` check. An id of `constructor` or `__proto__` otherwise
resolves through the prototype chain instead of missing, so a lookup written
for only the ids the server declares silently returns an inherited value for
one it did not.

Send a payload that repeats through the constant pool the client already
caches, and keep the message shape the same for a new path and the existing one
instead of adding a second cache beside it. Put arriving constants in the pool
before anything resolves a reference to them. See
`guidelines/wire-protocol.md` for what the pool holds today and what it costs.

Keep a wire object down to what the receiver cannot derive: no key it ignores,
no value it can read off the payload it already has.

Report a call the client cannot execute — an unknown function, a payload that
does not match it — through the error channel of the call, so a pending result
that can never run completes instead of hanging.

Implement a `VaadinHotswapper` for everything a class change needs beyond the
changed class itself, such as regenerating a file the build generates from Java
or updating what the browser already holds. Hotswapping through JRebel or
HotswapAgent is the main way a developer sees a change without a restart, and
it replaces only the class — the hotswapper does the rest and pushes it to the
browser with an HMR event. A hotswapper re-runs the real generator at the
narrowest granularity that generator offers, and never derives the file
content itself. See `guidelines/frontend-hotswap.md`.

Keep reading and patching a generated file inside the task that generates it. A
caller that reacts to a change asks the task to bring the file up to date; it
does not parse the format itself.

Write a whole generated file under the frontend generated folder through
`writeIfChanged`, never with `Files.writeString` or a writer of your own. It
leaves a file with unchanged content alone, so no frontend recompile starts,
and it writes atomically, so Vite never reads a truncated file. See
`guidelines/frontend-hotswap.md`.

## Build & Dependencies

Do not add a dev-runtime artifact as a `compile` or `runtime` scope dependency
of a build plugin module (`flow-plugins/flow-plugin-base`,
`flow-maven-plugin`, …). Plugin dependencies are resolved into the plugin
classloader before any goal runs, so they are downloaded by every build
including `-Pproduction`, they break offline and air-gapped builds, they show
up in SBOM audits, and every module that extends the plugin base inherits them.
When a goal needs a dev-only jar, resolve it from the project's own artifacts
at runtime and invoke it reflectively through a throwaway `URLClassLoader`.

Do not use `provided` scope as a workaround for that: Maven only loads
`compile` and `runtime` dependencies into the plugin realm, so `provided` turns
the problem into a `NoClassDefFoundError` at goal execution time.

Derive the version of a provisioned tool from the project's own dependency tree
instead of pinning it in the plugin, otherwise the pre-provisioned artifact
does not match what the running process expects and the network is hit anyway.

Derive the set of modules a script or CI workflow iterates over from the poms
that declare them, never from a list written into the script — a hard-coded
list drifts the moment someone adds a module and forgets it. Read the
`<module>` entries of `flow-tests/pom.xml`, or a per-module marker such as the
`validation.run` property, so a new module is picked up without being listed
anywhere else. See `scripts/computeMatrix.js` and `scripts/previewModule.js`.

A workflow job that publishes to a target shared with the rest of the organization (uploading an analysis, deploying a preview or a snapshot, posting to Slack, opening a pull request in another repository) carries `github.repository == 'vaadin/flow'` in its `if:` condition, so a copy of the repository never publishes in this one's name. When the secret such a job needs can be missing from the run's own secret store, as in Dependabot-triggered runs, bind the secret to the job `env` and skip the steps with a notice instead of failing, because a job-level `if:` cannot read the `secrets` context.

A workflow job whose effects stay inside the repository that runs it is gated on a repository variable rather than on a repository name, `if: vars.<NAME> == 'true'`, which the Actions service evaluates before any runner is involved, so an unset variable costs nothing. A name is a second copy of the list of repositories allowed to run the job and drifts away from the credentials that actually enable it, while a variable lives in the settings of the repository it governs, beside the secrets that job needs, and lets a fork run the same workflow on its own credentials. Do not gate on the secret instead: a job-level `if:` cannot read the `secrets` context, and probing it from an earlier job makes the real job wait for a second runner before it can start. See `cherry-pick.yml`.

Extract a shared utility instead of copying a class or method between modules.
When two modules need the same logic, move it to the module they both depend
on.

Do not skip a build step whose output the application needs. Reusing output
that predates the change is a broken application — do the work, or fail with a
message that names what is missing.

Follow the existing implementations when you add one to an extension point,
including one that is in review at the same time, instead of introducing a
second shape for the same thing.

Give every published runtime jar a stable JPMS module name, written to its
manifest as `Automatic-Module-Name`. The same rule applies to the Flow,
component and platform jars, so the names stay consistent across repositories:

- A jar with Java packages is named after its main package: the root package
  its own code lives under (`flow-data` → `com.vaadin.flow.data`,
  `vaadin-grid-flow` → `com.vaadin.flow.component.grid`, `vaadin-cdi` →
  `com.vaadin.cdi`). When that root is a namespace that other jars use too,
  such as `com.vaadin.flow` or `com.vaadin`, use the package of the jar's main
  API instead (`flow-server` → `com.vaadin.flow.server`,
  `flow-polymer-template` → `com.vaadin.flow.component.polymertemplate`).
- A jar without Java packages, such as a resource-only jar or an aggregator, is
  named `com.vaadin.` followed by its artifact ID without a leading `vaadin-`,
  with dashes replaced by dots (`flow-client` → `com.vaadin.flow.client`,
  `vaadin-core` → `com.vaadin.core`).
- When the name would equal the name of another jar or a namespace root, add a
  qualifier (the `vaadin` artifact → `com.vaadin.platform`).

A name must be unique across all Vaadin jars. Name the jars that end up in an
application's module graph, which includes Quarkus deployment jars, because
Quarkus resolves them as modules when it builds the application. Test jars,
build and test tooling, and jars that no module descriptor is expected to
`requires` get no name, so they keep the one derived from their file name. In
this repository, set the name with the `jpms.module.name` property in the
module's `pom.xml`; the root pom writes the manifest entry and omits it when the
property is empty. A released name can not change, because other modules
`requires` it. The packages decide the name only when a jar is first named; when
code later moves between jars, the jar keeps its name.

## Dev Loop

These cover `flow-devloop-daemon`, the in-app connector in `vaadin-dev-server`
and the `vaadin-dev` CLI under
`flow-plugins/flow-plugin-base/src/main/resources/vaadin-dev-cli/`. See
`guidelines/dev-loop.md` for the reasoning, and
`flow-devloop-daemon/README.md` for how each part is implemented.

Keep the daemon on the JDK alone and never load an application class in the
daemon JVM. Read class files, compile sources and redefine through the in-app
connector instead, so the daemon starts in milliseconds and the application's
classpath cannot leak into it. See `guidelines/dev-loop.md`.

Keep state that has to outlive `mvn clean` — the handshake and its lock — in
`<app>/.vaadin/`, not under `target/`, and list every per-run file there in the
`.gitignore` that `install-dev-cli` installs, since the handshake carries the
token that authorizes commands.

Start the daemon in a session of its own (`setsid`), not with only SIGHUP
ignored, so that a runner killing the process group of the command that spawned
it does not take the daemon and the application with it. Report a handshake left
behind by a dead daemon instead of reaping it silently. See
`guidelines/dev-loop.md`.

Keep the daemon an orchestrator and observer: it calls compilers, HotswapAgent,
Flow's `Hotswapper`, the dev server and live reload, and replaces none of them.
Checking what a page renders is the agent's job, so add no browser automation
or UI-testing API to the loop. See `guidelines/dev-loop.md`.

Expose agent-facing capabilities as `vaadin-dev` verbs and options over the
daemon's RPC, not as an MCP server. Keep the default output terse, print full
diagnostics only on failure, and make structured output the opt-in `--json`.
Bind the RPC to loopback only and require the handshake token on every request.

Let whoever launched the application own compiling and reloading it. Never
compile, redefine or restart an application the daemon did not launch, and do
not start a second HotswapAgent JVM beside one an IDE owns. See
`guidelines/dev-loop.md`.

Keep the daemon's lifecycle automatic and separate from the application's:
`start`, `stop` and `restart` act on the application, the daemon ends on
`shutdown`, the idle timeout or a stale-instance takeover, and shutting it down
stops the application it launched. Decide whether a daemon or an application
is alive from its process, never by probing a socket.

Answer every daemon command with zero or more `> ` progress lines and exactly
one `EXIT <code>`; `register`, the connector's own connection, is not a
command. Derive the code of an `apply` from `TransactionEngine.Outcome`, never
from parsed text. The exit codes are the contract agents act on — `0`, `1` and `4`
for outcomes, `64`, `70` and `77` from the CLI — so do not change the meaning
of one.

Keep at most one transaction in flight. A new `apply` supersedes the running one
rather than queueing behind it, and the superseded caller still gets a terminal
answer.

Make `apply` block until the transaction reaches a terminal outcome and gate
that wait on what happened, never on a timer, so an agent never has to sleep or
poll. When the application dies, fail the transaction in flight, report the
application as stopped or crashed, and never relaunch it on the daemon's own
initiative.

Redefine all classes of a transaction in one `redefineClasses` call from the
connector, then call `Hotswapper.onHotswap` with whether the redefinition
really succeeded. Keep the daemon the only redefiner: never enable
HotswapAgent's own file-watching delivery or a plugin that reloads on its own.
Report the classification of an apply (`hmr`, `hot-reload`, `restart`) from
what happened, not from what was predicted.

Keep the daemon passive on the browser: a refresh goes through Flow's
`BrowserLiveReload` channel from the connector, and `apply` never waits for a
browser. Report only what the loop knows, such as whether a reload was sent.

Where Flow already decides something — whether the dev bundle is stale, how a
theme or a redefined class is refreshed — use Flow's own code path instead of a
parallel tracker. Compile an apply's change-set with javac or the
`compiler:compile` goal, never through Maven's `compile` phase, and never
assume the daemon is the only process running Flow's frontend tasks in the
project. See `guidelines/dev-loop.md`.

Read a setting that steers the daemon or the application from the daemon's own
system properties or environment, which are fixed when the daemon is spawned,
and say wherever the setting is documented that changing it takes a `shutdown`
first. A value that has to change between launches of a running daemon is a
command option, like `start --jvm-args`. See `guidelines/dev-loop.md`.

Make the loop the only thing that restarts, redeploys or reloads the
application. When adding or changing a runtime, switch off its own watcher,
scanner or auto-redeploy for the loop's run, and never run a plugin's `dev`
goal. See `guidelines/dev-loop.md`.

Do not work out from the poms what only Maven can decide — whether a profile is
active, what a module inherits from a parent outside the checkout, a plugin's
effective configuration. Read it from what the build recorded, such as the
`model.properties` that `DevLoopBuildExtension` writes. A value read from a pom
needs a fallback for when it is inherited instead. See
`guidelines/dev-loop.md`.

Report a change as live only when it is. When the running JVM cannot take a
change, escalate to a restart or fail the apply with the phase and the reason,
and when the loop cannot tell, restart rather than claim success. See
`guidelines/dev-loop.md`.

Change user-facing CLI behavior in the bash and PowerShell launchers and in the
`vaadin-devloop` skill in the same pull request, and keep the usage text of the
two launchers the same word for word.

Write an end-to-end test of the loop once, in
`flow-tests/test-devloop/test-devloop-support`, so that every fixture runs it,
and put a test in a single fixture only when it is about that fixture's
runtime. A fixture whose runtime genuinely cannot answer a shared IT excludes
it in its pom, and checks the same thing another way in a test of its own where
the runtime allows. See `guidelines/dev-loop.md`.

## Javadoc

Do not add `@since` tags. What to write in Javadoc, and how to document a
wrapped browser API, is covered by `guidelines/documenting.md`.

## Testing

Write the tests that should pass first. If they expose problems in the
implementation, fix the implementation — do not rewrite the tests to match a
broken implementation.

Analyze why a test fails, code does not compile, or a build breaks, before
changing anything. Do not start rewriting code.

Keep the unit test count minimal — add only the essential cases.

Assert concrete outputs, not just "not null". Verify JSON structure and content
for serialization, and cover the edge cases that the change actually
introduces.

Assert the observable outcome — DOM state, response, emitted event, public API
result — not how it is produced. A test must fail when the behavior breaks and
keep passing through a refactor that preserves it.

Test the logic of the code under change, not framework behavior that is already
covered elsewhere.

Static-import the test helpers and call them unqualified —
`assertEquals(…)`, not `Assertions.assertEquals(…)`, and `mock(…)`, not
`Mockito.mock(…)`. This covers the JUnit assertions, Hamcrest `assertThat`
and its matchers, and the Mockito core methods (`mock`, `when`, `verify`,
`spy`, `doReturn`, …) that Sonar flags with `java:S8924`. All JUnit 5 tests
already follow this; leave the remaining JUnit 4 tests until they are migrated.
Keep a call qualified only when the test class declares or inherits a method
with the same name, which hides the static import — TestBench browser tests
inherit `assertEquals(WebElement, WebElement)`, so they keep
`Assertions.assertEquals(…)`.

Add an integration test only when the behavior needs a browser and a server
round trip; client-only logic belongs in the client-side tests in
`flow-client/src/test/frontend/` (run with `npm test` in `flow-client`). Before
adding an integration test view or class, look for an existing one that
exercises the same area and extend it. Put a new one in the module
[flow-tests/README.md](flow-tests/README.md) selects — `flow-tests/test-default/`
for the default configuration. Exercise both the happy path and the error
branch.

Check a change to client-side routing or history against back, forward and a
multi-step `history.go(-n)`; proceeding and cancelling a postponed navigation;
a reload while a navigation is postponed; two navigations before the server
answers; a URL with a query string and a fragment; and both router modes,
React Router in `flow-tests/test-default/` and vaadin-router in
`flow-tests/test-vaadin-router/`. See `guidelines/testing.md`.

In an integration test, wait for the expected state with `waitUntil(...)` or
`waitForElementPresent(...)` after an action that updates the page
asynchronously — a server round trip, a React or Lit re-render, a `setTimeout`
or `requestAnimationFrame` — instead of asserting right away, and never use a
fixed `Thread.sleep` to wait for a state the test can poll for. When an
assertion becomes a wait, catch `TimeoutException` and fail with the message
and the expected and actual values. Call `checkLogsForErrors()` right after
each step that could log a browser error, not only at the end of the test.

Debug a failing integration test with Playwright before guessing. Look at what
the browser is actually doing.

Check the cases that already exist — including the ones you added earlier in
the same change — before adding a test, and extend one instead of adding a
near-duplicate. Two cases that differ only in the direction of the same
comparison (one parameter too many, one too few) are one case.

Do not add tests for behavior you did not change. When a change only replaces
the implementation behind an existing API, the tests that already cover it are
what proves it still works.

Test the class the test class is named after. When the assertions are about
what a collaborator does, the case belongs in that collaborator's test class.

Make a value that only has to differ look arbitrary. A byte-exact copy of real
data reads as a contract that the code does not have.

When changing the setup of an existing test, keep every case it already
covered. Replacing a mock or a fixture must not drop assertions that still
apply.

When a test checks an exception or log message, or a `toString()` that is
only part of what the case is about, assert that it contains the parts that
matter, such as the class name and the offending value, not the exact wording.
A test whose subject is the `toString()` itself, like the `toString` cases of
the signal tests, asserts the exact output.

Do not add a test whose only subject is the wording of an exception or log
message, even when the change rewords it. Test the behavior around it, such as
what is thrown and what is kept or skipped, and assert message parts only as
the rule above says. When building the message is the feature, as in
`PendingJavaScriptInvocationUtilTest`, check each part it must contain.

Do not add a test that only pins the value of a constant. Test that a returned
collection is unmodifiable only when the API makes it so on purpose, so that
callers cannot change the state behind it.

Add a test for a code convention, such as visibility or serializability, only
when breaking the convention breaks something, such as serialization or the
public API. `ClassesSerializableTest`, `NoSharedSignalsInApiTest`,
`InitParametersTest` and `TableColumnTest.spanMethodsAreDeclaredByAPublicType`
are such tests. Leave other conventions to review.

Do not depend on JVM defaults such as locale, time zone or charset. Set them
explicitly, or pick a value that differs from the default, so the case cannot
pass without exercising the code.

Build the state a case needs directly. Setup that writes a file, deletes it and
writes it again through another path hides what the case is about.

## Code Style

Run `mvn spotless:apply` before every commit.

Names and comments describe how the code works and why, not what changed from a
previous version.

Use Java text blocks for multi-line strings instead of string concatenation.

Delete code that cannot run: no null check for a value that is never null, no
production-mode check in a class that only runs in development, and no special
case for input the general path already handles — compare against empty content
instead of special-casing a missing file.

If a reviewer has to ask why a check is there, it either needs a comment that
says why, or it does not need to exist.

Reach the UI through the component (`getUI()`) or through an event that
provides it, such as `AttachEvent`. Use `UI.getCurrent()` only in code that
has no component instance available. See `guidelines/architecture.md`.

Do not use the `nodeId` of an element as a stable identifier that has to hold
before attach or across a detach — it is `-1` until the node is attached. When
you need one, use an identifier that does not depend on attachment, such as a
UUID. See `guidelines/architecture.md`.

## Commit & PR Hygiene

The commit message format, the shape of a pull request description and what to
check before opening a PR live in
[`.claude/skills/commit-and-pr/SKILL.md`](.claude/skills/commit-and-pr/SKILL.md).
Read it before committing or opening a pull request.

Keep a pull request to one increment. When a follow-up — a second entry point,
converting the existing call sites — is a behavior change of its own, open it
on top of the branch under review instead of growing that branch.

Backport a change to every minor version from the one it has to reach up to
`main`, not only to that one, so that a fix never disappears when an
application upgrades to a newer minor or major. For example, with `main` at
25.5, to get a fix into 24.4 also add the `target/` labels for 24.10, 24.9 and
every other 24.x minor down to 24.4, and for 25.4, 25.3 and every other 25.x
minor down to 25.0.
