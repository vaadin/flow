# `vaadin-dev` reference

Detail behind [SKILL.md](SKILL.md). Read the section you need.

## Reading `apply`

```
hmr: 1 resource(s) copied, pushed 1 stylesheet(s) in place    ← CSS, pushed into the open page
hmr: 2 theme file(s) pushed in place                          ← theme CSS, pushed; no reload
hmr: 1 frontend file(s) served live, browser reloaded         ← index.html or a theme asset
hmr: 3 frontend file(s), applied by Vite (dev server up:57231)
                                                              ← Vite mode: Vite applied them on save
hot-reload: redefineClasses(1); onHotswap completed=true      ← Java, hot-swapped, UI refreshed
  → live, but no Vaadin component was redefined ...            ← bytes are live; the page still shows the old render
compiling → runtime → restarting → Stable                     ← app restarted; reload the page
restarting → Stable                                           ← restarted with nothing compiled
restart: classpath changed (removed h2-2.3.232.jar)           ← a pom edit; a JVM cannot be given a new classpath
restart: frontend changed (dev bundle rebuild)                ← a bundled frontend edit; the restart rebuilds
restart: 2 frontend file(s) removed (dev bundle rebuild)
restart: theme.json changed (dev bundle rebuild)
restart: frontend imports changed (MyView): @JsModule and friends are read at startup (dev bundle rebuild)
restart: new class with frontend imports (MyWidget): @JsModule and friends are read at startup (dev bundle rebuild)
no changes   (../shared-lib/pom.xml changed; nothing to recompile or restart)
                                                              ← the pom edit was seen; the app is stable
compiling → Failed
  Foo.java:51:53  error: cannot find method bar() in class Foo
  shared-lib/Bar.java:12:9  error: ...   ← a file outside this module is named by its module
  → check the name, or add the missing member/import          ← fix, re-apply; app keeps last good bytes
app log: 1 error(s) since the change; see target/devloop/app.log
  There was an exception while trying to navigate              ← the change is live and the app threw
frontend → Failed                                             ← Vite mode: a TypeScript error
dev server: [vite] Internal server error: Transform failed with 1 error: | [PARSE_ERROR] Unexpected token | src/main/frontend/greeting.ts:1:26
                                                              ← what and where, without opening the log
```

A change-set that mixes Java with a stylesheet prints **both** lines, `hmr:` then
`hot-reload:`, in the order the legs ran. Only the `hmr:` line answers for the stylesheet.

A `no changes (... pom.xml changed; nothing to recompile or restart)` line is a *positive*
answer, not a shrug: the pom edit was noticed, Maven re-resolved, and neither any module's
compile classpath nor the app's runtime classpath moved — so the running app is already what the
poms describe. A bare `no changes` with no parenthesis means nothing was examined at all.

A `→ live, but no Vaadin component was redefined` line means the redefine worked and Flow had
nothing to refresh: `onHotswap` re-creates components and route targets, and a Grid's cells were
rendered on the server and pushed once. The change is real — interact with the view (anything
that refreshes the data provider) or reload the page to see it. Do not re-apply; there is
nothing left to compile.

In **Vite mode** a TypeScript or JavaScript compile error reaches you as a `frontend → Failed`
with `dev server:` under it, and `apply` exits `1`. Vite compiles a module when something
requests it, so `apply` asks it — fetching each changed file the way the browser would — rather
than waiting to overhear a complaint in the log. That answer does not depend on whether a page
is open or happened to re-fetch, so a broken module is reported every time and never as a clean
`Stable`. This is the one failure the daemon reports without escalating — a restart cannot
compile a broken module. Fix the file and re-apply — the next apply is clean, because the dev
server is asked again and serves the fixed file. A Java edit that arrived in the same
change-set is already live; the dev server's error is about the frontend half.

An `app log:` line means the app logged an error while the change went live — the bytes are
live, the code did something wrong. `Stable` with this line under it is not a green result:
read the error before reporting the change as working. `status` shows the same for errors
logged since the last apply, which is where a failure that only appears when someone uses
the app turns up.

