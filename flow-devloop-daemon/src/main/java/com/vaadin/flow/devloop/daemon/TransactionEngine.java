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
package com.vaadin.flow.devloop.daemon;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The transaction: one logical source change carried through to a stable
 * running app. It is the spine — state, diagnostics and the agent API all hang
 * off it.
 * <p>
 * Two rules make "what is the state of my last change?" answerable:
 * <ul>
 * <li><b>At most one in flight.</b> Concurrent transactions would make the
 * question unanswerable.</li>
 * <li><b>Supersede, don't queue.</b> A new apply cancels the in-flight one and
 * proceeds with the accumulated change-set, because only the latest bytes on
 * disk matter. The superseded caller still gets a terminal answer.</li>
 * </ul>
 * P2 implements the compile leg. The runtime leg lands in P3; until then a
 * successful compile escalates straight to a restart when the app is running,
 * which is the honest way to make the change live with only P1+P2 machinery.
 * <p>
 * For internal use only. May be renamed or removed in a future release.
 */
final class TransactionEngine {

    enum Outcome {
        /** Change is live and consistent. The success an agent waits on. */
        STABLE(0),
        /** Compiled, but nothing is running to apply it to. */
        COMPILED(0),
        /** Nothing changed on disk since the last apply. */
        NO_CHANGES(0),
        /** Could not complete; reason names the phase. */
        FAILED(1),
        /** Cancelled by a newer apply. */
        SUPERSEDED(4);

        final int exitCode;

        Outcome(int exitCode) {
            this.exitCode = exitCode;
        }

        String label() {
            return switch (this) {
            case STABLE -> "Stable";
            case COMPILED -> "compiled";
            case NO_CHANGES -> "no changes";
            case FAILED -> "Failed";
            case SUPERSEDED -> "Failed(superseded)";
            };
        }
    }

    /** Everything a transaction carries, per the design. */
    static final class Transaction {
        final int id;
        volatile List<String> changeSet = List.of();
        volatile String state = "pending";
        volatile Outcome outcome;
        volatile String reason = "";
        volatile String classification = "none";
        volatile String nextAction = "";
        volatile List<Compile.Message> diagnostics = List.of();
        volatile List<String> classes = List.of();
        volatile boolean superseded;
        volatile int duplicates;
        volatile String hotswapDetail = "";
        /**
         * What the resource push reported. Kept apart from
         * {@link #hotswapDetail}: the redefine runs after the push, so one
         * shared field would report only the later leg.
         */
        volatile String pushDetail = "";
        volatile String escalation = "";
        volatile int resources;
        /** Classpath copies removed because their source is gone. */
        volatile int resourcesRemoved;
        /**
         * Class files removed because the source that produced them is gone.
         */
        volatile int classesRemoved;
        volatile String frontend = "";
        /** Frontend files this change touched, however they were handled. */
        volatile int frontendFiles;
        /**
         * Theme folders pushed into the open page. One push re-bundles a whole
         * theme, so editing three stylesheets in one theme is one push - which
         * is why this is not a file count and must not be rendered or
         * subtracted as one; see {@link #themeFiles}.
         */
        volatile int themePushed;
        /**
         * Theme stylesheets in this change-set, the count a reader expects
         * behind "theme file(s) pushed". Distinct from {@link #themePushed},
         * which counts the folders those files live in.
         */
        volatile int themeFiles;
        /**
         * Frontend files served from disk that a page reload was actually sent
         * for. Zero means no {@code RELOAD} went out, so nothing may claim a
         * reload happened.
         */
        volatile int servedLive;
        /**
         * Which frontend the app is running: {@code vite}, {@code dev-bundle}.
         */
        volatile String frontendMode = "";
        /** What the app logged while this change was going live. */
        volatile List<String> logErrors = List.of();
        /**
         * Dev-server errors the log already held when this apply started.
         * <p>
         * Every other leg makes its change during the apply, so anything older
         * belongs to what came before and {@code mark()} drops it. Vite does
         * not: it compiles on save, which is before the apply, so its errors
         * are always older than the window and would be dropped along with them
         * - leaving apply to report a clean Stable over a file the browser is
         * refusing to load. For a frontend change the window has to start at
         * the previous apply instead, and this is that carry-over.
         */
        volatile List<String> carriedLogErrors = List.of();

        /**
         * What the dev server said when asked to serve this change's frontend
         * files, if it refused one. Null when it served them all, when there
         * was nothing to ask about, or when the app could not be asked.
         */
        volatile String devServerRefusal;

        /**
         * Whether the dev server actually answered about this change. Told
         * apart from {@link #devServerRefusal} being null because "it served
         * every file" and "nobody could be asked" are opposite answers: the
         * first one overrules the log, the second one has to trust it.
         */
        volatile boolean devServerAsked;

        /**
         * The checker's verdict on the project as this apply read it: its
         * report, or null when it says the project type-checks. Read from the
         * log rather than asked for, because nothing serves it - but a verdict,
         * not a sighting, so an error the developer has since fixed cannot fail
         * this apply.
         */
        volatile String checkerFailure;
        long detectMs;
        long compileMs;
        long runtimeMs;
        long totalMs;

        Transaction(int id) {
            this.id = id;
        }

        String json() {
            List<String> diag = diagnostics.stream().map(Compile.Message::json)
                    .toList();
            return "{\"transaction\":\"tx#" + id + "\",\"outcome\":\""
                    + outcome.name().toLowerCase() + "\",\"classification\":\""
                    + classification + "\",\"reason\":\"" + Json.escape(reason)
                    + "\",\"changeSet\":" + Json.strings(changeSet)
                    + ",\"classes\":" + Json.strings(classes)
                    + ",\"diagnostics\":" + Json.array(diag)
                    + ",\"actionsTaken\":\"" + Json.escape(hotswapDetail)
                    + "\",\"resourcePush\":\"" + Json.escape(pushDetail)
                    + "\",\"escalation\":"
                    + (escalation.isEmpty() ? "null"
                            : "\"" + Json.escape(escalation) + "\"")
                    + ",\"duplicateClassCopies\":" + duplicates
                    + ",\"resources\":" + resources + ",\"resourcesRemoved\":"
                    + resourcesRemoved + ",\"classesRemoved\":" + classesRemoved
                    + ",\"frontend\":\"" + Json.escape(frontend)
                    + "\",\"frontendFiles\":" + frontendFiles
                    + ",\"themePushed\":" + themePushed + ",\"frontendMode\":\""
                    + Json.escape(frontendMode)
                    // The internal separator never leaves the daemon: a control
                    // character in a JSON string is legal but nothing a reader
                    // or a jq expression expects.
                    + "\",\"logErrors\":"
                    + Json.strings(logErrors.stream()
                            .map(line -> line.replace(AppLog.SEGMENT, " | "))
                            .toList())
                    + ",\"timings\":{\"detectMs\":" + detectMs
                    + ",\"compileMs\":" + compileMs + ",\"runtimeMs\":"
                    + runtimeMs + ",\"totalMs\":" + totalMs
                    + "},\"nextAction\":\"" + Json.escape(nextAction) + "\"}";
        }

        String summary() {
            return "tx#" + id + " " + outcome.label()
                    + (reason.isEmpty() ? "" : " (" + reason + ")");
        }
    }

    /**
     * How long an apply follows the app's log after a redefine the JVM
     * accepted. Logging is asynchronous to the call that caused it, so
     * returning the instant the connector replies can read an empty log and
     * call a broken app stable. Long enough for a stack trace on another thread
     * to land, short enough to stay well under the compile it is added to;
     * {@code 0} turns it off.
     */
    private static final long ERROR_SETTLE_MILLIS = Long
            .getLong("vaadin.dev.errorSettleMillis", 400L);

    /** How many paths the change-set line spells out before counting. */
    private static final int PATHS_SHOWN = 5;

    private final Launch launch;
    private final AppProcess app;
    private final AtomicInteger ids = new AtomicInteger();
    /**
     * Shared with the launch, whose Maven runs write the same
     * {@code target/classes}; see {@link Launch#compileLock()}.
     */
    private final ReentrantLock compileLock;
    /**
     * Serializes the whole body of {@link #apply}, not just the javac call.
     * <p>
     * Superseding a transaction lets a newer apply take over, but the
     * superseded one keeps running until its next {@code bailIfSuperseded}
     * check - and the first of those is well past the Maven re-resolve and the
     * change baseline. Each client connection runs on its own virtual thread,
     * so two applies (an agent and a developer) would otherwise resolve Maven
     * and re-seed the compile concurrently: two reactors compiling into one
     * {@code
     * target/classes}, both rewriting every module's {@code cp.txt}/{@code
     * cp.stamp} so a read can see a half-written classpath, and the loser
     * baselining against the winner's fresh {@code Compile} and then reporting
     * a real edit as "no changes". Fair, so applies run in arrival order; the
     * superseded one bails at once when it finally acquires it.
     */
    private final ReentrantLock applyLock = new ReentrantLock(true);

    /**
     * Built from the resolved module set rather than at construction, because
     * resolving it runs Maven and the daemon must be answering on its socket
     * long before that finishes. Rebuilt when the module set changes.
     */
    private volatile Compile compile;

    private volatile Connector connector;
    private volatile Transaction inFlight;
    private volatile Transaction last;

    TransactionEngine(Launch launch, AppProcess app) {
        this.launch = launch;
        this.app = app;
        this.compileLock = launch != null ? launch.compileLock()
                : new ReentrantLock(true);
    }

    /**
     * The compile leg for the current module set, seeded the moment it is
     * built, so an untouched project reports "no changes" on its first apply. A
     * changed module set - someone edited a pom - starts a new baseline rather
     * than carrying stamps that describe a different build.
     */
    private Compile compileFor(Launch.Project project, Launch.Log log) {
        return compileFor(project, log, app.launchSnapshot());
    }

