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
package com.vaadin.base.devserver.devloop;

import java.io.File;
import java.io.IOException;
import java.lang.instrument.ClassDefinition;
import java.lang.instrument.Instrumentation;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.vaadin.base.devserver.PublicResourcesLiveUpdater;
import com.vaadin.base.devserver.ThemeLiveUpdater;
import com.vaadin.base.devserver.ViteHandler;
import com.vaadin.base.devserver.hotswap.Hotswapper;
import com.vaadin.base.devserver.hotswap.impl.FrontendImportsHotswapper;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.ComponentEvent;
import com.vaadin.flow.component.DomEvent;
import com.vaadin.flow.component.dependency.CssImport;
import com.vaadin.flow.component.dependency.JavaScript;
import com.vaadin.flow.component.dependency.JsModule;
import com.vaadin.flow.component.dependency.NpmPackage;
import com.vaadin.flow.component.internal.BundledEventData;
import com.vaadin.flow.internal.BrowserLiveReload;
import com.vaadin.flow.internal.BrowserLiveReloadAccessor;
import com.vaadin.flow.internal.DevModeHandler;
import com.vaadin.flow.internal.DevModeHandlerManager;
import com.vaadin.flow.internal.JsStringFallbacks;
import com.vaadin.flow.internal.ReflectTools;
import com.vaadin.flow.internal.ThemeUtils;
import com.vaadin.flow.js.JsCall;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsFunctionParameterNames;
import com.vaadin.flow.js.JsStringFallback;
import com.vaadin.flow.js.internal.JsDefinitionProxy;
import com.vaadin.flow.server.ContentSecurityPolicyMode;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.frontend.TaskGenerateJsDefinitions;
import com.vaadin.flow.theme.Theme;

/**
 * The runtime leg, in-process: one atomic redefine of every changed class,
 * followed by the {@code onHotswap} call that makes Vaadin notice.
 * <p>
 * Two rules are encoded here, and both were arrived at by measurement.
 * <ul>
 * <li><b>Every loaded copy.</b> A binary name can map to more than one loaded
 * {@code Class}; redefining one leaves the copy the application instantiates
 * untouched while {@code redefineClasses} still reports success. That is the
 * silent "green apply on a stale page" failure, so all copies go into the one
 * call.</li>
 * <li><b>Report what cannot work.</b> A successful redefine is not proof the
 * change is live. Entity mappings never are, and a structural change to a
 * proxied Spring bean is actively broken, so the classes involved are reported
 * back and the daemon escalates to a restart instead of claiming success.</li>
 * </ul>
 * For internal use only. May be renamed or removed in a future release.
 */
final class DevLoopRedefiner {

    private static final Logger LOGGER = LoggerFactory
            .getLogger(DevLoopRedefiner.class);

    /**
     * The agent class that holds the JVM's instrumentation handle.
     * <p>
     * Named as a string and loaded through the system class loader rather than
     * imported: the agent jar is on the system class path, because that is
     * where {@code -javaagent} puts it, but it is not necessarily on the class
     * path of whatever loader owns the application - a servlet container's
     * webapp loader usually cannot see it at all. Going through
     * {@link ClassLoader#getSystemClassLoader()} reaches the one copy from
     * anywhere.
     */
    private static final String AGENT_CLASS = "com.vaadin.flow.devloop.agent.DevLoopAgent";

    /**
     * Where an older agent published the handle.
     * <p>
     * Read as a fallback so that a dev server newer than the agent jar beside
     * it still works. Nothing writes it any more: an {@link Instrumentation} in
     * the system properties table is a non-string value in a table the rest of
     * the JVM reads as strings, and WildFly's transactions subsystem died on
     * exactly that.
     */
    private static final String INSTRUMENTATION_PROPERTY = "devloop.instrumentation";

    /**
     * Where the connector reads the bytes of a class it is asked to redefine. A
     * path list, because a change can land in any in-loop module's output and a
     * {@code REDEFINE} request carries only binary names - deliberately, so the
     * wire contract says nothing about where bytes live.
     */
    private static final String CLASSES_PROPERTY = "vaadin.devloop.classes";

    /**
     * The free-text tail of a reply. Always last, and the only field that may
     * contain a space, so the daemon reads it as the rest of the line.
     */
    private static final String MESSAGE = " message=";

    /**
     * The directory names that make a public resource root, as whole path
     * segments so a match cannot land in the middle of one.
     * {@code META-INF/resources} is listed first only for readability - the
     * longest match from the end wins, not the earliest in this array.
     */
    private static final String[] PUBLIC_RESOURCE_ROOTS = {
            "/META-INF/resources/", "/static/", "/public/", "/resources/",
            "/webapp/" };

    /**
     * The annotations {@link #isEntity} asks a loaded class for, as they are
     * spelled in a class file.
     */
    private static final List<String> ENTITY_DESCRIPTORS = List.of(
            "Ljakarta/persistence/Entity;",
            "Ljakarta/persistence/MappedSuperclass;",
            "Ljakarta/persistence/Embeddable;");

    /**
     * The stereotypes that register a bean, as they are spelled in a class
     * file. {@code @RestController} and the two advice annotations are listed
     * in their own right because each is a {@code @Component} through a
     * meta-annotation that the annotated class's own constant pool does not
     * mention - see {@link #declaresSpringBean} for the ones that cannot be
     * listed.
     */
    private static final List<String> BEAN_DESCRIPTORS = List.of(
            "Lorg/springframework/stereotype/Component;",
            "Lorg/springframework/stereotype/Service;",
            "Lorg/springframework/stereotype/Repository;",
            "Lorg/springframework/stereotype/Controller;",
            "Lorg/springframework/web/bind/annotation/RestController;",
            "Lorg/springframework/web/bind/annotation/ControllerAdvice;",
            "Lorg/springframework/web/bind/annotation/RestControllerAdvice;",
            "Lorg/springframework/context/annotation/Configuration;");

    /**
     * Where Vite puts the failure in the error page it serves for a module it
     * could not transform - the JSON its own overlay renders.
     */
    private static final String VITE_ERROR_MESSAGE_KEY = "\"message\":\"";

    /**
     * What the report's lines are joined with on the way back.
     * <p>
     * A reply is one line, so the newlines cannot survive as themselves - and
     * flattening them to spaces would leave the daemon unable to tell the
     * opening line from the caret diagram under it, which is what decides which
     * parts are worth quoting. A unit separator cannot occur in the text; it
     * matches {@code AppLog.SEGMENT} in the daemon, which is the only reader of
     * this field.
     */
    private static final char REPORT_SEPARATOR = '\u001f';

    /**
     * What the {@code FRONTEND_CHECK} argument's file list is split on. A comma
     * cannot serve: it is a legal character in a Unix path, so a filename
     * carrying one would split into two fragments the probe then fails to
     * resolve - undercounting the check and missing a refusal on that file. The
     * unit separator ({@code U+001F}) cannot occur in a path, and matches what
     * the daemon joins the list with.
     */
    private static final char FILE_SEPARATOR = 0x1f;

    /**
     * How long the whole check may run before it answers inconclusively.
     * <p>
     * The daemon abandons the {@code FRONTEND_CHECK} reply after 30s and reads
     * the silence as "not asked", falling back to the log race this command
     * exists to remove. Each probe makes Vite compile a module on demand, and a
     * cold or restarting dev server over several files can outlast that
     * backstop, so the check bounds itself well under it and reports what it
     * could not finish rather than blocking past the point the answer is still
     * wanted.
     */
    private static final long CHECK_BUDGET_MILLIS = Long
            .getLong("vaadin.devloop.frontendCheckMillis", 20_000L);

    /**
     * Connect and read timeout for one probe, overriding the dev server
     * handler's 120s default. A single unresponsive module has to fail fast so
     * the whole check stays inside {@link #CHECK_BUDGET_MILLIS} rather than
     * hitting a timeout only the daemon would notice.
     */
    private static final int PROBE_TIMEOUT_MILLIS = Integer
            .getInteger("vaadin.devloop.frontendProbeMillis", 10_000);

    private DevLoopRedefiner() {
    }