`--json` gives `outcome`, `classification`, `changeSet`, `diagnostics[]`
(`file`/`line`/`column`/`message`/`hint`), `logErrors[]`, `timings`, `nextAction`, and a field
per leg: `actionsTaken` for the redefine, `resourcePush` for the push.

`status --json` gives `app`, `modules`, `daemon` and `transaction`. With no daemon running,
`status` spawns none: `app.state` is `stopped`, and `daemon`, `modules` and `transaction` are
`null`, as are `app.owner`, `app.mode` and `app.frontend`. Check `daemon` for `null` before
reading into it.

## Which edits need a page reload

| Edit | Browser |
|---|---|
| CSS/icons under `META-INF/resources/` | updates in place, **no reload** |
| Java in a **component/view** class (method bodies, string literals, most view code) | updates in place, **no reload** |
| Java in a **plain class** (formatter, mapper, helper) called from a renderer | live immediately, but already-rendered output keeps its old values — `apply` says so and tells you to interact with the view or reload |
| Structural Java — a new field, a new method, a new inner class — in an ordinary class | on a **JetBrains Runtime** enhanced class redefinition takes it like a method body: hot-swapped in place, **no reload**. On a stock JDK the JVM rejects the redefine, so `apply` **restarts** and names the reason |
| Structural Java in a Spring bean, a Spring Data repository or any other proxied type | the live proxy was generated from the old shape, so `apply` **restarts** whatever the JVM → **reload the page** |
| A JPA entity's mapping, or adding `@Entity` to a class | never hot-reloads; Hibernate fixes its metamodel and schema at startup, so `apply` escalates to a restart |
| `application.properties`, or any resource outside `META-INF/resources/`, `static/`, `public/` and `resources/` | read while the app started and never re-read, so copying it changes nothing — `apply` **restarts** |
| A deleted `src/main/resources/` file | the copy under `target/classes` is removed too, or the app would go on serving it; a public one then **reloads the page**, a startup one **restarts** |
| `src/main/frontend/themes/<theme>/**.css` | pushed in place, **no reload** — `apply` combines the theme and sends it |
| `src/main/frontend/index.html`, theme assets (images, fonts) | already served from disk; `apply` **reloads the page** |
| Any other `src/main/frontend/` file — `.ts`, `.tsx`, `.js`, `.css`, `theme.json` | in **dev-bundle mode** only a Vite build can fold it into the bundle, so `apply` **restarts**, and the restart rebuilds the bundle (slow — tens of seconds). In **Vite mode** Vite applied it when you saved; `apply` says so and does nothing — unless Vite could not compile it, in which case `apply` **fails** and quotes what Vite said |
| A deleted `src/main/frontend/` file | same as an edit: restart in dev-bundle mode, nothing in Vite mode |
| `src/main/frontend/generated/` | never in the change-set; the build owns it |
| `package.json`, `vite.config.ts`, `tsconfig.json` at the project root | **not tracked** — they need `npm install` or a Vite restart, so edit them and run `restart`, not `apply` |
| Java or CSS in a sibling library module | same as the application's — `changeSet` shows it as `../<module>/...` |
| A sibling module's new route, `@JsModule` or `@NpmPackage` | read at startup — needs `restart`, not `apply` |
| Adding, changing or removing `@JsModule`, `@JavaScript`, `@CssImport`, `@NpmPackage` or `@Theme` on a Java class | the class redefines cleanly, but those are read by the build — they go into `generated-flow-imports.js` at startup and reach the browser through a bundle chunk. `apply` **restarts** rather than reporting a hot-reload that is not live. `@StyleSheet` is the exception: it is live already, no restart |
| A `pom.xml` anywhere in the reactor | the next `apply` re-resolves through Maven (a few seconds), then **recompiles whole** every module whose compile classpath moved — so removing a dependency the code still uses `Failed`s with real diagnostics instead of breaking at runtime. If the **app's** classpath moved (a dependency added or removed) it also **restarts** and names what moved. A pom edit that changes neither stays `no changes`. A pom that does not resolve fails the apply and names the artifact |

## Verifying in the browser