    /**
     * The compile leg for the current module set, as
     * {@link #compileFor(Launch.Project, Launch.Log)}, with a new one seeded
     * from the given launch snapshot rather than from the running process's.
     *
     * @param launched
     *            the snapshot of the launch whose application is running, or
     *            empty when none is
     */
    private Compile compileFor(Launch.Project project, Launch.Log log,
            Optional<Compile.Snapshot> launched) {
        Compile current = compile;
        if (current != null && current.modules().equals(project.modules())) {
            return current;
        }
        if (current != null) {
            log.line("module set changed; re-seeding the change baseline");
        }
        // The outgoing baseline is handed over so the classpath each module
        // was compiled against survives the hand-off: a module set changes
        // only because the application gained or lost a reactor dependency,
        // and that is the very move the compile leg has to see.
        Compile fresh = Compile.configured(project, current, launch);
        log.line("compiler: " + fresh.compiler().label());
        // A baseline built while the app is already running must not swallow
        // an edit made since it was launched - that is exactly the "start,
        // edit, first apply" sequence, and answering "no changes" to it is the
        // bug the frontend leg exists to fix. So it is seeded from what the
        // launch stamped, not from the disk as it is now. With no app running
        // there is nothing to be behind: starting it re-seeds through
        // onConnector.
        launched.ifPresentOrElse(fresh::seedFromDisk, fresh::seedFromDisk);
        // Said once per baseline rather than per apply: "why did apply not see
        // my edit?" is answerable from daemon.log only if the folder the daemon
        // decided on is written down somewhere.
        fresh.frontend().root().ifPresentOrElse(
                root -> log.line("frontend folder: " + root + " (from "
                        + fresh.frontend().source().label + ")"),
                () -> log.line(
                        "frontend folder: none found; frontend edits are not tracked"));
        compile = fresh;
        return fresh;
    }

    /**
     * The change-set, named and then counted, in the shape
     * {@code 2 file(s): a, b}. Truncated past {@link #PATHS_SHOWN} so a
     * wide-reaching change stays one line; the count still gives the size.
     */
    private static String describeChangeSet(List<String> changeSet) {
        String shown = String.join(", ",
                changeSet.subList(0, Math.min(PATHS_SHOWN, changeSet.size())));
        if (changeSet.size() > PATHS_SHOWN) {
            shown += " and " + (changeSet.size() - PATHS_SHOWN) + " more";
        }
        return changeSet.size() + " file(s): " + shown;
    }

    private static String pomsChanged(List<String> poms) {
        if (poms.isEmpty()) {
            return "the build changed";
        }
        return poms.size() <= 2 ? String.join(" and ", poms) + " changed"
                : poms.size() + " poms changed";
    }

    /**
     * The scanned change-set plus sources forced by a classpath change, without
     * duplicates and in the same order the scan would have produced.
     */
    private static Compile.Changes merge(Compile.Changes changes,
            List<Path> forced) {
        List<Path> modified = new ArrayList<>(changes.modified());
        forced.stream().filter(path -> !modified.contains(path))
                .forEach(modified::add);
        modified.sort(java.util.Comparator.naturalOrder());
        return new Compile.Changes(modified, changes.deleted());
    }

    Optional<Transaction> lastTransaction() {
        return Optional.ofNullable(last);
    }

    Optional<Transaction> current() {
        Transaction tx = inFlight;
        return tx != null && tx.outcome == null ? Optional.of(tx)
                : Optional.empty();
    }