    /**
     * Answers a single {@code REDEFINE a.b.C,a.b.D} request.
     *
     * @param csv
     *            the requested binary names, comma-separated
     * @return the reply line
     */
    static String redefine(String csv) {
        Instrumentation inst = instrumentation();
        if (inst == null) {
            return "ERR kind=no-agent" + MESSAGE
                    + "Instrumentation-unavailable";
        }
        Hotswapper hotswapper = DevLoopRegistration.hotswapper().orElse(null);
        if (hotswapper == null) {
            return "ERR kind=no-hotswapper message=Hotswapper-not-registered";
        }

        List<String> requested = Arrays.stream(csv.split(",")).map(String::trim)
                .filter(name -> !name.isEmpty()).toList();
        if (requested.isEmpty()) {
            return "ERR kind=protocol" + MESSAGE + "no-classes";
        }

        List<Path> classesDirs = searchPath();

        Map<String, List<Class<?>>> loaded = new HashMap<>();
        // Collected in the same pass, because the one walk over every loaded
        // class is the expensive part and a proxy is never a requested class.
        List<Class<?>> proxies = new ArrayList<>();
        Map<String, List<Class<?>>> foreign = new HashMap<>();
        for (Class<?> candidate : inst.getAllLoadedClasses()) {
            if (requested.contains(candidate.getName())) {
                (ownedByApplication(candidate) ? loaded : foreign)
                        .computeIfAbsent(candidate.getName(),
                                key -> new ArrayList<>())
                        .add(candidate);
            } else if (isProxy(candidate)) {
                proxies.add(candidate);
            }
        }
        // Only where the application has no copy of its own. A layout that
        // loads the connector and the application apart would otherwise
        // redefine nothing at all, and merging unconditionally would put
        // every foreign copy straight back, which is what this filter is for.
        foreign.forEach(
                (name, copies) -> loaded.computeIfAbsent(name, key -> copies));

        Inspection inspected = inspect(requested, loaded, classesDirs);
        if (inspected.error() != null) {
            return inspected.error();
        }
        // The one part of it this method works with rather than only reports.
        List<ClassDefinition> definitions = inspected.definitions();

        DevLoopHotswapper observer = DevLoopHotswapper.getActive();
        if (observer != null) {
            observer.reset();
        }

        // Member signatures before the redefine, so a structural change can
        // be named afterwards. On a stock JVM such a change is simply
        // rejected, but an enhanced-redefinition JVM accepts it - and that is
        // exactly when a Spring bean's live proxy stops matching the class.
        // Keyed by the Class itself rather than by its binary name, because a
        // name is not unique in a running application: the same class can be
        // loaded by more than one class loader, and then a name-keyed "before"
        // holds the first copy's answer while the loop below asks the second
        // copy for its "after". Measured under the build-plugin runtime, where
        // the Vaadin Maven plugin keeps its own copy of the application's
        // classes in its scanning class loader inside the very JVM the
        // application runs in: one copy reported the supertype's frontend
        // imports and the other reported none, so an ordinary method-body edit
        // came out as "frontend imports changed" and escalated to a restart.
        Map<Class<?>, String> before = new HashMap<>();
        boolean stringsAllowed = isSentAsStringsWhenNotBundled();
        Map<Class<?>, String> frontendBefore = new HashMap<>();
        Map<Class<?>, String> hierarchyBefore = new HashMap<>();
        for (ClassDefinition definition : definitions) {
            before.putIfAbsent(definition.getDefinitionClass(),
                    members(definition.getDefinitionClass()));
            frontendBefore.putIfAbsent(definition.getDefinitionClass(),
                    frontendDependencies(definition.getDefinitionClass(),
                            stringsAllowed));
            hierarchyBefore.putIfAbsent(definition.getDefinitionClass(),
                    hierarchy(definition.getDefinitionClass()));
        }

        long redefineStart = System.nanoTime();
        if (!definitions.isEmpty()) {
            try {
                inst.redefineClasses(
                        definitions.toArray(new ClassDefinition[0]));
            } catch (Throwable t) {
                return "ERR kind=redefine-rejected class="
                        + t.getClass().getSimpleName() + MESSAGE
                        + oneLine(String.valueOf(t.getMessage()));
            }
        }
        long redefineMs = (System.nanoTime() - redefineStart) / 1_000_000;

        Set<String> structural = new LinkedHashSet<>();
        Set<String> proxied = new LinkedHashSet<>();
        Set<String> frontend = new LinkedHashSet<>();
        Set<String> hierarchy = new LinkedHashSet<>();
        for (ClassDefinition definition : definitions) {
            Class<?> type = definition.getDefinitionClass();
            String previous = before.get(type);
            if (previous != null && !previous.equals(members(type))) {
                structural.add(simple(type.getName()));
            }
            String previousFrontend = frontendBefore.get(type);
            if (previousFrontend != null && !previousFrontend
                    .equals(frontendDependencies(type, stringsAllowed))) {
                frontend.add(simple(type.getName()));
            }
            String previousHierarchy = hierarchyBefore.get(type);
            if (previousHierarchy != null
                    && !previousHierarchy.equals(hierarchy(type))) {
                hierarchy.add(simple(type.getName()));
            }
            for (Class<?> proxy : proxies) {
                if (type.isAssignableFrom(proxy)) {
                    proxied.add(simple(type.getName()));
                    break;
                }
            }
        }

        long hotswapStart = System.nanoTime();
        hotswapper.onHotswap(requested.toArray(new String[0]), Boolean.TRUE);
        long hotswapMs = (System.nanoTime() - hotswapStart) / 1_000_000;

        Set<String> unregisteredImports = unregisteredImports(
                DevLoopRegistration.service(), requested, loaded,
                Thread.currentThread().getContextClassLoader());

        boolean completed = observer != null && observer.isCompleted();
        boolean pageReload = observer != null
                && observer.isPageReloadRequired();

        // The single success return: every earlier exit is an ERR, so nothing
        // is reported for a redefine that did not happen. One REDEFINE command
        // per apply, so this counts applied changes rather than classes.
        DevLoopStatistics.changeApplied();

        return reply(inspected,
                new Applied(structural, proxied, frontend, hierarchy,
                        unregisteredImports, completed, pageReload, redefineMs,
                        hotswapMs));
    }

    /**
     * What the redefine, and the refresh that followed it, turned out to do.
     *
     * @param structural
     *            redefined types whose shape changed
     * @param proxied
     *            redefined types a live proxy was generated from
     * @param frontend
     *            redefined types whose build-time imports changed
     * @param hierarchy
     *            redefined types that now extend or implement something else
     * @param unregisteredImports
     *            requested types, by binary name, that declare a frontend
     *            import the application did not load when it started
     * @param completed
     *            whether Flow's refresh ran to the end
     * @param pageReload
     *            whether Flow asked for the page to be reloaded
     * @param redefineMs
     *            how long {@code redefineClasses} took
     * @param hotswapMs
     *            how long {@code onHotswap} took
     */
    record Applied(Set<String> structural, Set<String> proxied,
            Set<String> frontend, Set<String> hierarchy,
            Set<String> unregisteredImports, boolean completed,
            boolean pageReload, long redefineMs, long hotswapMs) {
    }

    /**
     * The one line the daemon reads a verdict out of.
     * <p>
     * Every field here is part of the wire contract: the daemon splits the line
     * on whitespace and reads by name, so a renamed or dropped field is a
     * silently different answer rather than a parse failure. A field it does
     * not know is ignored, which is what makes adding one safe in either
     * direction.
     *
     * @param inspected
     *            what the request amounted to
     * @param applied
     *            what happened to it
     * @return the reply line
     */
    static String reply(Inspection inspected, Applied applied) {
        return "OK redefined=" + inspected.definitions().size() + " notLoaded="
                + inspected.notLoaded().size() + " dupes="
                + inspected.duplicates() + " completed=" + applied.completed()
                + " pageReload=" + applied.pageReload() + " entities="
                + join(inspected.entities()) + " beans="
                + join(inspected.beans()) + " proxied="
                + join(applied.proxied()) + " structural="
                + join(applied.structural()) + " ui="
                + join(inspected.uiClasses()) + " frontendImports="
                + join(applied.frontend()) + " hotswapAgent="
                + hotswapAgentLoaded() + " redefineMs=" + applied.redefineMs()
                + " hotswapMs=" + applied.hotswapMs()
                // Last rather than in among the others, so adding it left every
                // field a daemon already reads exactly where it was.
                + " stereotypes=" + join(inspected.stereotypes())
                + " hierarchy=" + join(applied.hierarchy())
                + " unregisteredImports=" + join(applied.unregisteredImports());
    }

    /**
     * The requested classes that declare a frontend import the application did
     * not load when it started, by binary name.
     * <p>
     * The comparison above only sees a class that was loaded before the
     * redefine, so it misses a class the change-set adds, which has no "before"
     * to compare with. This asks the generated imports instead, which answers
     * for a new class as well. Every requested class is checked, not only the
     * new ones, for the same reason as a stereotype: whether the application
     * ever had the class is the daemon's question, and a class the application
     * had since startup had its imports loaded then.
     * <p>
     * When this cannot tell, it reports rather than claim a change live that
     * may not be. A class that does not load is reported. Without a service, or
     * when the check fails, every requested class is reported.
     * <p>
     * Asked after the refresh, which loads a class the change-set adds.
     *
     * @param service
     *            the service of the application, or <code>null</code> when none
     *            is registered
     * @param requested
     *            the requested binary names
     * @param loaded
     *            the loaded copies of them, by binary name
     * @param loader
     *            what loads a requested class that has no loaded copy
     * @return the binary names of the classes to report
     */
    static Set<String> unregisteredImports(VaadinService service,
            List<String> requested, Map<String, List<Class<?>>> loaded,
            ClassLoader loader) {
        if (service == null) {
            return new LinkedHashSet<>(requested);
        }
        Set<String> names = new LinkedHashSet<>();
        List<Class<?>> classes = new ArrayList<>();
        for (String name : requested) {
            List<Class<?>> copies = loaded.getOrDefault(name, List.of());
            if (!copies.isEmpty()) {
                classes.add(copies.get(0));
                continue;
            }
            try {
                classes.add(Class.forName(name, false, loader));
            } catch (ClassNotFoundException | LinkageError e) {
                LOGGER.debug("Cannot load {} to check its imports", name, e);
                names.add(name);
            }
        }
        try {
            FrontendImportsHotswapper.findUnregisteredImports(service, classes)
                    .forEach(type -> names.add(type.getName()));
        } catch (RuntimeException e) {
            LOGGER.debug("Could not check the frontend imports", e);
            classes.forEach(type -> names.add(type.getName()));
        }
        return names;
    }