First, whether to look at all: only a change with a visual surface earns a browser, as the
shared file's step 5 says. Then use whatever browser automation this agent already has — a
Playwright or browser MCP server, a built-in browser tool, a headless Playwright/Selenium
script, or the browser tests the project itself already runs. Any of them is preferred over the
others only by convenience; none of them is required, and **building a new browser harness for
one change costs more than the change** — extend an existing `*BrowserTest`/`*IT` class instead,
or take the no-browser answer below and say that is what you did. The rules are the same
whichever tool it is:

- **Navigate before the first `apply`, then keep the page open across applies.** CSS pushes and
  Java hot-swaps land in an already-open page; re-navigating hides what you are testing. Reload
  only after a restart. An `apply` run with no page open reports the stylesheet copied rather
  than pushed — the change is on the classpath, but nothing was told about it.
- **The first snapshot after navigating is usually empty** — Vaadin renders client-side. Wait
  for a known element or re-snapshot before asserting.
- **CSS: assert computed style**, not screenshots —
  `getComputedStyle(document.querySelector('.app-name')).fontSize`
- **Java: assert the rendered DOM** — component text is in the light DOM:
  `[...document.querySelectorAll('vaadin-button')].map(b => b.textContent.trim())`
- Read the browser console after a change (a `/favicon.ico` 404 is normal noise).
- Dev mode injects Vaadin's dev-tools/Copilot toolbar — ignore those nodes, never assert on them.

With no browser at hand, `curl http://localhost:8080` only proves the app serves the shell —
say so rather than reporting the UI as verified, and fall back to `./mvnw test` for the parts a
test can cover.

## WAR projects (a servlet container)

A WAR has no main class, and the servlet container that runs it is a build plugin
rather than a dependency — so the daemon starts it by running the project's own
run goal (`jetty:run`) in the build's JVM. Everything above is unchanged: the same
commands, the same exit codes, the same change-set rules. Once started,
`status` names the runtime it chose, e.g. `runtime=jetty-ee10`.

What is different is worth knowing:

- **Nothing in the pom needs changing.** The plugin's rescanner (`<scan>`) and its
  `<deployMode>` would both fight the loop — a rescanner redeploys the webapp
  underneath an `apply` that has already succeeded, and a forked deploy mode makes
  the app a grandchild of the daemon, losing its exit code. Maven gives a pom's
  `<configuration>` precedence over the `-D` settings the daemon passes, so the
  daemon overrides them through a build extension for its own run instead. You will
  see a line like `[vaadin-dev] jetty-ee10-maven-plugin: using <scan>0</scan> for
  this run (the pom says <scan>2</scan>)` in the app log. Your pom is not modified.
- **A restart costs more**, because it is a Maven invocation rather than a bare
  JVM launch. Edits that hot-swap are unaffected and still land in a second or
  two; edits that escalate take longer than they would in a Spring Boot project.
- **`src/main/webapp` is not tracked.** A servlet container serves it straight off
  disk, so an edit there is already live — but `apply` will not mention it or
  reload the page, and a `WEB-INF/web.xml` edit needs a `restart` you have to ask
  for. Static files under `src/main/resources/META-INF/resources` are tracked
  normally, and that is where a modern Vaadin WAR keeps them.
- **There is no Spring**, so nothing has built a proxy from a class's old shape:
  a structural edit is limited only by what the JVM itself accepts, which on a
  JetBrains Runtime is most of them.

## When it goes wrong

- `compiling → Failed` — diagnostics name file, line, column. Fix and re-apply.
- `frontend-down` — Vite stopped answering: `restart`.
- `dev server: [vite] ...` — Vite refused to compile the change. Fix the file it names and
  re-apply; do not `restart`, which cannot compile a broken module either.
- `resource notify:` or `frontend notify:` — the app did not take the push. It is the same
  answer whether or not Java was in the same change-set: a redefine that worked says nothing
  about a stylesheet the page never got. Check `status` — the app may have died mid-apply.