    /**
     * Commits pending edits and blocks until the transaction is terminal. The
     * wait is on real state — a compile finishing, a restart registering —
     * never on a timer.
     */
    Transaction apply(Launch.Log log, boolean allowRestart) {
        Transaction tx = new Transaction(ids.incrementAndGet());
        long started = System.nanoTime();

        synchronized (this) {
            // The same monitor {@link #finish} completes under, so a
            // transaction is either marked before it answers - and then answers
            // "superseded" - or has already answered and is left alone.
            Transaction previous = inFlight;
            if (previous != null && previous.outcome == null) {
                previous.superseded = true;
                log.line("superseding tx#" + previous.id);
            }
            inFlight = tx;
        }

        // Held across the whole body so no two applies touch Maven or the
        // compile baseline at once; see the field. Acquired after the
        // supersession above so a running apply already knows it lost before
        // this one takes over.
        applyLock.lock();
        try {
            // A newer apply may have superseded this one while it waited for
            // the
            // lock, or the apply it superseded may have finished the work this
            // change-set needed - either way, bail before starting Maven.
            if (bailIfSuperseded(tx, started)) {
                return tx;
            }
            // Resolved before anything is scanned: which modules are in the
            // loop
            // is what decides where the change-set is even looked for.
            long resolutionsBefore = launch.resolutions();
            Launch.Project project = launch.project(log);
            // Whether a pom actually moved during this apply. Without it, an
            // apply
            // that spent ten seconds re-resolving reports the same bare "no
            // changes" as one that did nothing at all - and the reader cannot
            // tell
            // that the pom edit was seen and deliberately needed no action.
            boolean reresolved = launch.resolutions() != resolutionsBefore;
            Optional<String> resolutionError = launch.resolutionError();
            if (resolutionError.isPresent()) {
                return finish(tx, Outcome.FAILED,
                        "classpath: " + resolutionError.get(), "none",
                        "check the Maven build", started);
            }
            compileFor(project, log);

            long detectStart = System.nanoTime();
            Compile.Changes changes = compile.stale();
            // A pom edit changes no source file, so the scan above cannot see
            // that a module no longer compiles. Whichever module's classpath
            // moved is recompiled whole - that is the only way the error
            // becomes
            // a diagnostic instead of a ClassNotFoundException at runtime, or
            // nothing at all until the next full build.
            List<Path> forced = compile.classpathForced(project);
            if (!forced.isEmpty()) {
                log.line(
                        "classpath changed for "
                                + String.join(", ",
                                        compile.classpathChangedModules(
                                                project))
                                + "; recompiling " + forced.size()
                                + " source(s)");
                changes = merge(changes, forced);
            }
            Compile.ResourceChanges staleResources = compile.staleResources();
            Compile.FrontendChanges frontendChanges = compile.staleFrontend();
            tx.detectMs = (System.nanoTime() - detectStart) / 1_000_000;
            tx.changeSet = new ArrayList<>(changes.modified().stream()
                    .map(compile::relative).toList());
            changes.deleted().forEach(path -> tx.changeSet
                    .add(compile.relative(path) + " (deleted)"));
            staleResources.copies()
                    .forEach(path -> tx.changeSet.add(compile.relative(path)));
            staleResources.removals().forEach(path -> tx.changeSet
                    .add(compile.relative(path) + " (deleted)"));
            frontendChanges.modified()
                    .forEach(path -> tx.changeSet.add(compile.relative(path)));
            frontendChanges.deleted().forEach(path -> tx.changeSet
                    .add(compile.relative(path) + " (deleted)"));

            // A pom edit touches no source file, so the scan above cannot see
            // it -
            // but it does change what the app would be launched with, and a JVM
            // cannot be told a new class path. Comparing against what the
            // running
            // app was actually launched with is the only honest test, and the
            // only
            // one that stays quiet when a pom edit leaves the classpath alone.
            Optional<String> drift = app.state() == AppProcess.State.RUNNING
                    ? launch.classpathDrift()
                    : Optional.empty();
            drift.ifPresent(detail -> {
                tx.changeSet.add("classpath: " + detail);
                log.line("classpath changed (" + detail
                        + "); only a restart can apply that");
            });

            // Named rather than only counted: when an apply does not do
            // what was expected, the first thing to check is whether the file
            // that was edited is in the set at all. Printed here, ahead of
            // both legs, because a resource-only change returns before the
            // compile below and is just as worth naming.
            if (!tx.changeSet.isEmpty()) {
                log.line("change-set: " + describeChangeSet(tx.changeSet));
            }

            // From here on, whatever the app logs belongs to this change. Read
            // past what is already there rather than blaming it on this apply.
            //
            // With one exception, taken before the window closes: a dev server
            // compiles on save, so its complaint about a file in this very
            // change-set is already in the log and would be dropped as
            // somebody else's - and its checker type-checks on save too, a
            // moment later. Only frontend errors, and only when a frontend
            // file actually changed, so nothing else is carried across.
            if (!frontendChanges.isEmpty()) {
                tx.carriedLogErrors = app.watch().map(AppLog.Watch::errors)
                        .orElse(List.of()).stream()
                        .filter(AppLog::frontendError).toList();
            }
            app.watch().ifPresent(AppLog.Watch::mark);

            // The resource leg. Runs first because a Java change may also need
            // fresh resources on the classpath, and it is the whole transaction
            // when nothing else changed.
            if (!staleResources.isEmpty()) {
                tx.state = "frontend";
                try {
                    compile.copyResources(staleResources.copies());
                    tx.resources = staleResources.copies().size();
                    // The copy is what the application reads, so a deletion
                    // that leaves it behind deletes nothing: the file goes on
                    // being served until the next full Maven build.
                    tx.resourcesRemoved = compile
                            .removeResourceCopies(staleResources.removals())
                            .size();
                    log.line("resources: copied " + tx.resources
                            + " to the classpath"
                            + (tx.resourcesRemoved > 0
                                    ? ", removed " + tx.resourcesRemoved
                                    : ""));
                } catch (java.io.IOException e) {
                    return finish(tx, Outcome.FAILED,
                            "resource copy: " + e.getMessage(), "none",
                            "check file permissions under target/classes",
                            started);
                }
                // The copy is not the same as the change being live. Everything
                // outside the public resource roots was read while the app was
                // starting - application.properties above all - and the running
                // JVM will not read it again, so reporting Stable here would be
                // a green answer over values the app is not using.
                if (!staleResources.startup().isEmpty()) {
                    String reason = resourceEscalation(
                            staleResources.startup());
                    escalate(tx, reason);
                    log.line("resources: " + reason
                            + "; only a restart can apply that");
                }
            }

            // The frontend leg decides; it does not act. Which mode the app is
            // in is what the whole decision turns on, and only the app can say,
            // so the probe happens once here and is reused by every leg below.
            String probe = probeFrontend(tx);
            Frontend.Plan plan = compile.frontend().plan(
                    frontendChanges.modified(), frontendChanges.deleted(),
                    isVite(tx, probe, log));
            tx.frontendFiles = plan.size();
            tx.frontendMode = plan.hasWork()
                    ? (plan.vite() ? "vite" : "dev-bundle")
                    : "";
            // Asked before the plan is described, not after: the line
            // below says what became of these files, and "Vite applied them on
            // save" is not true of one Vite refused to compile.
            askDevServer(plan, tx, log);
            if (plan.hasWork()) {
                describeFrontend(plan, tx, log);
            }
            if (!plan.escalation().isEmpty()) {
                // Only a Vite build folds a frontend file into the dev bundle,
                // and that runs at startup - so the restart is not a fallback
                // here, it is the mechanism.
                escalate(tx, plan.escalation());
            }

            if (!changes.deleted().isEmpty()) {
                try {
                    // The .class is what a restart would load the removed type
                    // back from, so leaving it there deletes nothing: the route
                    // goes on answering and the bean goes on being found until
                    // the next full Maven build.
                    compileLock.lock();
                    try {
                        tx.classesRemoved = compile
                                .removeClassArtifacts(changes.deleted()).size();
                    } finally {
                        compileLock.unlock();
                    }
                } catch (java.io.IOException e) {
                    return finish(tx, Outcome.FAILED,
                            "class removal: " + e.getMessage(), "none",
                            "check file permissions under target/classes",
                            started);
                }
                // One of the escalation legs, and the one no mechanism short of
                // a restart can apply: a JVM cannot un-define a class it has
                // loaded, so whatever else this change-set carries, the removed
                // type is still live until the application starts again.
                String reason = sourceEscalation(changes.deleted());
                escalate(tx, reason);
                log.line("sources: " + reason + "; removed " + tx.classesRemoved
                        + " class file(s); only a restart can apply that");
            }

            if (changes.isEmpty() && drift.isEmpty() && tx.escalation.isEmpty()
                    && (!staleResources.isEmpty() || plan.hasWork())) {
                // Reached only with the escalation empty, so there are no
                // startup-only resources left to account for here.
                return finishFrontendOnly(tx, log, staleResources.live(), plan,
                        started);
            }
            if (!staleResources.live().isEmpty()) {
                // Java and resources in one change-set: push the resources too,
                // otherwise the CSS half of the edit would sit on the classpath
                // unseen until something reloaded the page.
                Optional<String> failure = pushResources(tx,
                        staleResources.live(), log);
                if (failure.isPresent()) {
                    if (tx.escalation.isEmpty()) {
                        // The push is the mechanism here, so a push that did
                        // not land means the change is not on the page - the
                        // same failure the frontend-only leg reports, and it
                        // must not be hidden by a Java redefine that went on to
                        // succeed.
                        return finish(tx, Outcome.FAILED, failure.get(), "hmr",
                                "see target/devloop/app.log", started);
                    }
                    // A restart is already coming, and it re-reads the
                    // classpath and reloads the page, so what the push could
                    // not do the restart does.
                    log.line(failure.get() + "; the restart applies it");
                }
            }
            if (tx.escalation.isEmpty()) {
                // Skipped when a restart is coming: it re-reads every frontend
                // file anyway, and pushing first would put a stylesheet on a
                // page that is about to be reloaded.
                if (!notifyFrontend(plan, tx, log)) {
                    return finish(tx, Outcome.FAILED,
                            "frontend notify: no reply", "hmr",
                            "see target/devloop/app.log", started);
                }
            }

            if (changes.isEmpty() && drift.isEmpty()
                    && tx.escalation.isEmpty()) {
                // "No changes" is about the disk, and on its own it reads as
                // "all
                // is well" - which it is not when the app is not running at
                // all.
                // A crashed app is exactly where this lands after a pom edit
                // the
                // restart could not survive, and a bare "no changes" there is a
                // green answer over a dead application.
                return finish(tx, Outcome.NO_CHANGES,
                        reresolved
                                ? pomsChanged(launch.changedPoms())
                                        + "; nothing to recompile or restart"
                                : "",
                        "none", switch (app.state()) {
                        case RUNNING -> "edit a source file, then apply";
                        case CRASHED -> "the app is not running; "
                                + "vaadin-dev status says why";
                        default -> "vaadin-dev start";
                        }, started);
            }
            if (bailIfSuperseded(tx, started)) {
                return tx;
            }

            // What the redefine below hands the application, for the backend
            // to record once it has been taken.
            Compile.Result compiled = new Compile.Result(true, List.of(),
                    List.of(), 0);
            if (!changes.modified().isEmpty()) {
                tx.state = "compiling";

                Compile.Result result;
                compileLock.lock();
                try {
                    // Re-check after queuing: a newer apply may have taken over
                    // while we waited, and its change-set already includes
                    // ours.
                    if (bailIfSuperseded(tx, started)) {
                        return tx;
                    }
                    result = compile.compile(changes.modified(), project);
                } finally {
                    compileLock.unlock();
                }
                tx.compileMs = result.millis();

                if (!result.success()) {
                    tx.diagnostics = result.errors();
                    return finish(tx, Outcome.FAILED, "compile", "none",
                            result.errors().isEmpty() ? "fix the compile error"
                                    : result.errors().get(0).hint()
                                            .orElse("fix the compile error"),
                            started);
                }
                tx.classes = result.writtenClasses();
                compiled = result;
                // A source added now may go live without a restart, and the
                // next launch has to know of it to clean up its class should
                // it be gone by then.
                launch.recordCompiledSources(changes.modified());
                if (!result.removedClasses().isEmpty()) {
                    // The deletion leg's reasoning, for a class the compile
                    // took away from a source that is still there - a nested
                    // class taken out, say.
                    String reason = classEscalation(result.removedClasses());
                    escalate(tx, reason);
                    log.line("compile: " + reason
                            + "; only a restart can apply that");
                }
                if (bailIfSuperseded(tx, started)) {
                    return tx;
                }
            }

            // A drifted classpath cannot be redefined away: the running JVM
            // would
            // keep the dependencies it was started with whatever the bytes say.
            // So the runtime leg is skipped rather than attempted and undone.
            drift.ifPresent(detail -> escalate(tx,
                    "classpath changed (" + detail + ")"));

            // A compile that changed no class - an edit to whitespace or a
            // comment, or a Maven rebuild that wrote the same bytecode - leaves
            // nothing to redefine, and a restart would load exactly what is
            // already running. Anything else in the change-set that needs a
            // restart has escalated by now, and then this does not apply.
            if (!changes.modified().isEmpty() && tx.classes.isEmpty()
                    && tx.escalation.isEmpty()
                    && app.state() == AppProcess.State.RUNNING) {
                compile.markSourcesApplied(changes.modified(), compiled);
                Optional<String> broken = devServerFailure(tx);
                if (broken.isPresent()) {
                    return finish(tx, Outcome.FAILED,
                            "dev server: " + detail(broken.get()), "hmr",
                            DEV_SERVER_NEXT_ACTION, started);
                }
                return finish(tx, Outcome.STABLE, "", "unchanged", "", started);
            }

            // --- runtime leg: attempt the atomic redefine, escalate if it
            // cannot
            // stick. What actually happened is the authoritative answer; static
            // prediction is only ever a hint.
            // An escalation already decided this cannot be redefined away -
            // a drifted classpath, or a frontend change only a rebuild can
            // fold in. Redefining first would report "hot-reload" and return
            // Stable over a change that is not live, which is the one answer
            // this daemon must never give.
            Connector connector = this.connector;
            if (tx.escalation.isEmpty()
                    && app.state() == AppProcess.State.RUNNING
                    && connector != null && connector.isOpen()
                    && !tx.classes.isEmpty()) {
                long runtimeStart = System.nanoTime();
                tx.state = "runtime";
                Optional<String> reply = connector.command(
                        "REDEFINE " + String.join(",", tx.classes), 60);
                tx.runtimeMs = (System.nanoTime() - runtimeStart) / 1_000_000;

                if (reply.isEmpty()) {
                    log.line("app did not answer the redefine; escalating");
                } else {
                    Map<String, String> fields = Connector.fields(reply.get());
                    tx.duplicates = parseInt(fields.get("dupes"));
                    if ("OK".equals(fields.get("status"))) {
                        // Per class rather than per source: a class added to a
                        // file the application has always had is still a class
                        // it has never had. Answered from the snapshot taken
                        // when the application was launched, so it does not
                        // matter that this apply has already written to the
                        // classpath by now.
                        Optional<String> blocker = blockedReason(fields,
                                compile.classesUnknownToTheApp(tx.classes));
                        if (blocker.isEmpty()) {
                            // What the JVM accepted, the app still has to run.
                            blocker = loggedFailure(tx, log);
                        }
                        if (blocker.isEmpty()) {
                            // These sources are now live in the JVM, so the
                            // next
                            // apply should not offer them again.
                            compile.markSourcesApplied(changes.modified(),
                                    compiled);
                            // The Java half held; the dev server says the
                            // frontend half of the same change did not. Not an
                            // escalation - a restart cannot compile a broken
                            // module - so the apply fails with what the dev
                            // server said instead of claiming Stable.
                            Optional<String> broken = devServerFailure(tx);
                            if (broken.isPresent()) {
                                return finish(tx, Outcome.FAILED,
                                        "dev server: " + detail(broken.get()),
                                        "hmr", DEV_SERVER_NEXT_ACTION, started);
                            }
                            tx.hotswapDetail = "redefineClasses("
                                    + fields.getOrDefault("redefined", "0")
                                    + "); onHotswap completed="
                                    + fields.getOrDefault("completed", "?");
                            return finish(tx, Outcome.STABLE, "", "hot-reload",
                                    visibilityAdvice(fields), started);
                        }
                        log.line("redefine applied but " + blocker.get()
                                + "; escalating to restart");
                        escalate(tx, blocker.get());
                    } else {
                        String detail = fields.getOrDefault("message",
                                reply.get());
                        log.line("redefine rejected: " + detail
                                + "; escalating to restart");
                        escalate(tx, detail);
                    }
                }
            }

            if (!allowRestart || app.state() != AppProcess.State.RUNNING) {
                String next = app.state() == AppProcess.State.RUNNING
                        ? "run apply without --no-restart to make it live"
                        : "vaadin-dev start";
                if (drift.isPresent()) {
                    next = app.state() == AppProcess.State.RUNNING
                            ? "the app is still running the old classpath; "
                                    + "apply without --no-restart, or restart it"
                            : "vaadin-dev start";
                }
                return finish(tx, Outcome.COMPILED, "", "compile-only", next,
                        started);
            }

            // P2 has no redefine yet, so every change escalates. P3 attempts an
            // atomic redefine first and only escalates when the JVM refuses.
            tx.state = "restarting";
            log.line("restarting");
            long runtimeStart = System.nanoTime();
            app.stop();
            AppProcess.Startup startup;
            try {
                startup = app.start(log, "apply");
            } catch (java.io.IOException e) {
                tx.runtimeMs = (System.nanoTime() - runtimeStart) / 1_000_000;
                return finish(tx, Outcome.FAILED, "restart: " + e.getMessage(),
                        "restart", "check target/devloop/app.log", started);
            }
            tx.runtimeMs = (System.nanoTime() - runtimeStart) / 1_000_000;
            if (!startup.ok()) {
                // The tail goes to whoever is watching; the reason already
                // names
                // the cause, so --json stays a single parseable object.
                startup.detail().forEach(log::line);
                return finish(tx, Outcome.FAILED,
                        "restart: " + startup.message(), "restart",
                        "check target/devloop/app.log", started);
            }
            return finish(tx, Outcome.STABLE, "", "restart", "", started);
        } catch (RuntimeException e) {
            return finish(tx, Outcome.FAILED, "internal: " + e, "none",
                    "see daemon.log", started);
        } finally {
            applyLock.unlock();
        }
    }