    /**
     * What the requested names amount to before anything is redefined.
     *
     * @param definitions
     *            every loaded copy paired with the bytes to give it
     * @param notLoaded
     *            requested names this JVM has no class for
     * @param duplicates
     *            how many extra loaded copies were found
     * @param entities
     *            types mapped as JPA entities before or after the change
     * @param beans
     *            types the application is running as Spring beans
     * @param stereotypes
     *            types whose new bytes carry a Spring stereotype
     * @param uiClasses
     *            types {@code onHotswap} visibly refreshes
     * @param error
     *            the reply to send instead of redefining, or {@code null}
     */
    record Inspection(List<ClassDefinition> definitions, List<String> notLoaded,
            int duplicates, Set<String> entities, Set<String> beans,
            Set<String> stereotypes, Set<String> uiClasses, String error) {
    }

    /**
     * Reads what one {@code REDEFINE} request is asking for: which loaded
     * copies to hand the JVM, and what the classes and their new bytes say
     * about whether a redefine can be the whole answer.
     * <p>
     * Separated from {@link #redefine} because this is the whole of the
     * decision and none of the effect - it defines nothing, refreshes nothing
     * and needs no running application - which is also what makes it the part
     * that can be tested without one.
     *
     * @param requested
     *            the requested binary names
     * @param loaded
     *            every loaded copy of them, by binary name
     * @param classesDirs
     *            where to read the new bytes from, in classpath order
     * @return what the request amounts to
     */
    static Inspection inspect(List<String> requested,
            Map<String, List<Class<?>>> loaded, List<Path> classesDirs) {
        List<ClassDefinition> definitions = new ArrayList<>();
        List<String> notLoaded = new ArrayList<>();
        int duplicates = 0;
        Set<String> entities = new LinkedHashSet<>();
        Set<String> beans = new LinkedHashSet<>();
        Set<String> stereotypes = new LinkedHashSet<>();
        Set<String> uiClasses = new LinkedHashSet<>();
        Set<String> hierarchyChanged = new LinkedHashSet<>();

        for (String name : requested) {
            List<Class<?>> targets = loaded.getOrDefault(name, List.of());
            if (targets.isEmpty()) {
                notLoaded.add(name);
            } else {
                if (targets.size() > 1) {
                    duplicates += targets.size() - 1;
                }
                // The class as the application has been running it, which
                // answers for an annotation the change is taking away: a type
                // that stops being an entity was still mapped by the metamodel
                // the application started with.
                classify(targets.get(0), entities, beans, uiClasses);
            }
            byte[] bytes = readClassBytes(classesDirs, name);
            if (bytes == null) {
                if (targets.isEmpty()) {
                    // Neither loaded here nor on this search path, so there is
                    // nothing to redefine and nothing to answer for.
                    continue;
                }
                return new Inspection(definitions, notLoaded, duplicates,
                        entities, beans, stereotypes, uiClasses,
                        "ERR kind=missing-class-file searched="
                                + classesDirs.size() + MESSAGE + name);
            }
            // And the class the JVM is about to be given. A type that is only
            // now being made an entity is not one yet in the classify above,
            // and Hibernate mapped neither version: the metamodel and the
            // schema were fixed at startup. Asked of the bytes rather than of
            // the class after the redefine, because the loaded class is not a
            // reliable witness to what it has just been given - see
            // declaresEntity.
            if (declaresEntity(bytes)) {
                entities.add(simple(name));
            }
            // Reported for every requested class rather than only for the ones
            // this JVM has not loaded, and deliberately: whether the
            // application ever *had* this class is the daemon's question, not
            // this one's. HotswapAgent watches the output directory on its own
            // schedule and defines a new class when it sees one, so "not
            // loaded here" is a race, and losing it would report a brand-new
            // bean as live. What the bytes say is not a race, and the daemon
            // knows which of these classes it has just brought into being.
            //
            // Under its binary name, unlike every other field here: this one
            // is read by machine and matched against the change-set, and two
            // classes in different packages can share a simple name - which
            // would make one of them answer for the other.
            if (declaresSpringBean(bytes)) {
                stereotypes.add(name);
            }
            // What the class will extend and implement, against what it does
            // now. A redefine cannot make this live - the imports a new
            // supertype brings are read at startup - and an
            // enhanced-redefinition JVM has been seen to die on one, so this is
            // decided here rather than reported afterwards; see hierarchyOf.
            String declared = targets.isEmpty() ? null : hierarchyOf(bytes);
            if (declared != null
                    && !declared.equals(hierarchy(targets.get(0)))) {
                hierarchyChanged.add(simple(name));
            }
            for (Class<?> target : targets) {
                definitions.add(new ClassDefinition(target, bytes));
            }
        }
        if (!hierarchyChanged.isEmpty()) {
            // Nothing is redefined: the daemon restarts for this, and the
            // restart is what regenerates the imports and rebuilds the bundle.
            return new Inspection(definitions, notLoaded, duplicates, entities,
                    beans, stereotypes, uiClasses,
                    "ERR kind=hierarchy-changed class=" + join(hierarchyChanged)
                            + MESSAGE + "class hierarchy changed ("
                            + join(hierarchyChanged)
                            + "): a new supertype or interface brings imports"
                            + " that are read at startup (dev bundle rebuild)");
        }
        return new Inspection(definitions, notLoaded, duplicates, entities,
                beans, stereotypes, uiClasses, null);
    }

    /**
     * Where to look for the bytes of a class the daemon asks for.
     * <p>
     * The order is the application's own classpath order, so a class that
     * exists twice resolves to the copy the JVM resolved. The single relative
     * default keeps a hand-started application working exactly as it did.
     */
    private static List<Path> searchPath() {
        String configured = System.getProperty(CLASSES_PROPERTY,
                "target/classes");
        List<Path> dirs = new ArrayList<>();
        for (String value : configured.split(File.pathSeparator)) {
            String trimmed = value.trim();
            if (!trimmed.isEmpty()) {
                dirs.add(Paths.get(trimmed));
            }
        }
        return dirs;
    }

    /**
     * The first copy on the search path wins, which is what the JVM did when it
     * loaded the class. A second copy is reported rather than fixed: two
     * modules producing the same class is a build problem, and the only thing
     * worse than having it is having it silently.
     */
    private static byte[] readClassBytes(List<Path> dirs, String name) {
        String relative = name.replace('.', '/') + ".class";
        byte[] found = null;
        for (Path dir : dirs) {
            Path file = dir.resolve(relative);
            if (!Files.isRegularFile(file)) {
                continue;
            }
            if (found != null) {
                LOGGER.warn(
                        "{} also exists in {}; redefining the copy earlier on the classpath",
                        name, dir);
                continue;
            }
            try {
                found = Files.readAllBytes(file);
            } catch (IOException e) {
                LOGGER.debug("Could not read {}", file, e);
                return null;
            }
        }
        return found;
    }

    /**
     * The resource leg. Notifies Flow of changed resources and then gets the
     * new content in front of the browser.
     * <p>
     * Pushing the content in place is preferred over a plain browser reload,
     * which loses a race the daemon's own speed creates: static resources are
     * served with {@code Cache-Control: no-cache} plus {@code Last-Modified},
     * whose one-second granularity means a copy followed ten milliseconds later
     * by a reload revalidates to 304 and the browser keeps the previous CSS.
     * Pushing content skips HTTP entirely.
     *
     * @param csv
     *            the changed resource paths, comma-separated
     * @return the reply line
     */
    static String resources(String csv) {
        Hotswapper hotswapper = DevLoopRegistration.hotswapper().orElse(null);
        if (hotswapper == null) {
            return "ERR kind=no-hotswapper message=Hotswapper-not-registered";
        }
        List<URI> uris = new ArrayList<>();
        for (String value : csv.split(",")) {
            String trimmed = value.trim();
            if (!trimmed.isEmpty()) {
                try {
                    uris.add(Paths.get(trimmed).toUri());
                } catch (RuntimeException e) {
                    return "ERR kind=protocol message=bad-path:" + trimmed;
                }
            }
        }
        if (uris.isEmpty()) {
            return "ERR kind=protocol message=no-resources";
        }

        long started = System.nanoTime();
        URI[] none = new URI[0];
        hotswapper.onHotswap(none, uris.toArray(new URI[0]), none);

        int pushed = pushStyleSheets(csv);
        boolean reloaded = pushed == 0 && requestBrowserReload();
        return "OK resources=" + uris.size() + " pushed=" + pushed
                + " browserReload=" + reloaded + " ms="
                + (System.nanoTime() - started) / 1_000_000;
    }