- App failed to start (a taken port, a bad config) → `start` exits `1` and names the reason
  from the app's own log, with the tail printed under it; `status` repeats the reason. The
  whole log is the target application's `target/devloop/app.log`. Daemon wedged → every
  command, `status` included, exits `70` and says the recorded daemon "is running but not
  answering"; `shutdown` does not stop it, so kill the pid it names, then `start` spawns a fresh
  one. Where the pid's start time cannot be read (a `ps` without `-o`, as in Git Bash or
  busybox), a pid that does not answer may be one an unrelated process reused, so its record is
  removed instead, with a note naming the pid. `status` and `ping` then report no daemon, while
  `apply`, `start` and `shutdown` exit `70` with `daemon did not come up` if it really is a
  wedged daemon: kill the pid from the note, then retry.
- Every command reports a fresh daemon (`up=0s`), or `status` reports no daemon running, with
  the app `stopped`, and `vaadin-dev` says the recorded daemon "left its handshake behind" —
  something outside the loop is killing the processes each command created, so the daemon and
  the application it owns die with the command that started them and the loop never holds
  across two commands. On POSIX the daemon
  is spawned into a session of its own for exactly this reason, and that is defeated only where
  neither `setsid` nor `perl` exists; on Windows a runner whose job object closes over the
  command takes the daemon with it whichever launcher ran. Where it happens, `start` the app
  from a shell that stays open for as long as the loop is needed, and run `apply` from another.
- `cannot tell how to start this application` - the daemon found no entry point (no
  `Start-Class`, no `@SpringBootApplication`, no `public static void main`) and no server
  plugin it knows in the pom. Build the module once so there is compiled output to look at,
  or name the answer: `-Dvaadin.dev.mainClass=<class>` or
  `-Dvaadin.dev.runtime=<main|jetty-ee10|jetty-ee11|wildfly|tomee|payara|payara-micro|liberty|cargo>`.
- `this project does not depend on the dev-loop daemon` — the application's `pom.xml` is
  missing `com.vaadin:vaadin-dev` (declare it `<optional>true</optional>`, as a generated
  starter does).
- Hot-swap coverage depends on the JVM: only a JetBrains Runtime gets enhanced class
  redefinition, so on a stock JDK more edits escalate to a restart. Nothing is wrong when they
  do — the restart is the honest answer. `target/devloop/daemon.log` names the JVM that was
  chosen and what it cost; runtimes are looked for under `~/.jdks` and `~/.vaadin/jdk` (where
  the Vaadin plugins for IntelliJ IDEA, VS Code and Eclipse install one), then `JAVA_HOME` and
  `JDK_HOME`, and `-Dvaadin.dev.javaHome=<dir>` names one directly.

## Environment

```
VAADIN_DEV_HOME          a directory holding flow-devloop-daemon.jar, for an air-gapped setup.
                         Otherwise the jar is resolved once from the project's own dependencies
                         and the answer cached under target/devloop/
VAADIN_DEV_APP           the application to act on; the --app option wins over it
-Dvaadin.dev.frontend    the frontend folder, when it is neither what the build recorded
                         nor src/main/frontend or frontend/ (a daemon option, so it goes
                         in VAADIN_DEV_DAEMON_OPTS). `apply` prints the folder it settled
                         on, and where it got it, into target/devloop/daemon.log
VAADIN_DEV_PROGRESS      auto (default) | never | always
VAADIN_DEV_DAEMON_OPTS   JVM options for the daemon, e.g. -Dvaadin.frontend.hotdeploy=true,
                         -Dvaadin.dev.idleSeconds=60, -Dvaadin.dev.reactorRoot=<dir>,
                         -Dvaadin.dev.modules=<dirs>, -Dvaadin.dev.maven=<path>,
                         -Dvaadin.dev.mavenArgs=<args>, -Dvaadin.dev.mainClass=<class>,
                         -Dvaadin.dev.runtime=<main|jetty-ee10|jetty-ee11|wildfly|tomee|payara|payara-micro|liberty|cargo>,
                         -Dvaadin.dev.daemonJar=<path>,
                         -Dvaadin.dev.jvmArgs=<flags> (see below).
                         Read ONLY when a daemon is spawned: a daemon that is already
                         running ignores it, so `shutdown` first when changing a value.
                         Every vaadin.* and spring.* property is passed on to the
                         application JVM.
```