    /**
     * Records one more reason this change-set cannot go live, keeping the ones
     * already recorded.
     * <p>
     * A single change-set can fail to redefine for several independent reasons
     * at once - a startup-only resource, a deleted source and a drifted
     * classpath - and each is a separate thing the reader may need to act on.
     * Assigning would leave only whichever leg ran last; joining names the
     * whole truth in the one {@code restart:} line the report prints and the
     * one {@code escalation} field an agent reads.
     */
    private static void escalate(Transaction tx, String reason) {
        if (reason == null || reason.isEmpty()) {
            return;
        }
        tx.escalation = tx.escalation.isEmpty() ? reason
                : tx.escalation + "; " + reason;
    }

    /**
     * Why a resource change cannot be made live in the running application.
     * <p>
     * The file is named when it is the only one, because
     * "application.properties changed" is the whole explanation and a count is
     * not.
     */
    private static String resourceEscalation(Compile.Changes startup) {
        String what;
        if (startup.modified().isEmpty()) {
            what = named(startup.deleted(), "removed");
        } else if (startup.deleted().isEmpty()) {
            what = named(startup.modified(), "changed");
        } else {
            what = startup.size() + " resource(s) changed or removed";
        }
        return what + " (read only while the app starts)";
    }

    /**
     * Why a deleted source cannot be made live in the running application.
     * <p>
     * The file is named when it is the only one, for the same reason a resource
     * is: "OrderView.java deleted" is the whole explanation and a count is not.
     */
    private static String classEscalation(List<String> removed) {
        String what = removed.size() == 1 ? removed.get(0) + " removed"
                : removed.size() + " class(es) removed";
        return what + " (a loaded class cannot be un-defined)";
    }

    private String sourceEscalation(List<Path> deleted) {
        String what = deleted.size() == 1
                ? compile.relative(deleted.get(0)) + " deleted"
                : deleted.size() + " source(s) deleted";
        return what + " (a loaded class cannot be un-defined)";
    }

    /**
     * {@code application.properties changed}, or {@code 3 resource(s) changed}.
     */
    private static String named(List<Path> paths, String verb) {
        Path only = paths.size() == 1 ? paths.get(0).getFileName() : null;
        return (only != null ? only.toString() : paths.size() + " resource(s)")
                + " " + verb;
    }

    /**
     * Asks the app about its frontend, once per apply.
     * <p>
     * Hoisted out of the fast path because the answer decides what the frontend
     * leg does long before that path is reached, and asking twice would cost a
     * second round-trip to learn the same thing.
     *
     * @return the {@code frontend=} field, or {@code unknown} when there is no
     *         app to ask
     */
    private String probeFrontend(Transaction tx) {
        Connector active = this.connector;
        if (app.state() != AppProcess.State.RUNNING || active == null
                || !active.isOpen()) {
            return "unknown";
        }
        Map<String, String> fields = active
                .command("FRONTEND " + compile.frontend().root()
                        .map(Path::toString).orElse(""), 10)
                .map(Connector::fields).orElse(Map.of());
        tx.frontend = fields.getOrDefault("frontend", "unknown");
        return fields.getOrDefault("mode", "") + " "
                + fields.getOrDefault("frontend", "unknown");
    }

    /**
     * Whether Vite is what applied a frontend edit.
     * <p>
     * The app's own mode and a live probe of the dev server can disagree - the
     * mode was read at registration, the probe is measured now - and the probe
     * wins, because a dev server that is answering is applying edits whatever
     * the configuration said.
     */
    private boolean isVite(Transaction tx, String probe, Launch.Log log) {
        String status = tx.frontend;
        boolean byProbe = status.startsWith("up:")
                || status.startsWith("starting(");
        boolean byMode = probe.startsWith("DEVELOPMENT_FRONTEND_LIVERELOAD");
        if (status.startsWith("no-dev-server(") && byMode) {
            log.line("frontend: the app reports mode="
                    + "DEVELOPMENT_FRONTEND_LIVERELOAD but no dev server is"
                    + " running; treating it as a dev bundle");
            return false;
        }
        if (byProbe && !byMode && !probe.isBlank()) {
            log.line("frontend: the app reports a dev bundle but the dev server"
                    + " answers " + status + "; trusting the dev server");
        }
        return byProbe;
    }

    /** The one line that says what was found and what will happen to it. */
    private void describeFrontend(Frontend.Plan plan, Transaction tx,
            Launch.Log log) {
        String where = plan.vite() ? "Vite " + tx.frontend : "dev bundle";
        String consequence;
        if (plan.vite() && tx.devServerRefusal != null) {
            consequence = "the dev server refused one of them";
        } else if (plan.vite()) {
            consequence = "Vite applied them on save";
        } else if (!plan.escalation().isEmpty()) {
            consequence = "a restart rebuilds the bundle";
        } else if (plan.servedLive().isEmpty()) {
            consequence = "pushed into the open page";
        } else if (plan.themeCss().isEmpty()) {
            consequence = "served from the frontend folder; reloading the page";
        } else {
            consequence = "pushed, and the page reloaded for the rest";
        }
        log.line("frontend: " + plan.size() + " file(s) changed (" + where
                + "); " + consequence);
    }

    /**
     * A change with no Java in it: never a restart. The frontend leg is blocked
     * rather than hung when Vite is down, so the agent gets a terminal answer
     * either way.
     */
    private Transaction finishFrontendOnly(Transaction tx, Launch.Log log,
            Compile.Changes resources, Frontend.Plan plan, long started) {
        Connector active = this.connector;
        if (app.state() != AppProcess.State.RUNNING || active == null
                || !active.isOpen()) {
            return finish(tx, Outcome.COMPILED, "", "hmr",
                    app.state() == AppProcess.State.RUNNING ? ""
                            : "vaadin-dev start",
                    started);
        }

        String frontend = tx.frontend;
        if (frontend.startsWith("down")) {
            return finish(tx, Outcome.FAILED,
                    "frontend-down: the Vite dev server is not answering on "
                            + frontend.substring(frontend.indexOf(':') + 1),
                    "hmr", "restart the app to bring the dev server back",
                    started);
        }

        long runtimeStart = System.nanoTime();
        Optional<String> failure = pushResources(tx, resources, log);
        if (failure.isPresent()) {
            tx.runtimeMs = (System.nanoTime() - runtimeStart) / 1_000_000;
            return finish(tx, Outcome.FAILED, failure.get(), "hmr",
                    "see target/devloop/app.log", started);
        }
        if (!notifyFrontend(plan, tx, log)) {
            tx.runtimeMs = (System.nanoTime() - runtimeStart) / 1_000_000;
            return finish(tx, Outcome.FAILED, "frontend notify: no reply",
                    "hmr", "see target/devloop/app.log", started);
        }
        tx.runtimeMs = (System.nanoTime() - runtimeStart) / 1_000_000;
        // A push the daemon performed itself is done when the connector
        // answers, so there is nothing to wait for: a stylesheet cannot break a
        // class, and this leg spends no time settling.
        //
        // Vite is the exception. It compiles in its own process, and a
        // TypeScript error surfaces when the browser fetches the module - which
        // is after the save that triggered the HMR push, not before. Returning
        // the instant the probe answers reads an empty log and calls a broken
        // file Stable, which is the same mistake the redefine leg settles to
        // avoid.
        app.watch().ifPresent(watching -> {
            tx.logErrors = plan.vite() ? watching.settle(ERROR_SETTLE_MILLIS)
                    : watching.errors();
            tx.checkerFailure = watching.checkerFailure().orElse(null);
        });
        Optional<String> broken = devServerFailure(tx);
        if (broken.isPresent()) {
            return finish(tx, Outcome.FAILED,
                    "dev server: " + detail(broken.get()), "hmr",
                    DEV_SERVER_NEXT_ACTION, started);
        }
        return finish(tx, Outcome.STABLE, "", "hmr", "", started);
    }