    /**
     * Gets the new CSS in front of the browser, through the same call Flow's
     * own watcher makes on save.
     * <p>
     * {@code PublicResourcesLiveUpdater.push} rather than a push of its own,
     * for the reason the theme leg calls {@code ThemeLiveUpdater.push}: the
     * update has to be keyed by the URL the browser knows the stylesheet as -
     * {@code context://} prefix included, because the debug window strips that
     * prefix unconditionally before matching what is already on the page - and
     * it has to carry the stylesheet's <em>bundled</em> content, or an
     * {@code @import} and every relative {@code url(...)} resolve against the
     * wrong base. Neither is derivable from the changed file's path, which is
     * all this leg is given: a file reached through an {@code @import} is not
     * the URL the browser has, and mapping a path back to a URL by looking for
     * a {@code /static/} segment in it guesses wrong as soon as the checkout
     * has one in its own path.
     * <p>
     * Asked once for the whole change-set rather than per file, because the
     * call re-bundles every active stylesheet and so already covers all of
     * them.
     */
    private static int pushStyleSheets(String csv) {
        VaadinService service = DevLoopRegistration.service();
        if (service == null) {
            return 0;
        }
        List<File> roots = styleSheetRoots(csv);
        if (roots.isEmpty()) {
            // No stylesheet in the change-set: an image or a font is a public
            // resource too, and has nothing to push.
            return 0;
        }
        return PublicResourcesLiveUpdater.push(service.getContext(), roots);
    }

    /**
     * The public resource roots the changed stylesheets sit under.
     * <p>
     * Passed to the push because the application knows only its own roots and
     * skips anything it can merely find on the classpath - which is every
     * reactor sibling's resource, and a sibling's stylesheet reaching the open
     * page is the whole point of having the loop span the reactor. The daemon
     * sends absolute paths, so the root is derivable here and nowhere else.
     */
    private static List<File> styleSheetRoots(String csv) {
        List<File> roots = new ArrayList<>();
        for (String value : csv.split(",")) {
            String trimmed = value.trim();
            if (!trimmed.endsWith(".css")) {
                continue;
            }
            File root = publicRootOf(trimmed);
            if (root != null && !roots.contains(root)) {
                roots.add(root);
            }
        }
        return roots;
    }

    /**
     * The public resource root a file sits under, or {@code null} when it sits
     * under none.
     * <p>
     * The <em>last</em> marker wins, and it has to be a whole path segment.
     * Both matter for the same reason: {@code /resources/} occurs in
     * {@code src/main/resources} as well, so taking the first occurrence maps
     * {@code src/main/resources/META-INF/resources/app.css} to
     * {@code META-INF/resources/app.css} instead of {@code app.css} - and a
     * checkout that merely has a directory named {@code static} above it would
     * do the same to every file in the project.
     */
    // Package-private so the segment and last-match rules can be asserted
    // directly; they are the part of this leg that a wrong answer makes silent.
    static File publicRootOf(String path) {
        String normalized = path.replace('\\', '/');
        int end = -1;
        for (String marker : PUBLIC_RESOURCE_ROOTS) {
            int at = normalized.lastIndexOf(marker);
            if (at >= 0 && at + marker.length() > end) {
                // Up to and including the marker directory, without its
                // trailing separator: that directory is the root.
                end = at + marker.length() - 1;
            }
        }
        return end < 0 ? null : new File(normalized.substring(0, end));
    }

    /**
     * The theme leg. Pushes each named theme's combined stylesheet into the
     * open page.
     * <p>
     * Deduplicated by theme rather than pushed per file, because the update is
     * the whole of {@code styles.css} with its imports inlined - pushing it
     * once per changed file would send the same bytes several times over.
     * <p>
     * The combining itself is {@code ThemeLiveUpdater.push}, the same call
     * Flow's own watcher makes on save. The daemon suspends that watcher and
     * then makes the call at the moment {@code apply} decides the change goes
     * live, so which of the two ran is invisible to the browser.
     *
     * @param csv
     *            the changed theme CSS paths, comma-separated
     * @return the reply line
     */
    static String theme(String csv) {
        VaadinService service = DevLoopRegistration.service();
        if (service == null) {
            return "ERR kind=no-service message=service-not-registered";
        }
        Set<Path> folders = new LinkedHashSet<>();
        for (String value : csv.split(",")) {
            String trimmed = value.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                Path parent = Paths.get(trimmed).getParent();
                Path folder = themeFolderOf(parent);
                if (folder != null) {
                    folders.add(folder);
                }
            } catch (RuntimeException e) {
                return "ERR kind=protocol message=bad-path:" + trimmed;
            }
        }
        if (folders.isEmpty()) {
            return "ERR kind=protocol message=no-paths";
        }