## Passing properties to the application

The application is launched with no program arguments, so `--spring.profiles.active=dev`
has nowhere to go. Pass it as a daemon property instead, and shut the daemon down first
so the new value is actually read:

```
.vaadin/vaadin-dev shutdown
VAADIN_DEV_DAEMON_OPTS="-Dspring.profiles.active=dev" .vaadin/vaadin-dev start
```

Every `spring.*` property works this way, not just the profile. Three exceptions the loop
sets itself and will not forward: `spring.devtools.restart.enabled`,
`vaadin.launch-browser`, `vaadin.devloop.classes`.

A property set here lives as long as the daemon and appears in no file, so it is for
steering one local run. If a profile is what the project normally runs under,
`spring.profiles.active` in `application.properties` is the better answer and needs none
of this.

Plain environment variables work the same way: the application inherits the environment of
the shell whose command spawned the daemon, so `PORT=8092 .vaadin/vaadin-dev start` is only
seen by a daemon that `start` spawns. Against a running daemon, `shutdown` first, or pass the
setting as a property instead: `start --jvm-args "-Dserver.port=8092"`.

JVM flags (`--add-exports`, `-Xmx`, `-XX:...`) are not properties; pass them to `start` or
`restart` with `--jvm-args`. No `shutdown` is needed, and they reach the application JVM
alone, after the loop's own flags:

```
.vaadin/vaadin-dev restart --jvm-args "-Xmx2g --add-exports java.base/jdk.internal.misc=ALL-UNNAMED"
```

The daemon keeps them for every later restart, including one an `apply` escalates to, until
the next `--jvm-args` (`--jvm-args ""` clears them). The launch output shows what the app
got: the `flags:` line, or for an embedded server (`jetty-ee10`, `jetty-ee11`) the
`MAVEN_OPTS=` line under it. Where only the environment can be set, `-Dvaadin.dev.jvmArgs=<flags>` in
`VAADIN_DEV_DAEMON_OPTS` does the same, but that variable is split on spaces, quotes or not,
so join several with `|` and use the `=` form:
`-Dvaadin.dev.jvmArgs=-Xmx2g|--add-exports=java.base/jdk.internal.misc=ALL-UNNAMED`.

`JDK_JAVA_OPTIONS` also works, but it reaches the daemon and every Maven run too, and a bad
value surfaces only as "could not resolve flow-devloop-daemon". `JAVA_TOOL_OPTIONS` takes
only the `=` form of `--add-exports`.

`.vaadin/vaadin-dev --help` lists the rest, including the `redefine <a.b.C,...>` diagnostic.

## Also

- The target application's `./mvnw test` for unit + UI tests. Update a test the change
  actually broke — its assertion is the behaviour you replaced — and say that you did. Leave
  the rest alone: a test suite rewritten around a one-line edit is scope nobody asked for.
- Every MCP server named here is **preferred, never required**. The loop runs on the `vaadin-dev`
  CLI and nothing else; a missing server changes which fallback you take, never whether the work
  can be done. Take the fallback, and say which one you used.
- For Vaadin API and docs, in order of preference: a **Vaadin MCP server**
  (`search_vaadin_docs`, `get_component_java_api`, `get_component_styling`,
  `get_theme_css_properties`); else vaadin.com/docs for the version in the application's
  `pom.xml`; else the sources, pulled once with `./mvnw -q dependency:sources` and read like any
  other source. Prefer theme CSS properties (`--vaadin-*`, `--aura-*`) over hard-coded values.
  This covers a test framework's API too. Unpacking jars out of `~/.m2` and reading `javap`
  output is the **last** resort, not the first: one method name at a time, it spends minutes on
  what a docs query or a sources jar answers at once.
- Browser verification wants a browser automation tool, and nothing installs one for you: a
  Playwright MCP server (or your agent's equivalent) alongside the Vaadin docs server is the
  smoothest setup, and *Verifying in the browser* above says what to do with neither.