    /**
     * Gets the frontend half of a change in front of the browser: theme
     * stylesheets pushed as text, everything the server already serves from
     * disk covered by one reload.
     * <p>
     * In Vite mode this does nothing at all, deliberately - Vite pushed the
     * change when the file was saved, and a reload on top of that would throw
     * away the state its hot update preserved.
     *
     * @return {@code false} only when the app was asked and did not answer
     */
    private boolean notifyFrontend(Frontend.Plan plan, Transaction tx,
            Launch.Log log) {
        Connector active = this.connector;
        if (!plan.hasWork() || plan.vite() || active == null
                || !active.isOpen()) {
            // Nothing to do, but the bytes are accounted for either way: Vite
            // already applied them, so offering them again would be a lie -
            // unless it would, because Vite refused to compile them.
            if (mayMarkApplied(tx)) {
                markFrontendApplied(plan);
            }
            return true;
        }
        if (!plan.themeCss().isEmpty()) {
            Optional<String> reply = active
                    .command("THEME " + join(plan.themeCss()), 30);
            if (reply.isEmpty()) {
                return false;
            }
            if (!reply.get().startsWith("OK")) {
                log.line("theme push: " + reply.get());
                return false;
            }
            tx.themePushed = parseInt(
                    Connector.fields(reply.get()).get("pushed"));
            // The files a reader expects behind "theme file(s) pushed", set
            // only
            // now that the push has actually landed - and kept apart from the
            // folder count above, since three stylesheets in one theme are one
            // push but three files.
            tx.themeFiles = plan.themeCss().size();
        }
        if (!plan.servedLive().isEmpty()) {
            // index.html and theme assets are read from the frontend folder per
            // request, so the bytes are already right and only the open page is
            // stale.
            Optional<String> reply = active.command("RELOAD", 30);
            if (reply.isEmpty() || !reply.get().startsWith("OK")) {
                return false;
            }
            // A reload was actually sent, so the served-live clause may now
            // name
            // the files it covered - and only now, so it never claims a reload
            // that did not happen.
            tx.servedLive = plan.servedLive().size();
        }
        if (mayMarkApplied(tx)) {
            markFrontendApplied(plan);
        }
        return true;
    }

    /**
     * Whether these frontend bytes may be written off as live.
     * <p>
     * A file the dev server refused is not, however the leg above went: the
     * page is still loading the last version that compiled. Marking it anyway
     * is what made the apply after a refused one report {@code no changes} -
     * the file was accounted for, so nothing was left to notice - which is the
     * same green answer over a broken module, one apply later.
     */
    private boolean mayMarkApplied(Transaction tx) {
        return tx.devServerRefusal == null;
    }

    /**
     * Asks the dev server to serve every frontend file in this change, and
     * remembers what it said if it refused one.
     * <p>
     * Vite compiles a module when something requests it, not when {@code apply}
     * runs. So whether its complaint lands in the log while the daemon is
     * watching depends on whether a browser happened to re-fetch the module
     * during those few hundred milliseconds - and a page already showing the
     * error overlay does not re-fetch at all. The report then sits in the log
     * from an earlier window, this window is silent, and the apply reports a
     * clean {@code Stable} over a file the page cannot load. Asking turns that
     * race into a question with an answer, and one that is right in both
     * directions: the dev server refuses the module while it is broken and
     * serves it once it is fixed, so nothing has to remember a stale verdict.
     * <p>
     * Only in Vite mode. A dev bundle was built before the app started, so
     * there is no dev server to ask - and no on-demand compile to be wrong
     * about.
     * <p>
     * Silence is not a refusal. An app too old to know the command, one whose
     * connector cannot answer, or a dev server that is unreachable all leave
     * this unset, and the verdict falls back to what the log says - which is
     * what it was before.
     */
    private void askDevServer(Frontend.Plan plan, Transaction tx,
            Launch.Log log) {
        Connector active = this.connector;
        if (!plan.vite() || active == null || !active.isOpen()) {
            return;
        }
        List<Path> modules = new ArrayList<>();
        modules.addAll(plan.themeCss());
        modules.addAll(plan.servedLive());
        modules.addAll(plan.bundled());
        if (modules.isEmpty()) {
            return;
        }
        Optional<String> reply = active
                .command("FRONTEND_CHECK " + joinFiles(modules), 30);
        if (reply.isEmpty() || !reply.get().startsWith("OK")) {
            // Empty means the connector did not answer inside the backstop; an
            // ERR means the app could not conclude - a timeout, a reset, a dev
            // server that just went down. Either way devServerAsked stays
            // false,
            // so the verdict falls back to the log rather than reading an
            // inconclusive check as "served every file".
            return;
        }
        Map<String, String> fields = Connector.fields(reply.get());
        // Recorded even when nothing was refused, and that is the load-bearing
        // half: it is what lets a clean answer overrule a log that still holds
        // the report from before the file was fixed.
        tx.devServerAsked = true;
        if (parseInt(fields.get("refused")) == 0) {
            return;
        }
        String file = fields.getOrDefault("file", "a frontend file");
        // Compacted by the same rule a report read out of the log gets: the
        // whole message came back, and most of a Vite report is a source
        // excerpt and a caret diagram the reader already has in the editor.
        String report = AppLog.report(List.of(
                fields.getOrDefault("message", "").split(AppLog.SEGMENT, -1)));
        tx.devServerRefusal = report.isEmpty()
                ? file + AppLog.SEGMENT + "the dev server would not compile it"
                : file + AppLog.SEGMENT + report;
        // Said plainly rather than left to the verdict line: a restart is the
        // usual answer to "not live", and it is the wrong one here - nothing
        // but an edit to the file can make this compile.
        log.line("dev server refused " + file
                + "; only fixing the file can apply that");
    }

    private void markFrontendApplied(Frontend.Plan plan) {
        List<Path> applied = new ArrayList<>();
        applied.addAll(plan.themeCss());
        applied.addAll(plan.servedLive());
        applied.addAll(plan.bundled());
        compile.markFrontendNotified(
                new Compile.FrontendChanges(applied, plan.deleted()));
    }

    private static String join(List<Path> paths) {
        return paths.stream().map(Path::toString)
                .collect(java.util.stream.Collectors.joining(","));
    }

    /**
     * The file list for {@code FRONTEND_CHECK}, joined with the unit separator
     * rather than a comma. A comma is a legal character in a Unix path, so one
     * in a filename would reach the app as two files it cannot resolve -
     * undercounting the check and missing a refusal on that file. The unit
     * separator cannot occur in a path, and matches what
     * {@code DevLoopRedefiner.frontendCheck} splits the argument on.
     */
    private static String joinFiles(List<Path> paths) {
        return paths.stream().map(Path::toString)
                .collect(java.util.stream.Collectors.joining(AppLog.SEGMENT));
    }

    /**
     * Tells the app about changed resources and records that the browser has
     * now seen them, which is what keeps the next apply quiet.
     */
    private Optional<String> notifyResources(List<Path> resources,
            Launch.Log log) {
        Connector active = this.connector;
        if (active == null || !active.isOpen()) {
            return Optional.empty();
        }
        String paths = resources.stream().map(Path::toString)
                .collect(java.util.stream.Collectors.joining(","));
        Optional<String> reply = active.command("RESOURCES " + paths, 30);
        if (reply.isPresent() && reply.get().startsWith("OK")) {
            compile.markResourcesNotified(resources);
        } else if (reply.isPresent()) {
            log.line("resource notify: " + reply.get());
        }
        return reply;
    }

    /**
     * The resource leg's runtime half: what the app has to be told once the
     * classpath is right, and whether it took it.
     * <p>
     * Shared by both legs on purpose. The same push failing must mean the same
     * thing whether or not a {@code .java} file happened to be in the
     * change-set with it - a Java redefine that succeeds says nothing about a
     * stylesheet the page never received, and a leg that discarded these
     * replies would report {@code Stable} over exactly that.
     *
     * @return why this failed, or empty when the app took it all - including
     *         when there is no app to tell, which is not a failure but the
     *         {@code compiled} answer arrived at further down
     */
    private Optional<String> pushResources(Transaction tx,
            Compile.Changes resources, Launch.Log log) {
        Connector active = this.connector;
        if (resources.isEmpty() || active == null || !active.isOpen()) {
            return Optional.empty();
        }
        if (!resources.modified().isEmpty()) {
            Optional<String> reply = notifyResources(resources.modified(), log);
            if (reply.isEmpty() || !reply.get().startsWith("OK")) {
                return Optional
                        .of("resource notify: " + reply.orElse("no reply"));
            }
            Map<String, String> fields = Connector.fields(reply.get());
            int pushed = parseInt(fields.get("pushed"));
            tx.pushDetail = pushed > 0
                    ? "pushed " + pushed + " stylesheet(s) in place"
                    : "true".equals(fields.get("browserReload"))
                            ? "browser reload requested"
                            : "no browser connected";
        }
        if (!notifyRemovedResources(resources.deleted(), log)) {
            return Optional.of("resource notify: the app did not answer for "
                    + resources.deleted().size() + " removed file(s)");
        }
        return Optional.empty();
    }