        long started = System.nanoTime();
        int pushed = 0;
        for (Path folder : folders) {
            if (ThemeLiveUpdater.push(folder.toFile(), service.getContext())) {
                pushed++;
            }
        }
        // A theme whose stylesheet could not be combined has already asked for
        // a reload; saying so is what stops apply claiming a silent success.
        boolean reloaded = pushed == 0 && requestBrowserReload();
        return "OK themes=" + folders.size() + " pushed=" + pushed
                + " reloaded=" + reloaded + " ms="
                + (System.nanoTime() - started) / 1_000_000;
    }

    /**
     * The theme folder a file belongs to: the directory directly under
     * {@code themes/}, however deep the file itself sits.
     */
    private static Path themeFolderOf(Path directory) {
        for (Path at = directory; at != null; at = at.getParent()) {
            Path parent = at.getParent();
            if (parent != null && parent.getFileName() != null
                    && parent.getFileName().toString().equals("themes")) {
                return at;
            }
        }
        return null;
    }

    /**
     * Asks the browser to reload, for a file the server already serves from
     * disk - {@code index.html} and theme assets - where there is nothing to
     * push and nothing to rebuild, only a stale page.
     *
     * @return the reply line
     */
    static String reload() {
        return "OK reloaded=" + requestBrowserReload();
    }

    /**
     * What the daemon needs to know about this JVM's frontend, in one
     * round-trip.
     * <p>
     * {@code frontend=} keeps its exact previous meaning and position so a
     * daemon that only reads that field is unaffected. {@code mode=} is the
     * live mode rather than the one the build recorded, which is the field that
     * decides whether a frontend edit was already applied by Vite or needs the
     * bundle rebuilt.
     *
     * @param daemonFolder
     *            the frontend folder the daemon resolved, or {@code null} if it
     *            did not say
     * @return the reply line
     */
    static String frontend(String daemonFolder) {
        VaadinService service = DevLoopRegistration.service();
        String mode = service == null ? "unknown"
                : DevLoopRegistration.modeOf(service);
        return "OK frontend=" + frontendStatus() + " mode=" + mode + " themes="
                + join(activeThemes(service)) + " agree="
                + agreesOnFolder(service, daemonFolder);
    }

    /**
     * Whether the dev server can actually compile the frontend files this
     * change touched, asked by fetching each one exactly as the browser would.
     * <p>
     * The log cannot answer this. Vite compiles a module when something
     * requests it, not when {@code apply} runs, so whether an error is written
     * while the daemon is watching depends on whether a browser happened to
     * re-fetch - and one already showing the error overlay does not. The report
     * then sits in the log from an earlier window, the new window is silent,
     * and the apply reports a clean {@code Stable} over a file the page cannot
     * load. A request is the same question with a definite answer, and it
     * answers in both directions: {@code 500} while the file is broken,
     * {@code 200} once it is fixed, so no stale verdict has to be remembered.
     * <p>
     * Only a {@code 500} is a refusal. A {@code 404} means the dev server does
     * not serve that path at all - a file outside its root - which is not this
     * change being broken, and failing an apply over one would be a worse
     * answer than the truth. A request that cannot be answered at all - a
     * reset, a dev server that just went down, or one so slow the whole check
     * outruns its budget - is not a clean answer either: it is reported
     * inconclusively so the daemon falls back to the log rather than reading a
     * swallowed error as a {@code 200}.
     * <p>
     * Bounded on its own thread. Each probe makes Vite compile a module on
     * demand, which a cold or restarting dev server can be slow at, and the
     * daemon abandons this reply after 30s - so the check answers inside
     * {@link #CHECK_BUDGET_MILLIS}, well under that backstop. Blocking past it
     * would leave the daemon reading the silence as "not asked" and falling
     * back to the very log race this command exists to remove, and would risk
     * desyncing the reply the daemon reads next off the connection. The worker
     * never writes to that connection, so abandoning it on timeout is safe.
     *
     * @param csv
     *            the changed files, absolute, joined with
     *            {@link #FILE_SEPARATOR}: they ride in as the argument rather
     *            than as a reply field because a Windows path can contain a
     *            space
     * @return the reply line, naming the first file the dev server refused, or
     *         an {@code ERR} line when the check could not conclude
     */
    static String frontendCheck(String csv) {
        VaadinService service = DevLoopRegistration.service();
        if (service == null) {
            return "ERR kind=no-service message=service-not-registered";
        }
        ViteHandler vite = viteHandler(service);
        if (vite == null) {
            // A dev bundle was built before the app started, so there is no
            // dev server to ask and nothing compiles on demand.
            return "OK checked=0 refused=0";
        }
        Path root = frontendRoot(service);
        if (root == null) {
            return "OK checked=0 refused=0";
        }
        FutureTask<String> probe = new FutureTask<>(
                () -> probeAll(vite, root, csv));
        Thread worker = new Thread(probe, "devloop-frontend-check");
        worker.setDaemon(true);
        worker.start();
        try {
            return probe.get(CHECK_BUDGET_MILLIS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            // Inconclusive, not served: a clean answer would overrule a log
            // that may correctly hold the error, so a check that ran out of
            // budget falls back to the log instead. The worker ends on its own
            // once the request it is blocked on returns under its own timeout.
            probe.cancel(true);
            return "ERR kind=timeout message=dev-server-did-not-answer-in-time";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            probe.cancel(true);
            return "ERR kind=interrupted message=frontend-check-interrupted";
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            return "ERR kind=internal message="
                    + oneLine(String.valueOf(cause.getMessage()));
        }
    }

    /**
     * Fetches each changed frontend file in turn, stopping at the first the dev
     * server refuses. Runs on the bounded worker {@link #frontendCheck} starts,
     * so its only time limit is the per-request one in {@link #refusalFor}; the
     * caller enforces the overall budget.
     */
    private static String probeAll(ViteHandler vite, Path root, String csv) {
        int checked = 0;
        for (String value : csv.split(String.valueOf(FILE_SEPARATOR), -1)) {
            String trimmed = value.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            String relative = relativeName(root, trimmed);
            if (relative == null) {
                continue;
            }
            checked++;
            try {
                String refusal = refusalFor(vite,
                        vite.getPathToVaadin() + "/" + relative);
                if (refusal != null) {
                    return "OK checked=" + checked + " refused=1 file="
                            + oneLine(relative) + " message="
                            + oneLine(refusal);
                }
            } catch (IOException | RuntimeException e) {
                // The request failed rather than being answered - a connection
                // reset mid-response, a dev server that just went down. That is
                // not proof the module compiles, so it is not reported as
                // served: inconclusive instead, so the verdict falls back to
                // the log rather than a clean answer that would overrule it.
                return "ERR kind=unreachable checked=" + checked + " file="
                        + oneLine(relative);
            }
        }
        return "OK checked=" + checked + " refused=0";
    }

    private static Path frontendRoot(VaadinService service) {
        try {
            return service.getDeploymentConfiguration().getFrontendFolder()
                    .toPath().toAbsolutePath().normalize();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * The file's path under the frontend folder, with forward slashes, or
     * {@code null} for one that does not live there - the dev server's root is
     * that folder, so nothing else has a URL on it.
     */
    static String relativeName(Path root, String file) {
        try {
            Path path = Paths.get(file).toAbsolutePath().normalize();
            if (!path.startsWith(root) || path.equals(root)) {
                return null;
            }
            return root.relativize(path).toString().replace(File.separatorChar,
                    '/');
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * What the dev server said about one module: its message on a {@code 500},
     * or {@code null} on any other code, which means it served the module.
     * <p>
     * Throws rather than guessing when the request cannot be answered at all. A
     * reset mid-response or a connection that will not open is not proof the
     * module compiles, so the caller reports it inconclusively and the daemon
     * falls back to the log - a swallowed {@code IOException} read as a served
     * {@code 200} is exactly how a broken module used to pass as
     * {@code Stable}. A dev server that is genuinely unreachable is still
     * {@link #frontendStatus()}'s to report; this only refuses to call an
     * unanswered request a clean answer.
     */
    private static String refusalFor(ViteHandler vite, String url)
            throws IOException {
        HttpURLConnection connection = vite.prepareConnection(url, "GET");
        // Override the dev server handler's 120s default: this probe is on the
        // apply's critical path, inside the daemon's 30s backstop, so a single
        // unresponsive module has to fail fast rather than hold the check open.
        connection.setConnectTimeout(PROBE_TIMEOUT_MILLIS);
        connection.setReadTimeout(PROBE_TIMEOUT_MILLIS);
        int code = connection.getResponseCode();
        if (code != HttpURLConnection.HTTP_INTERNAL_ERROR) {
            return null;
        }
        return viteErrorMessage(errorBody(connection), url);
    }

    private static String errorBody(HttpURLConnection connection) {
        try (java.io.InputStream in = connection.getErrorStream()) {
            return in == null ? ""
                    : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    /**
     * The diagnosis out of the dev server's error page.
     * <p>
     * Vite answers a module it could not transform with an HTML page carrying
     * the failure as a JSON object for its own overlay to render, so the
     * {@code message} field in it is the same text Vite logs. Read best-effort
     * and never load-bearing: the refusal is the verdict, and a page whose
     * shape has moved still fails the apply - it just says so less precisely.
     */
    static String viteErrorMessage(String body, String url) {
        int at = body.indexOf(VITE_ERROR_MESSAGE_KEY);
        if (at < 0) {
            return "the dev server could not compile " + url;
        }
        StringBuilder text = new StringBuilder();
        for (int i = at + VITE_ERROR_MESSAGE_KEY.length(); i < body
                .length(); i++) {
            char c = body.charAt(i);
            if (c == '\\' && i + 1 < body.length()) {
                // A line break becomes the separator the daemon splits the
                // report on; a tab is only ever indentation inside one.
                char next = body.charAt(++i);
                if (next == 'n') {
                    text.append(REPORT_SEPARATOR);
                } else {
                    text.append(next == 't' ? ' ' : next);
                }
            } else if (c == '"') {
                break;
            } else {
                text.append(c);
            }
        }
        String message = text.toString().trim();
        return message.isEmpty() ? "the dev server could not compile " + url
                : message;
    }

    /** The dev server, or {@code null} when the app runs off a dev bundle. */
    private static ViteHandler viteHandler(VaadinService service) {
        return DevModeHandlerManager.getDevModeHandler(service)
                .filter(ViteHandler.class::isInstance)
                .map(ViteHandler.class::cast).orElse(null);
    }

    private static Set<String> activeThemes(VaadinService service) {
        if (service == null) {
            return Set.of();
        }
        try {
            return new LinkedHashSet<>(
                    ThemeUtils.getActiveThemes(service.getContext()));
        } catch (RuntimeException e) {
            return Set.of();
        }
    }

    /**
     * Whether the daemon and the app mean the same directory. A mismatch is not
     * an error here - the daemon logs it and carries on with its own answer -
     * but it is the first thing to look at when an edit is not seen.
     */
    private static String agreesOnFolder(VaadinService service,
            String daemonFolder) {
        if (service == null || daemonFolder == null || daemonFolder.isEmpty()) {
            return "?";
        }
        try {
            Path app = service.getDeploymentConfiguration().getFrontendFolder()
                    .toPath().toAbsolutePath().normalize();
            return String.valueOf(app.equals(
                    Paths.get(daemonFolder).toAbsolutePath().normalize()));
        } catch (RuntimeException e) {
            return "?";
        }
    }

    private static boolean requestBrowserReload() {
        return liveReload().map(reload -> {
            reload.reload();
            return true;
        }).orElse(false);
    }

    private static Optional<BrowserLiveReload> liveReload() {
        VaadinService service = DevLoopRegistration.service();
        return service == null ? Optional.empty()
                : BrowserLiveReloadAccessor.getLiveReloadFromService(service);
    }

    /**
     * Whether the Vite dev server is still alive.
     * <p>
     * Not via {@code DevServerWatchDog}: that runs the other way round - the
     * JVM opens a socket so <em>Vite</em> can notice the JVM died. The dev-mode
     * handler exposes Vite's port, and connecting to an HTTP port is a harmless
     * liveness check.
     *
     * @return the frontend status, as the wire protocol words it
     */
    static String frontendStatus() {
        VaadinService service = DevLoopRegistration.service();
        if (service == null) {
            return "unknown";
        }
        Optional<DevModeHandler> handler = DevModeHandlerManager
                .getDevModeHandler(service);
        if (handler.isEmpty()) {
            return "none";
        }
        String kind = handler.get().getClass().getSimpleName();
        int port = handler.get().getPort();
        if (port <= 0) {
            // Two different states share "no port", and they need different
            // answers: the bundle-building handler never gets one, while a dev
            // server that has not finished booting will. Conflating them would
            // tell an agent to wait for something that is never coming.
            return kind.contains("Bundle") ? "no-dev-server(" + kind + ")"
                    : "starting(" + kind + ")";
        }
        try (Socket probe = new Socket()) {
            probe.connect(new InetSocketAddress(
                    InetAddress.getLoopbackAddress(), port), 750);
            return "up:" + port;
        } catch (IOException e) {
            return "down:" + port;
        }
    }

    /**
     * What the daemon needs to know about this JVM's reload capabilities.
     *
     * @return the reply line
     */
    static String info() {
        Instrumentation inst = instrumentation();
        return "OK instrumentation=" + (inst != null) + " redefineSupported="
                + (inst != null && inst.isRedefineClassesSupported())
                + " hotswapAgent=" + hotswapAgentLoaded() + " hotswapper="
                + DevLoopRegistration.hotswapper().isPresent()
                + " enhancedRedefinition=" + enhancedRedefinition()
                + " frontend=" + frontendStatus();
    }

    private static boolean hotswapAgentLoaded() {
        try {
            Class.forName("org.hotswap.agent.HotswapAgent", false,
                    ClassLoader.getSystemClassLoader());
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Enhanced redefinition is a JVM feature, not a HotswapAgent one, so it is
     * detected separately - the two can be present independently.
     */
    private static boolean enhancedRedefinition() {
        return ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
                .anyMatch(
                        arg -> arg.contains("AllowEnhancedClassRedefinition"));
    }

    /**
     * Whether Flow will visibly refresh anything on account of this class.
     * <p>
     * {@code onHotswap} refreshes what Flow owns: component instances and the
     * route registry. A class that is neither - a formatter, a mapper, a plain
     * helper called from a renderer - is redefined and live, and yet nothing
     * re-renders, because a Grid's cell content was rendered on the server and
     * pushed to the browser once. So the connector says which redefined classes
     * Flow will act on, and the daemon reports the rest as live but not yet
     * visible rather than simply stable.
     */
    private static boolean isUiRefreshed(Class<?> type) {
        if (Component.class.isAssignableFrom(type)) {
            return true;
        }
        // A route target is refreshed through the registry, and a layout or a
        // service init listener changes what Flow builds, so all of them make
        // onHotswap do visible work.
        return hasAnnotation(type, "com.vaadin.flow.router.Route",
                "com.vaadin.flow.router.RouteAlias",
                "com.vaadin.flow.router.Layout");
    }

    /**
     * Sorts one class into the sets the daemon decides on, by simple name.
     * <p>
     * Asked of the class the application is running, before the redefine
     * replaces it. What the new bytes add is a separate question, and
     * {@link #declaresEntity} is where it is asked.
     */
    private static void classify(Class<?> type, Set<String> entities,
            Set<String> beans, Set<String> uiClasses) {
        if (isEntity(type)) {
            entities.add(simple(type.getName()));
        }
        if (isSpringBean(type)) {
            beans.add(simple(type.getName()));
        }
        if (isUiRefreshed(type)) {
            uiClasses.add(simple(type.getName()));
        }
    }

    private static boolean isEntity(Class<?> type) {
        return hasAnnotation(type, "jakarta.persistence.Entity",
                "jakarta.persistence.MappedSuperclass",
                "jakarta.persistence.Embeddable");
    }

    /**
     * Whether the compiled bytes carry a JPA annotation, read from the class
     * file rather than from the class once it is loaded.
     * <p>
     * The loaded class cannot answer this. {@link #isEntity} reports what the
     * application has been running with, which is the right question for an
     * annotation being taken away and the wrong one for an annotation being
     * added. Asking it again after the redefine looks like the fix and is not:
     * on a JVM with enhanced class redefinition the class is replaced rather
     * than edited in place, and the reflective view of it - annotations
     * included - is refreshed by HotswapAgent's own cache clearing, which is
     * not ordered against this reply. Measured here, that made the answer
     * depend on the timing of another thread. The bytes are what the JVM was
     * handed, they say the same thing on every JVM, and they are already in
     * hand.
     * <p>
     * A descriptor in the constant pool is not proof that the annotation is on
     * the class - it could sit on a member, or be a type the class merely
     * mentions - so this over-reports rather than under-reports. That is the
     * right way round: the cost of a false positive is a restart that was not
     * needed, and the cost of a false negative is {@code Stable} over a mapping
     * the application never had.
     */
    static boolean declaresEntity(byte[] bytes) {
        return declares(bytes, ENTITY_DESCRIPTORS);
    }

    /**
     * Whether the compiled bytes carry a Spring stereotype, read from the class
     * file because there is no loaded class to ask.
     * <p>
     * This is the question {@link #isSpringBean} cannot answer: it reports what
     * the application has been running with, and the class this is asked about
     * is one the application has never run at all.
     * <p>
     * It errs in both directions, unlike {@link #declaresEntity}, and the
     * asymmetry is worth knowing before trusting the answer. A descriptor in
     * the constant pool is not proof that the annotation is on the class - it
     * could sit on a member, or be a type the class merely mentions - which
     * costs a restart that was not needed. In the other direction, a stereotype
     * composed through a meta-annotation is invisible: a project's own
     * {@code @MyService}, itself annotated {@code @Service}, puts only
     * {@code @MyService} in this class's pool, and the annotation type whose
     * pool would say the rest is a separate class file.
     * {@link #BEAN_DESCRIPTORS} names the composed stereotypes Spring itself
     * ships; a project's own are a restart its author still has to ask for, and
     * the same limit as {@link #hasAnnotation}, which resolves one level of
     * meta-annotation and no more.
     */
    static boolean declaresSpringBean(byte[] bytes) {
        return declares(bytes, BEAN_DESCRIPTORS);
    }

    /**
     * Whether any of these annotation descriptors appears in the class file's
     * constant pool.
     */
    private static boolean declares(byte[] bytes, List<String> descriptors) {
        // ISO-8859-1 maps every byte to the char of the same value, so a
        // substring search over it is an exact byte search - and a descriptor
        // is ASCII, which the class file's modified UTF-8 encodes unchanged.
        String constants = new String(bytes, StandardCharsets.ISO_8859_1);
        return descriptors.stream().anyMatch(constants::contains);
    }

    /**
     * Whether this loaded class is a proxy generated over some other type.
     * <p>
     * This is the check that catches what {@link #isSpringBean} cannot: not
     * every Spring-managed type carries an annotation. A Spring Data repository
     * is a bare interface registered by {@code @EnableJpaRepositories}, and its
     * live bean is a JDK proxy built from that interface's members as they were
     * when the context started. Adding a method to the interface therefore adds
     * it to nothing that runs - and for a repository the method never even
     * becomes a query, since derivation happened at startup too. Asking Spring
     * would need Spring on the classpath; the generated proxy is evidence
     * enough and is already loaded in this JVM.
     */
    private static boolean isProxy(Class<?> type) {
        if (Proxy.isProxyClass(type)) {
            return true;
        }
        // Subclass proxies, which is what Spring generates for a class-based
        // bean - @Transactional and friends.
        String name = type.getName();
        return name.contains("$$SpringCGLIB$$")
                || name.contains("$$EnhancerBySpringCGLIB$$")
                || name.contains("$$EnhancerByCGLIB$$");
    }

    private static boolean isSpringBean(Class<?> type) {
        return hasAnnotation(type, "org.springframework.stereotype.Component",
                "org.springframework.stereotype.Service",
                "org.springframework.stereotype.Repository",
                "org.springframework.stereotype.Controller",
                "org.springframework.transaction.annotation.Transactional");
    }

    /**
     * Name-based so the connector needs no compile-time dependency on Spring or
     * JPA; also checks one level of meta-annotation, which is how
     * {@code @Service} and friends are composed.
     */
    private static boolean hasAnnotation(Class<?> type, String... wanted) {
        Set<String> names = new LinkedHashSet<>();
        for (java.lang.annotation.Annotation annotation : type
                .getAnnotations()) {
            names.add(annotation.annotationType().getName());
            for (java.lang.annotation.Annotation meta : annotation
                    .annotationType().getAnnotations()) {
                names.add(meta.annotationType().getName());
            }
        }
        for (String candidate : wanted) {
            if (names.contains(candidate)) {
                return true;
            }
        }
        return false;
    }

    private static Instrumentation instrumentation() {
        try {
            Object value = ClassLoader.getSystemClassLoader()
                    .loadClass(AGENT_CLASS).getMethod("get").invoke(null);
            if (value instanceof Instrumentation inst) {
                return inst;
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            // No agent on this JVM, or one too old to answer. Either way the
            // fallback below is the remaining chance, and a missing handle is
            // reported by the caller as "no instrumentation" rather than here.
            LOGGER.debug("no instrumentation handle from {}", AGENT_CLASS, e);
        }
        Object legacy = System.getProperties().get(INSTRUMENTATION_PROPERTY);
        return legacy instanceof Instrumentation inst ? inst : null;
    }

    /**
     * A stable fingerprint of a class's declared members, used to tell a
     * method-body change from one that alters the class's shape.
     */
    private static String members(Class<?> type) {
        List<String> signatures = new ArrayList<>();
        for (Method method : type.getDeclaredMethods()) {
            signatures.add("m:" + method.getName()
                    + Arrays.toString(method.getParameterTypes()));
        }
        for (Field field : type.getDeclaredFields()) {
            signatures.add(
                    "f:" + field.getName() + ":" + field.getType().getName());
        }
        signatures.sort(Comparator.naturalOrder());
        return String.join(";", signatures);
    }

    /**
     * The frontend imports a class <em>declares</em>, as one comparable string.
     * <p>
     * These annotations are read by the build, not at runtime: {@code JsModule}
     * and friends end up in {@code generated-flow-imports.js}, which
     * {@code TaskUpdateImports} writes during startup, and the browser reaches
     * them through a bundle chunk keyed by class name. So adding one to a
     * running application cannot work however cleanly the class redefines - the
     * chunk the client would load does not contain the new import. The daemon
     * escalates to a restart on this, and the restart regenerates the imports
     * and rebuilds the bundle.
     * <p>
     * <b>Declared only, and that is the whole point.</b> This value exists to
     * be compared against the same class's own previous value across a
     * redefine, and an inherited {@code @JsModule} belongs to a supertype that
     * this edit did not recompile. A supertype the project does recompile is in
     * the same change set and answers for itself, and an edit that changes
     * <em>which</em> supertype or interface the class has is what
     * {@link #hierarchy} is for - so nothing is lost by not reading the
     * inherited closure here.
     * <p>
     * Reading the inherited closure instead was measured to escalate an
     * ordinary method-body edit - changing a label in a view whose supertype
     * declares imports, which is every real Vaadin view - to a restart. Two
     * things made it fragile, and both go away here. All of these annotations
     * are {@code @Inherited}, so a supertype's annotation is already reported
     * on the subclass and {@code AnnotationReader}'s own superclass walk then
     * counted it a second time. And the closure is resolved through the class
     * loader, so two copies of one class in two loaders do not have to agree
     * about it - which is exactly what the comparison ran into.
     * <p>
     * {@code @StyleSheet} is deliberately absent: those are live already, added
     * and removed by {@code StyleSheetHotswapper} without a rebuild, and
     * restarting for one would be a regression.
     */
    // Package-private so the reads can be asserted directly.
    static String frontendDependencies(Class<?> type) {
        return frontendDependencies(type, false);
    }

    /**
     * What the given class declares that only a restart brings to the browser,
     * as {@link #frontendDependencies(Class)} reads it.
     * <p>
     * With {@code stringsAllowed}, the result leaves out JavaScript that the
     * server sends as a string when the development bundle lacks it. That is
     * the functions of a JavaScript definition and the event data and filter of
     * a DOM event type that can run as a string, by the rule of the bundle
     * check at startup. So editing them needs no restart. A function that only
     * works from the bundle is still part of the result. So is every function
     * of an interface that is not a definition itself, such as one that a
     * definition only extends.
     *
     * @param type
     *            the class, not {@code null}
     * @param stringsAllowed
     *            {@code true} when the Content Security Policy mode lets the
     *            server send such JavaScript as a string
     * @return the dependencies, as one comparable string
     */
    // Package-private so the reads can be asserted directly.
    static String frontendDependencies(Class<?> type, boolean stringsAllowed) {
        Set<String> sentAsStrings = stringsAllowed
                ? functionsRunningWithoutBundle(type)
                : Set.of();
        List<String> imports = new ArrayList<>();
        for (JsModule annotation : type
                .getDeclaredAnnotationsByType(JsModule.class)) {
            imports.add("js:" + annotation.value());
        }
        for (JavaScript annotation : type
                .getDeclaredAnnotationsByType(JavaScript.class)) {
            imports.add("script:" + annotation.value());
        }
        for (CssImport annotation : type
                .getDeclaredAnnotationsByType(CssImport.class)) {
            imports.add("css:" + annotation.value() + ":" + annotation.id()
                    + ":" + annotation.themeFor());
        }
        // The JavaScript a JavaScript definition declares is generated into
        // the bundle by the build, exactly like the imports above, so an
        // edited expression or a method added or removed only reaches the
        // browser through a restart that regenerates the file and rebuilds the
        // bundle. What identifies a function is what it runs, so that is what
        // the fingerprint is made of: renaming a method annotated with
        // @JsExpression changes nothing the browser has, and editing what it
        // declares changes everything. Renaming a method without the
        // annotation edits what it declares, as it calls the method of the
        // same name on the element. Any
        // interface counts, not only a definition: an interface that is only
        // extended by one does not need @JsDefinition, and its methods are
        // generated as part of every definition that extends it.
        if (type.isInterface()) {
            for (Method method : ReflectTools.getCurrentPublicMethods(type)) {
                if (JsCall.declaredExpression(method) != null) {
                    String fingerprint = fingerprintOf(type, method);
                    if (!sentAsStrings.contains(fingerprint)) {
                        // The attribute leaves the identifier as it is, and
                        // an interface that a definition only extends is
                        // redefined without the definition
                        imports.add("jsdefinition:" + fingerprint
                                + (requiresBundle(method) ? ":requiresBundle"
                                        : ""));
                    }
                }
            }
            // A fallback interface also puts the filters and event data it
            // lists into the bundle, and its calls are generated apart from
            // other calls, so marking or unmarking it changes their functions
            JsStringFallback fallback = type
                    .getAnnotation(JsStringFallback.class);
            if (fallback != null) {
                imports.add("jsstringfallback");
                for (String filter : fallback.filters()) {
                    imports.add("eventfilter:"
                            + BundledEventData.getFunctionId(filter));
                }
                for (String eventData : fallback.eventData()) {
                    imports.add("eventdata:"
                            + BundledEventData.getFunctionId(eventData));
                }
            }
        }
        // The names a snippet type of the application declares are the
        // parameters of every generated function that returns it, which lives
        // in the bundle as well, so editing them needs the same restart even
        // though no definition is redefined along with the type
        if (JsDefinitionProxy.isApplicationSnippetType(type)) {
            JsFunctionParameterNames parameterNames = type
                    .getDeclaredAnnotation(JsFunctionParameterNames.class);
            imports.add("jssnippet:" + (parameterNames == null ? ""
                    : String.join(",", parameterNames.value())));
        }
        // An @EventData value or a @DomEvent filter that the client would
        // compile is generated into the bundle in the same way, and identified
        // by the same kind of hash
        if (type.isAnnotationPresent(DomEvent.class)
                && ComponentEvent.class.isAssignableFrom(type)) {
            imports.addAll(eventDataFingerprints(type).stream()
                    .filter(fingerprint -> !sentAsStrings.contains(fingerprint
                            .substring(fingerprint.indexOf(':') + 1)))
                    .toList());
        }
        for (NpmPackage npmPackage : type
                .getDeclaredAnnotationsByType(NpmPackage.class)) {
            imports.add(
                    "npm:" + npmPackage.value() + "@" + npmPackage.version());
        }
        // @Theme in particular has to sit on the AppShellConfigurator, which is
        // never a Component - so reading it only from Components meant a theme
        // could be added, changed or removed, redefine cleanly, and be reported
        // Stable over a bundle that has no imports for it.
        Theme theme = type.getDeclaredAnnotation(Theme.class);
        if (theme != null) {
            // Variant and theme class alongside the name: all three are read
            // while the application starts, so a change to any of them is the
            // same kind of change.
            imports.add("theme:" + theme.value() + ":" + theme.variant() + ":"
                    + theme.themeClass().getName());
        }
        imports.sort(Comparator.naturalOrder());
        return String.join(";", imports);
    }

    /**
     * Whether the server sends JavaScript that the development bundle lacks as
     * a string, which it does when the Content Security Policy mode is off.
     * Without a service, nothing is taken to be sent as a string.
     */
    private static boolean isSentAsStringsWhenNotBundled() {
        return isSentAsStringsWhenNotBundled(DevLoopRegistration.service());
    }

    // Package-private so the mode gate can be asserted directly.
    static boolean isSentAsStringsWhenNotBundled(VaadinService service) {
        return service != null && service.getDeploymentConfiguration()
                .getContentSecurityPolicyMode() == ContentSecurityPolicyMode.OFF;
    }

    /**
     * The identifiers of the functions of a JavaScript definition or a DOM
     * event type that can be sent as a string, or none for any other type or
     * when the type can not be rendered.
     */
    private static Set<String> functionsRunningWithoutBundle(Class<?> type) {
        boolean definition = JsDefinitionProxy.isDefinition(type);
        boolean event = type.isAnnotationPresent(DomEvent.class)
                && ComponentEvent.class.isAssignableFrom(type);
        if (!definition && !event) {
            return Set.of();
        }
        try {
            return TaskGenerateJsDefinitions
                    .findFunctionsRunningWithoutBundle(type);
        } catch (RuntimeException e) {
            // Fingerprinted in full, so the restart reports what is wrong
            LOGGER.debug("Fingerprinting {} in full", type, e);
            return Set.of();
        }
    }

    /**
     * What identifies the functions the build generates for the
     * {@link com.vaadin.flow.component.EventData} values and the
     * {@link DomEvent#filter()} of a DOM event type. Scanned without a cache,
     * as the build does, so the comparison sees what the class declares now.
     */
    private static List<String> eventDataFingerprints(Class<?> type) {
        List<String> fingerprints = new ArrayList<>(
                bundledEventDataFingerprints(type));
        String filter = BundledEventData.getBundledFilter(type);
        if (filter != null) {
            fingerprints.add(
                    "eventfilter:" + BundledEventData.getFunctionId(filter));
        }
        return fingerprints;
    }

    @SuppressWarnings("unchecked")
    private static List<String> bundledEventDataFingerprints(Class<?> type) {
        try {
            return BundledEventData
                    .getBundledEventData(
                            (Class<? extends ComponentEvent<?>>) type)
                    .stream()
                    .map(expression -> "eventdata:"
                            + BundledEventData.getFunctionId(expression))
                    .toList();
        } catch (IllegalArgumentException e) {
            // An event the build leaves out: what is wrong with it still tells
            // one edit from another, and listening to it reports the reason
            LOGGER.debug("Fingerprinting {} by why it can not be listened to",
                    type, e);
            return List.of("eventdata:invalid:" + e.getMessage());
        }
    }

    private static boolean requiresBundle(Method method) {
        JsExpression expression = method.getAnnotation(JsExpression.class);
        return expression != null && expression.requiresBundle();
    }

    /**
     * What identifies the function the build generates for a method of a
     * JavaScript definition, which covers everything the generated function is
     * made of: for a snippet, the names it is called with as well.
     */
    private static String fingerprintOf(Class<?> type, Method method) {
        try {
            // The identifier the build gives the function, which differs from
            // that of the call for a method that stands in for a string
            return JsStringFallbacks.functionId(type, method);
        } catch (IllegalArgumentException e) {
            // Names the build can not generate a function with: what was
            // declared is still what tells one edit from another, and the
            // restart that follows reports what is wrong with it
            LOGGER.debug("Fingerprinting {} by why it can not be generated",
                    method, e);
            return "invalid:" + e.getMessage();
        }
    }

    /**
     * The supertypes a class names, as one comparable string.
     * <p>
     * {@link #frontendDependencies} reads what a class declares itself, which
     * leaves one kind of edit invisible: changing the {@code extends} or
     * {@code implements} clause. {@code @JsModule} and friends are
     * {@code @Inherited} across classes, and an interface can carry them as
     * well, so a class that starts implementing an annotated mixin - or swaps a
     * plain base class for an annotated one - needs imports that
     * {@code generated-flow-imports.js} does not have, while declaring exactly
     * what it declared before. An enhanced-redefinition JVM accepts such a
     * change, so nothing else would catch it either: the apply would report
     * Stable over a bundle the page cannot load its new import from.
     * <p>
     * Read after the redefine, as the net under {@link #hierarchyOf}, which
     * decides the same question from the bytes before anything is redefined.
     * This one still answers for a class file that parser could not read.
     * <p>
     * Names rather than the annotations those supertypes declare, deliberately.
     * Reading a supertype's annotations means reading the inherited closure
     * again, which is what escalated ordinary method-body edits before - see
     * {@link #frontendDependencies}. A name is a plain string: it is stable
     * across a redefine, it compares two reads of one class rather than two
     * class loaders' copies of a library, and it cannot be read twice. The
     * price is that a hierarchy change with no frontend imports in it restarts
     * too, which is a rare edit and a safe answer to it.
     * <p>
     * Only what the class itself names. A supertype that changed its own
     * hierarchy was recompiled, so it is in the same change set and reports it
     * under its own name.
     *
     * @param type
     *            the class to fingerprint
     * @return the supertype and interfaces it names
     */
    // Package-private so the reads can be asserted directly.
    static String hierarchy(Class<?> type) {
        List<String> names = new ArrayList<>();
        Class<?> supertype = type.getSuperclass();
        names.add("extends:"
                + (supertype == null ? "none" : supertype.getName()));
        List<String> interfaces = new ArrayList<>();
        for (Class<?> implemented : type.getInterfaces()) {
            interfaces.add("implements:" + implemented.getName());
        }
        // Sorted because the order the compiler reports them in is the order
        // they were written in, and moving one along the clause is not a
        // change to what the class is.
        interfaces.sort(Comparator.naturalOrder());
        names.addAll(interfaces);
        return String.join(";", names);
    }

    /**
     * The same fingerprint, read out of the bytes the JVM is about to be given.
     * <p>
     * This is the half that matters, and it is deliberately asked before
     * anything is redefined. A hierarchy change is not a change a redefine can
     * make live - the imports a new supertype brings are read into
     * {@code generated-flow-imports.js} at startup - so the redefine is pure
     * cost, and on an enhanced-redefinition JVM it is not free: handing one a
     * class whose supertype moved has been observed to take the application JVM
     * down inside the heap walk that follows it ({@code DcevmSharedGC} on JBR
     * 25.0.2, {@code EXCEPTION_ACCESS_VIOLATION}). Deciding from the bytes
     * costs nothing, restarts the application either way, and never asks the
     * JVM to do it.
     * <p>
     * The bytes rather than the class afterwards, for the reason
     * {@link #declaresEntity} gives as well: after a redefine the reflective
     * view is rebuilt by HotswapAgent's cache clearing, which is not ordered
     * against this reply, so reading it makes the answer depend on another
     * thread's timing. The bytes say the same thing on every JVM and are
     * already in hand.
     * <p>
     * Only the class file's own header is read - the constant pool, then
     * {@code super_class} and {@code interfaces} - and anything unreadable
     * answers {@code null} rather than a guess, which leaves
     * {@link #hierarchy}'s reading after the redefine as the net.
     *
     * @param bytes
     *            a class file
     * @return its supertype and interfaces in {@link #hierarchy}'s format, or
     *         {@code null} when the file cannot be read
     */
    // Package-private so the reads can be asserted directly.
    static String hierarchyOf(byte[] bytes) {
        try {
            ByteBuffer file = ByteBuffer.wrap(bytes);
            if (file.getInt() != 0xCAFEBABE) {
                return null;
            }
            file.getInt(); // minor and major version
            String[] utf8 = new String[Short.toUnsignedInt(file.getShort())];
            int[] classNameIndex = new int[utf8.length];
            readConstantPool(file, utf8, classNameIndex);
            boolean isInterface = (file.getShort() & 0x0200) != 0;
            file.getShort(); // this_class, which is this class by definition
            List<String> names = new ArrayList<>();
            // An interface's super_class is java/lang/Object in the class file
            // and null through reflection; "none" is what both sides say.
            String supertype = classNameAt(file.getShort(), utf8,
                    classNameIndex);
            names.add("extends:"
                    + (isInterface || supertype == null ? "none" : supertype));
            List<String> interfaces = new ArrayList<>();
            int count = Short.toUnsignedInt(file.getShort());
            for (int index = 0; index < count; index++) {
                String implemented = classNameAt(file.getShort(), utf8,
                        classNameIndex);
                if (implemented == null) {
                    return null;
                }
                interfaces.add("implements:" + implemented);
            }
            interfaces.sort(Comparator.naturalOrder());
            names.addAll(interfaces);
            return String.join(";", names);
        } catch (RuntimeException e) {
            // A class file this cannot read is not a failure: the reading after
            // the redefine still answers, and every other check is unaffected.
            return null;
        }
    }

    /**
     * Walks the constant pool, keeping only what naming a supertype needs: the
     * UTF-8 entries and, for each {@code CONSTANT_Class}, the entry its name is
     * in.
     */
    private static void readConstantPool(ByteBuffer file, String[] utf8,
            int[] classNameIndex) {
        for (int index = 1; index < utf8.length; index++) {
            int tag = Byte.toUnsignedInt(file.get());
            switch (tag) {
            case 1 -> { // Utf8
                byte[] text = new byte[Short.toUnsignedInt(file.getShort())];
                file.get(text);
                utf8[index] = new String(text, StandardCharsets.UTF_8);
            }
            case 7, 8, 16, 19, 20 -> // Class, String, MethodType, Module,
                                     // Package: one index each
                classNameIndex[index] = Short.toUnsignedInt(file.getShort());
            case 15 -> { // MethodHandle: a kind and an index
                file.get();
                file.getShort();
            }
            case 5, 6 -> { // Long and Double take two pool slots
                file.getLong();
                index++;
            }
            case 3, 4, 9, 10, 11, 12, 17, 18 -> file.getInt();
            default -> throw new IllegalStateException(
                    "unknown constant pool tag " + tag);
            }
        }
    }

    /** One {@code CONSTANT_Class} entry as a binary name. */
    private static String classNameAt(short entry, String[] utf8,
            int[] classNameIndex) {
        int index = Short.toUnsignedInt(entry);
        if (index == 0 || index >= classNameIndex.length) {
            // super_class is 0 for java.lang.Object alone, which has none.
            return null;
        }
        String internal = utf8[classNameIndex[index]];
        return internal == null ? null : internal.replace('/', '.');
    }

    /**
     * Whether a loaded class is the application's own copy.
     * <p>
     * A binary name is not unique in a running JVM, and under a build-plugin
     * runtime it is routinely not: the build runs in the same JVM as the
     * application, and the Vaadin Maven plugin scans the project through a
     * class loader of its own, so a second copy of every scanned class is
     * loaded and never used to serve anything. Redefining it is work for nobody
     * - and each copy is one more class for HotswapAgent to transform in one
     * more class loader, which is where the transform failures that escalate an
     * apply have come from.
     * <p>
     * The application's loader is the one that loaded this connector: the
     * connector travels with the application, in {@code WEB-INF/lib} for a WAR
     * and on the class path for a main-class launch, so it is the application's
     * by construction. Descendants count too, because a framework is entitled
     * to load application code in a child loader; anything else - a build
     * plugin's scanning loader, a parent that merely happens to see the same
     * jar - does not.
     *
     * @param candidate
     *            a loaded class
     * @return {@code true} if it belongs to the application
     */
    static boolean ownedByApplication(Class<?> candidate) {
        return ownedBy(candidate.getClassLoader(),
                DevLoopRedefiner.class.getClassLoader());
    }

    /**
     * Whether {@code loader} is {@code owner} or descends from it.
     *
     * @param loader
     *            the class loader a copy was loaded by
     * @param owner
     *            the application's own class loader
     * @return {@code true} if the copy is the application's
     */
    static boolean ownedBy(ClassLoader loader, ClassLoader owner) {
        if (owner == null) {
            // The connector itself is on the boot class path, which no real
            // deployment does; claiming nothing is the application's would
            // redefine nothing at all.
            return true;
        }
        for (ClassLoader walk = loader; walk != null; walk = walk.getParent()) {
            if (walk == owner) {
                return true;
            }
        }
        return false;
    }

    private static String simple(String binaryName) {
        return binaryName.substring(binaryName.lastIndexOf('.') + 1);
    }

    private static String join(Set<String> values) {
        return values.isEmpty() ? "-" : String.join("|", values);
    }

    private static String oneLine(String value) {
        return value == null ? "null" : value.replaceAll("\\s+", " ").trim();
    }
}