    /**
     * Tells the app about resources whose classpath copy has just been removed.
     * <p>
     * The same {@code RESOURCES} command an edit uses, and deliberately a
     * separate call from the edits: Flow is told the resource changed either
     * way - {@code Hotswapper.onHotswap} folds created, modified and deleted
     * into one set - but what takes the file off the open page depends on what
     * it was. A deleted stylesheet is pushed as empty content, which removes
     * it; anything else has nothing to push, so the app answers
     * {@code pushed=0} and reloads instead. Batched together with an edit that
     * <em>was</em> pushed, that reload would not happen.
     *
     * @return {@code false} only when the app was asked and did not answer
     */
    private boolean notifyRemovedResources(List<Path> removed, Launch.Log log) {
        if (removed.isEmpty()) {
            return true;
        }
        Connector active = this.connector;
        if (active == null || !active.isOpen()) {
            // Nothing to tell, and nothing acted on: the next apply offers
            // these again, and the restart that brings the app back re-seeds
            // the inventory anyway.
            return true;
        }
        Optional<String> reply = active.command("RESOURCES " + join(removed),
                30);
        if (reply.isEmpty() || !reply.get().startsWith("OK")) {
            log.line("resource notify: " + reply.orElse("no reply"));
            return false;
        }
        compile.forgetResources(removed);
        return true;
    }

    /**
     * Called when the in-app connector of a launch has registered.
     *
     * @param connector
     *            the registered connector, or {@code null} to clear it
     * @param launched
     *            what the registering launch was spawned with - taken from its
     *            own run, since the current one can already be gone or replaced
     *            by the time this is handled
     */
    void onConnector(Connector connector, Compile.Snapshot launched) {
        this.connector = connector;
        if (connector == null) {
            return;
        }
        Compile current = compile;
        if (current == null) {
            // Built here rather than left to the first apply, which is what
            // this baseline used to wait for. "What the application started
            // with" is only true of the disk at this moment: a compile leg
            // built at the first apply instead seeds itself from a disk that
            // has moved on, and a source added in between is then recorded as
            // one the application has always had. Reported as a new
            // @Component that hot-reloaded, and - when something else had
            // already compiled it - as no change at all.
            //
            // Only from a classpath that is already resolved: this is the
            // registration connection being answered, and it must not wait on
            // Maven. A project that is mid-resolve leaves the baseline to the
            // first apply, exactly as before.
            //
            // Seeded by compileFor as it is built, from the same launch
            // snapshot the seed below would use.
            if (launch != null) {
                launch.projectIfResolved()
                        .ifPresent(project -> compileFor(project, launch.log(),
                                Optional.of(launched)));
            }
            return;
        }
        // An app that has just registered is running what it was launched
        // with, which is not what is on disk now: this is handled a moment
        // after the command that waited for the registration returned, and a
        // file written in that moment is not something the application
        // started with. That holds for the frontend too: an edit made while
        // the app was starting is reported, at the price of one restart more
        // when a bundle had already folded it in.
        //
        // Once per launch, though. A connector that reconnects, or a server
        // that redeploys inside the JVM, registers the same launch again, and
        // seeding again from its spawn-time stamps would offer every edit
        // applied since a second time - and restart the app for a bundled
        // frontend file it has already folded in.
        if (!current.isSeededFrom(launched)) {
            current.seedFromDisk(launched);
        }
    }

    /**
     * Called when a registration connection closes. A superseded app's socket
     * can close after a restart has already installed the new app's connector,
     * and clearing that one would leave the daemon with no way to reach a
     * perfectly live app, so only the connector still in place clears itself.
     *
     * @param closing
     *            the connector whose connection ended
     */
    void onConnectorClosed(Connector closing) {
        if (connector == closing) {
            connector = null;
        }
    }

    Connector connector() {
        return connector;
    }

    Compile compile() {
        return compile;
    }

    /**
     * What the app logged while the change was going live, and whether any of
     * it means the change is not. The redefine is reported by the JVM and the
     * compile by javac; this is the only leg with an opinion about the app
     * actually running - a context that failed to re-create a bean, a call that
     * landed on a stale proxy - and it is the leg that was missing.
     * <p>
     * Every error is recorded on the transaction, but only the ones that cannot
     * be anything else escalate: an app is free to log an error of its own, and
     * a restart on account of one would be a worse answer than the truth.
     */
    private Optional<String> loggedFailure(Transaction tx, Launch.Log log) {
        AppLog.Watch watching = app.watch().orElse(null);
        if (watching == null) {
            return Optional.empty();
        }
        List<String> errors = watching.settle(ERROR_SETTLE_MILLIS);
        tx.logErrors = errors;
        tx.checkerFailure = watching.checkerFailure().orElse(null);
        if (!errors.isEmpty()) {
            log.line("app log: " + errors.size()
                    + " error(s) since the redefine");
        }
        return watching.failure().map(line -> "the app logged " + brief(line));
    }

    /** What to do about a change the dev server refused to compile. */
    private static final String DEV_SERVER_NEXT_ACTION = "fix the frontend"
            + " error the dev server reported; see target/devloop/app.log";

    /**
     * The dev server's own verdict on this change, if it gave one.
     * <p>
     * Vite compiles in its own process and reports a broken module to the app
     * log and to the browser's overlay - never to the connector. Every signal
     * the daemon has therefore says the change is live: the push succeeded, the
     * app is running, no class failed to redefine. So the log is the only place
     * this failure exists, and an apply that reads it and still returns Stable
     * hands an agent a green answer for a file the browser cannot load, which
     * is the one answer this daemon must never give.
     * <p>
     * The dev server's own answer settles the question it was asked - can this
     * module be served - in both directions, because it answers for the files
     * as they are on disk now. A clean answer therefore overrules a
     * <em>transform</em> error in the log: that describes the file as it was
     * before this edit fixed it, and the daemon's own request is one of the
     * things that put it there.
     * <p>
     * It does not overrule the checker. Types are stripped without being
     * checked, so a module with a type error is served with a {@code 200} and
     * the fetch has no opinion on it at all - the log is the only place that
     * failure exists.
     * <p>
     * The checker is therefore read as a verdict rather than as errors seen in
     * the window, because it announces a clean project as well as a broken one.
     * Both halves are load-bearing: it type-checks within a moment of the
     * <em>save</em>, so a report is in the log before anyone runs {@code apply}
     * - which is what let a broken {@code .tsx} through as {@code Stable} - and
     * equally, an error the developer has since fixed is still sitting there,
     * which would otherwise fail the very apply that repaired it.
     * <p>
     * Both log windows are read. An error Vite logged when the file was saved
     * sits in {@code carriedLogErrors} - it happened before this apply started,
     * which is precisely why it was carried across - and one logged while the
     * apply ran is in what settling collected.
     * <p>
     * Package-visible for the tests: this is the whole of the rule, and a
     * transaction is the only thing it needs.
     */
    static Optional<String> devServerFailure(Transaction tx) {
        if (tx.frontendFiles == 0) {
            // Only a change that touched a frontend file can be the one the dev
            // server is complaining about. Anything else in the log belongs to
            // an edit this apply was not asked about, and failing over it would
            // be a worse answer than the truth.
            return Optional.empty();
        }
        if (tx.devServerRefusal != null) {
            return Optional.of(tx.devServerRefusal);
        }
        // The checker's own verdict, not a sighting of one of its errors in
        // the window: it announces a clean project too, so an error the
        // developer has since fixed is superseded rather than reported back at
        // the apply that repaired it.
        if (tx.checkerFailure != null) {
            return Optional.of(tx.checkerFailure);
        }
        if (tx.devServerAsked) {
            return Optional.empty();
        }
        return java.util.stream.Stream
                .concat(tx.carriedLogErrors.stream(), tx.logErrors.stream())
                .filter(AppLog::frontendError).findFirst();
    }

    /** Enough of a log line to recognise it by, where there is room for one. */
    private static String brief(String line) {
        String trimmed = detail(line);
        return trimmed.length() <= 160 ? trimmed
                : trimmed.substring(0, 157) + "...";
    }

    /**
     * A log line as a reason reads it: whole, with its parts told apart.
     * <p>
     * The layout boilerplate goes first, not last. A Spring Boot prefix is
     * about a hundred characters of timestamp, level, pid, thread and
     * abbreviated logger, and keeping it spends the budget of any line built
     * from this on saying nothing.
     * <p>
     * Not truncated. A reason that has to fit one row uses {@link #brief};
     * everything rendered on a verdict is wrapped instead, because a compiler's
     * message is the one output whose tail matters as much as its head -
     * stopping just before "Unterminated string constant" leaves the reader
     * with nothing but an instruction to go and open the log.
     */
    private static String detail(String line) {
        return AppLog.message(line).replace(AppLog.SEGMENT, " | ");
    }

    /**
     * How wide a quoted log line gets before it is wrapped onto another row.
     */
    private static final int QUOTE_WIDTH = 100;

    /** How many rows one quoted error may occupy before it is cut off. */
    private static final int QUOTE_ROWS = 6;

    /**
     * One logged error, as the rows it needs.
     * <p>
     * Wrapped rather than truncated. A compiler's message is the one piece of
     * output whose tail matters as much as its head - "Expected `}` but found
     * `EOF`" is the whole diagnosis, and a summary that stops just before it
     * only tells the reader to go and open the log, which is the work this line
     * exists to save them. Segments joined by {@code |} - the opening line of a
     * report and the detail underneath it - get a row each, because they are
     * two separate facts.
     */
    private static List<String> quote(String line) {
        List<String> rows = new ArrayList<>();
        for (String segment : AppLog.message(line).split(AppLog.SEGMENT)) {
            String rest = segment.strip();
            while (!rest.isEmpty()) {
                if (rows.size() == QUOTE_ROWS) {
                    // Whatever is left is a stack or a source excerpt; the log
                    // has it and the header already says where.
                    rows.add("    ...");
                    return rows;
                }
                int cut = breakAt(rest);
                rows.add((rows.isEmpty() ? "  " : "    ")
                        + rest.substring(0, cut).strip());
                rest = rest.substring(cut).strip();
            }
        }
        return rows;
    }

    /**
     * A verdict's reason, as the rows it needs.
     * <p>
     * The first row stays flush left, so the reason still reads as the line
     * under the verdict and an assertion or an eye looking for it finds it
     * where it always was; the continuations are indented like a quoted log
     * line, so a wrapped reason cannot be mistaken for a second reason.
     */
    static List<String> reasonRows(String reason) {
        List<String> rows = new ArrayList<>();
        String rest = reason.strip();
        while (!rest.isEmpty()) {
            if (rows.size() == QUOTE_ROWS) {
                rows.add("    ...");
                return rows;
            }
            int cut = breakAt(rest);
            rows.add((rows.isEmpty() ? "" : "    ")
                    + rest.substring(0, cut).strip());
            rest = rest.substring(cut).strip();
        }
        return rows;
    }

    /**
     * Where to wrap: the last space inside the width.
     * <p>
     * A single token longer than the width - an absolute path, a URL, a stack
     * frame - overflows the row rather than being cut in half. The width is
     * there to keep output readable, and a path broken across two rows is
     * neither readable nor something the reader can copy into an editor, which
     * is the one thing they want to do with it.
     */
    private static int breakAt(String text) {
        if (text.length() <= QUOTE_WIDTH) {
            return text.length();
        }
        int space = text.lastIndexOf(' ', QUOTE_WIDTH);
        if (space > QUOTE_WIDTH / 2) {
            return space;
        }
        int overflow = text.indexOf(' ', QUOTE_WIDTH);
        return overflow < 0 ? text.length() : overflow;
    }

    /**
     * What is left for the developer to do when the bytes are live but the page
     * may not show it yet.
     * <p>
     * {@code onHotswap} refreshes what Flow owns - components and the route
     * registry - and nothing else. A redefined formatter, mapper or plain
     * helper is live and correct, and yet a Grid whose cells were rendered on
     * the server and pushed once keeps showing the old strings until something
     * re-renders them. **Measured**: a method-body change to such a class read
     * as "the apply did not work", when what had actually happened is that
     * nothing asked the view to render again. Reporting {@code Stable} with no
     * further word is the same kind of over-claim as C7, one level out from the
     * bytes.
     * <p>
     * Not escalated to a restart and not turned into a page reload: the change
     * <em>is</em> live, a restart would be a worse answer than the truth, and a
     * forced reload would throw away the no-reload property for a class that
     * may render nothing at all.
     */
    private String visibilityAdvice(Map<String, String> fields) {
        if (!"-".equals(fields.getOrDefault("ui", "-"))) {
            return "";
        }
        if (parseInt(fields.get("redefined")) == 0) {
            // Nothing was loaded to redefine, so nothing rendered from it
            // either:
            // the new bytes are simply what loads the first time it is used.
            return "";
        }
        return "live, but no Vaadin component was redefined - anything already "
                + "rendered keeps its old output until the view renders again "
                + "(interact with it, or reload the page)";
    }

    /**
     * Cases where the JVM accepts the redefine - or has nothing to redefine -
     * and the change still is not live. Each would otherwise be reported as
     * {@code Stable} on an app that is stale or, worse, broken.
     *
     * @param fields
     *            the connector's reply, parsed
     * @param unknownClasses
     *            the binary names of the change-set's classes the running
     *            application never had; see
     *            {@link Compile#classesUnknownToTheApp}
     */
    static Optional<String> blockedReason(Map<String, String> fields,
            List<String> unknownClasses) {
        String entities = fields.getOrDefault("entities", "-");
        if (!"-".equals(entities)) {
            return Optional.of("entity mapping cannot hot reload (" + entities
                    + "): Hibernate's metamodel and schema are fixed at startup");
        }
        // @JsModule and friends are read by the build, not at runtime: they end
        // up in generated-flow-imports.js, which is written during startup, and
        // the browser reaches them through a bundle chunk keyed by class name.
        // The redefine itself succeeds - the class really does carry the new
        // annotation - but the import is in no chunk the client can load, so
        // reporting hot-reload here would be reporting a change live that is
        // not. Only a restart regenerates the imports.
        String frontend = fields.getOrDefault("frontendImports", "-");
        if (!"-".equals(frontend)) {
            return Optional.of("frontend imports changed (" + frontend
                    + "): @JsModule and friends are read at startup"
                    + " (dev bundle rebuild)");
        }
        // The same imports, reached the other way: a class that now extends or
        // implements something else inherits whatever frontend annotations the
        // new supertype carries, while declaring exactly what it declared
        // before - so the field above stays empty and the import is in no
        // chunk the client can load. An enhanced-redefinition JVM accepts a
        // hierarchy change, so the redefine reports success and this is the
        // only thing left to catch it.
        String hierarchy = fields.getOrDefault("hierarchy", "-");
        if (!"-".equals(hierarchy)) {
            return Optional.of("class hierarchy changed (" + hierarchy
                    + "): a new supertype or interface brings imports that are"
                    + " read at startup (dev bundle rebuild)");
        }
        // The same imports, declared by a class the change-set adds. The
        // comparison behind the field above needs the class as it was before
        // the redefine, and a new class has none, so the app instead reports
        // every class whose imports the generated imports do not load, and
        // only those the application never had escalate here - the same split
        // as for a new bean below. A class the app had since startup had its
        // imports loaded then, or its change is the field above.
        String newImports = unknownIn(
                fields.getOrDefault("unregisteredImports", "-"),
                unknownClasses);
        if (!newImports.isEmpty()) {
            return Optional.of("new class with frontend imports (" + newImports
                    + "): @JsModule and friends are read at startup"
                    + " (dev bundle rebuild)");
        }
        // A bean the running application has never seen. Component scanning is
        // a startup act, and HotswapAgent's Spring plugin - which would rescan
        // - is disabled for stability (see Launch), so no mechanism short of a
        // restart turns a new @Component into a bean definition. Without this
        // the apply reports Stable and the view that injects the new bean
        // fails with a NoSuchBeanDefinitionException that names Spring rather
        // than the restart nobody was told to do.
        //
        // The app answers which of the change-set's classes carry a stereotype
        // and the inventory answers which of them the app never had, because
        // neither can answer both: a class the app has loaded may still be one
        // it acquired seconds ago from HotswapAgent's watcher, and the daemon
        // cannot read an annotation off a JVM it is not in.
        String newBeans = unknownIn(fields.getOrDefault("stereotypes", "-"),
                unknownClasses);
        if (!newBeans.isEmpty()) {
            return Optional.of("new Spring bean (" + newBeans
                    + "): component scanning ran at startup, so the running"
                    + " context has no definition for it");
        }
        // A method body inside a bean is fine: the proxy delegates to the
        // target
        // and the target's new body runs. What breaks is a change to the
        // class's
        // shape, because the proxy was generated against the old one. HA's
        // Spring
        // plugin could fix that, but it is disabled for stability (see Launch),
        // so these escalate.
        String structural = fields.getOrDefault("structural", "-");
        if ("-".equals(structural)) {
            return Optional.empty();
        }
        String beans = fields.getOrDefault("beans", "-");
        if (!"-".equals(beans)) {
            return Optional.of("structural change to a Spring bean (" + beans
                    + "): the existing proxy would not match the new class");
        }
        // The same failure without an annotation to spot it by. A Spring Data
        // repository is a bare interface, so the annotation check above says
        // nothing about it - and a method added to it lands on a proxy
        // generated
        // from the old interface, whose queries were derived at startup. This
        // is
        // the case that reported Stable for a repository the app can no longer
        // even start with, so the live proxy, not the annotation, is the
        // signal.
        String proxied = fields.getOrDefault("proxied", "-");
        if (!"-".equals(proxied)) {
            return Optional.of("structural change to a proxied type (" + proxied
                    + "): the live proxy was generated from the old shape");
        }
        return Optional.empty();
    }

    /**
     * The classes in one of the connector's {@code |}-separated lists that the
     * running application never had, named as a reader would name them.
     * <p>
     * Matched on binary names, which is why the connector reports that field
     * under them: two classes in different packages can share a simple name,
     * and one of them answering for the other is either a restart nobody needed
     * or a bean nobody was told about. Only the message shortens them again.
     *
     * @param reported
     *            the field value, or {@code -} for none
     * @param unknownClasses
     *            the binary names the application never had
     * @return the matching classes by simple name, or empty for none
     */
    private static String unknownIn(String reported,
            List<String> unknownClasses) {
        if ("-".equals(reported) || unknownClasses.isEmpty()) {
            return "";
        }
        List<String> matches = new ArrayList<>();
        for (String name : reported.split("\\|")) {
            if (unknownClasses.contains(name)) {
                matches.add(name.substring(name.lastIndexOf('.') + 1));
            }
        }
        return String.join("|", matches);
    }

    private static int parseInt(String value) {
        try {
            return value == null ? 0 : Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * What a transaction taken over by a newer apply answers, in both words.
     */
    private static final String SUPERSEDED_REASON = "a newer apply took over";

    private static final String SUPERSEDED_NEXT_ACTION = "read the newer apply's result";

    /**
     * Stops early where continuing would only waste work - a compile, a javac
     * queue.
     * <p>
     * Not what makes the verdict honest: {@link #finish} does that for every
     * leg, and this only saves the work between here and there.
     */
    private boolean bailIfSuperseded(Transaction tx, long started) {
        if (tx.superseded) {
            finish(tx, Outcome.SUPERSEDED, SUPERSEDED_REASON, "none",
                    SUPERSEDED_NEXT_ACTION, started);
            return true;
        }
        return false;
    }

    /**
     * The one exit every leg takes, which is what makes it the place to decide
     * whether the answer is still the transaction's to give.
     * <p>
     * Package-visible for the tests: an engine can be built without a project,
     * and this needs nothing but the transaction.
     */
    Transaction finish(Transaction tx, Outcome outcome, String reason,
            String classification, String nextAction, long startedNanos) {
        Outcome verdict = outcome;
        String why = reason;
        String kind = classification;
        String next = nextAction;
        synchronized (this) {
            // A transaction a newer apply took over must not answer for the
            // state: its change-set is being applied again, and Stable here
            // would tell the caller their change is live while another one is
            // still in flight. Rewritten at the exit rather than checked before
            // each return, because "the answer is no longer ours to give" is
            // true of every leg - the redefine, the restart, the frontend-only
            // push - and a check per return is a check the next leg forgets.
            //
            // Every zero-exit outcome, and only those: a failure is still the
            // most useful thing to say, its reason was true when it happened,
            // and the newer apply will report its own.
            //
            // Under the same monitor as the supersede decision in apply, so the
            // two cannot cross: either that decision sees an outcome here and
            // leaves the transaction alone, or it marks it and this sees the
            // mark.
            if (tx.superseded && verdict.exitCode == 0) {
                verdict = Outcome.SUPERSEDED;
                why = SUPERSEDED_REASON;
                kind = "none";
                next = SUPERSEDED_NEXT_ACTION;
            }
            tx.outcome = verdict;
            tx.reason = why;
            tx.classification = kind;
            tx.nextAction = next;
            tx.state = verdict.name().toLowerCase();
            tx.totalMs = (System.nanoTime() - startedNanos) / 1_000_000;
            // Merged here rather than at every assignment site, so no leg can
            // report Stable while a dev-server error it inherited goes
            // unmentioned.
            if (!tx.carriedLogErrors.isEmpty()) {
                List<String> merged = new ArrayList<>(tx.carriedLogErrors);
                tx.logErrors.stream().filter(line -> !merged.contains(line))
                        .forEach(merged::add);
                tx.logErrors = List.copyOf(merged);
            }
            // The dev server was asked about these very files and served them
            // all, so its reports in the log describe the version this edit
            // replaced - the daemon's own request for the broken one among
            // them. Quoting a parse error under a Stable verdict reads as a
            // green answer over a broken page, which is the confusion this
            // whole leg exists to prevent. What the app logged itself stays:
            // that is still about the run.
            if (tx.devServerAsked && tx.devServerRefusal == null) {
                tx.logErrors = tx.logErrors.stream()
                        .filter(line -> !AppLog.devServerError(line)).toList();
            }
            // The same reasoning on the checker's own verdict: quoting a report
            // it has since withdrawn would put a type error under a Stable
            // that is entirely correct.
            if (tx.checkerFailure == null) {
                tx.logErrors = tx.logErrors.stream()
                        .filter(line -> !AppLog.checkerError(line)).toList();
            }
            // A superseded transaction is not the answer to "what is the
            // state?".
            if (verdict != Outcome.SUPERSEDED) {
                last = tx;
            }
        }
        return tx;
    }

    /**
     * What an {@code hmr} outcome actually did, as the clauses that apply.
     * <p>
     * Composed rather than templated because one apply can carry a classpath
     * resource, a theme stylesheet and a file the server reads from disk, and
     * naming only one of them would leave a reader wondering about the rest.
     * The resource clause stays first and stays word-for-word what it was.
     */
    private static String hmrDetail(Transaction tx) {
        List<String> clauses = new ArrayList<>();
        if (tx.resources > 0) {
            clauses.add(tx.resources + " resource(s) copied");
        }
        if (tx.resourcesRemoved > 0) {
            clauses.add(tx.resourcesRemoved
                    + " resource(s) removed from the classpath");
        }
        if ((tx.resources > 0 || tx.resourcesRemoved > 0)
                && !tx.pushDetail.isEmpty()) {
            clauses.add(tx.pushDetail);
        }
        if (tx.themeFiles > 0) {
            clauses.add(tx.themeFiles + " theme file(s) pushed in place");
        }
        if ("vite".equals(tx.frontendMode)) {
            clauses.add(tx.frontendFiles
                    + " frontend file(s), applied by Vite (dev server "
                    + tx.frontend + ")");
        } else if (tx.servedLive > 0) {
            // Only when a RELOAD actually went out: servedLive is the count the
            // reload covered, so the clause never claims a reload that the
            // change-set never triggered.
            clauses.add(tx.servedLive
                    + " frontend file(s) served live, browser reloaded");
        }
        if (clauses.isEmpty()) {
            return tx.resources + " resource(s) copied, " + tx.pushDetail;
        }
        return String.join(", ", clauses);
    }

    /**
     * Whether this change-set had a frontend half at all. Read from the counts
     * the legs set as they succeeded, never from the change-set, so no line can
     * name work that was not done.
     */
    private static boolean hasFrontendHalf(Transaction tx) {
        return tx.resources > 0 || tx.resourcesRemoved > 0 || tx.themeFiles > 0
                || tx.servedLive > 0 || "vite".equals(tx.frontendMode);
    }

    /**
     * Terse, human-and-agent-readable rendering; full detail only on failure.
     */
    List<String> render(Transaction tx) {
        List<String> lines = new ArrayList<>();
        // Locale.ROOT: the default locale would render "0,71s" on a Finnish
        // machine, and this output is parsed by agents as well as read by
        // people.
        String seconds = String.format(java.util.Locale.ROOT, "%.2fs",
                tx.totalMs / 1000.0);
        switch (tx.outcome) {
        case NO_CHANGES -> {
            // The reason is only set when something was examined and found not
            // to
            // matter, which is the case a bare "no changes" reads wrongly.
            lines.add("no changes"
                    + (tx.reason.isEmpty() ? "" : "   (" + tx.reason + ")"));
            // Only when there is something the reader has to know: with the app
            // up, "no changes" is the whole answer.
            if (app.state() != AppProcess.State.RUNNING) {
                lines.add("  → " + tx.nextAction);
            }
        }
        case SUPERSEDED -> lines.add("Failed(superseded): " + tx.reason);
        case FAILED -> {
            // Name the phase that actually failed; "compiling" on a frontend
            // failure sends the reader looking in the wrong place.
            String phase = "hmr".equals(tx.classification) ? "frontend"
                    : tx.escalation.isEmpty() ? "compiling" : "runtime";
            // The reason gets its own line below, so keeping it out of the
            // header
            // is what stops a long one - a restart failure quotes the app's own
            // words - from being printed twice.
            lines.add(phase + " → Failed");
            tx.diagnostics.forEach(message -> {
                lines.add(message.terse());
                message.hint().ifPresent(hint -> lines.add("  → " + hint));
            });
            if (tx.diagnostics.isEmpty() && !tx.reason.isEmpty()) {
                lines.addAll(reasonRows(tx.reason));
            }
        }
        case COMPILED -> {
            // Nothing was compiled on a frontend-only change, and naming a
            // phase that did not run sends the reader to the wrong place - the
            // same reason the restart header is conditional.
            boolean frontendOnly = tx.classes.isEmpty() && tx.frontendFiles > 0;
            lines.add((frontendOnly ? "frontend" : "compiling")
                    + " → compiled   (" + seconds + ")");
            // "0 class(es)" is a misleading way to describe a frontend-only
            // change that has not been made live yet; name what is actually
            // waiting.
            lines.add((frontendOnly ? tx.frontendFiles + " frontend file(s)"
                    : tx.classes.size() + " class(es)") + "; " + tx.nextAction);
        }
        case STABLE -> {
            if ("hmr".equals(tx.classification)) {
                lines.add("frontend → Stable   (" + seconds + ")");
                lines.add("hmr: " + hmrDetail(tx));
            } else if ("unchanged".equals(tx.classification)) {
                lines.add("compiling → Stable   (" + seconds + ")");
                if (hasFrontendHalf(tx)) {
                    lines.add("hmr: " + hmrDetail(tx));
                }
                lines.add("compiled: no class changed, nothing to redefine");
            } else if ("hot-reload".equals(tx.classification)) {
                lines.add("compiling → runtime → Stable   (" + seconds + ")");
                // A mixed change-set pushed its frontend half first, and
                // without this line "pushed" and "no browser connected" look
                // the same. In the order the legs ran.
                if (hasFrontendHalf(tx)) {
                    lines.add("hmr: " + hmrDetail(tx));
                }
                lines.add("hot-reload: " + tx.hotswapDetail
                        + (tx.duplicates > 0 ? "; " + tx.duplicates
                                + " duplicate class copy/copies also redefined"
                                : ""));
                // Only set when the page may still be showing the old output;
                // silence here is the claim that there is nothing left to do.
                if (!tx.nextAction.isEmpty()) {
                    lines.add("  → " + tx.nextAction);
                }
            } else {
                // Naming phases that did not happen sends the reader looking
                // in the wrong place: a frontend-only or pom-only restart
                // compiled nothing and redefined nothing.
                lines.add((tx.classes.isEmpty() ? "" : "compiling → runtime → ")
                        + "restarting → Stable   (" + seconds + ")");
                lines.add("restart: " + tx.escalation);
            }
        }
        }
        // Errors the app logged while this change went live. Not a verdict -
        // the
        // ones that are a verdict escalated already and are named in the reason
        // -
        // but never swallowed either: an apply that says Stable over a stack
        // trace
        // is how a green result stops being worth anything.
        if (!tx.logErrors.isEmpty() && tx.outcome != Outcome.FAILED) {
            lines.add("app log: " + tx.logErrors.size()
                    + " error(s) since the change; see target/devloop/app.log");
            lines.addAll(quote(tx.logErrors.get(0)));
        }
        return lines;
    }
}
