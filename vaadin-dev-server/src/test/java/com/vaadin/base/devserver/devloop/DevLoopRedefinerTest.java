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
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.ComponentEvent;
import com.vaadin.flow.component.DomEvent;
import com.vaadin.flow.component.EventData;
import com.vaadin.flow.component.Tag;
import com.vaadin.flow.component.dependency.JsModule;
import com.vaadin.flow.component.dependency.NpmPackage;
import com.vaadin.flow.component.internal.BundledEventData;
import com.vaadin.flow.component.page.AppShellConfigurator;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.dom.JsFunction;
import com.vaadin.flow.function.DeploymentConfiguration;
import com.vaadin.flow.internal.FrontendUtils;
import com.vaadin.flow.internal.JsStringFallbacks;
import com.vaadin.flow.js.JsCall;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.JsDefinitionImport;
import com.vaadin.flow.js.JsExpression;
import com.vaadin.flow.js.JsFunctionParameterNames;
import com.vaadin.flow.js.JsInvokers;
import com.vaadin.flow.js.JsSnippet;
import com.vaadin.flow.js.JsSnippets;
import com.vaadin.flow.js.JsStringFallback;
import com.vaadin.flow.server.ContentSecurityPolicyMode;
import com.vaadin.flow.server.MockVaadinServletService;
import com.vaadin.flow.server.Mode;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.startup.ApplicationConfiguration;
import com.vaadin.flow.server.startup.ApplicationConfigurationFactory;
import com.vaadin.flow.theme.Theme;
import com.vaadin.tests.util.MockDeploymentConfiguration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The connector must always answer exactly one line, even on failure, or the
 * daemon blocks waiting for a reply that is not coming.
 * <p>
 * Of the reply itself, what is unit-testable is what needs no running
 * application: the no-agent and no-hotswapper paths, the decision
 * {@code inspect} reaches about a change-set, and the questions asked of a
 * class or of its compiled bytes. Defining a class and refreshing Flow need a
 * real {@code Instrumentation} handle and a live service, and are covered end
 * to end in {@code flow-tests/test-devloop}.
 */
class DevLoopRedefinerTest {

    private static final String SHOUT_EXPRESSION = "window.alert([$0, ...$1].join(' '))";

    @Test
    void redefine_withoutAnAgent_reportsTheReasonInTheProtocolVocabulary() {
        String reply = DevLoopRedefiner.redefine("com.example.Foo");

        // The daemon parses "status" from the first token and escalates to a
        // restart on anything but OK, so the kind has to be machine-readable.
        assertTrue(reply.startsWith("ERR kind="), reply);
        assertTrue(reply.contains("kind=no-agent")
                || reply.contains("kind=no-hotswapper"), reply);
    }

    @Test
    void resources_withoutAHotswapper_reportsIt() {
        String reply = DevLoopRedefiner.resources("/tmp/a.css");

        assertTrue(reply.startsWith("ERR kind=no-hotswapper"), reply);
    }

    @Test
    void info_answersEvenWithNothingRegistered() {
        String reply = DevLoopRedefiner.info();

        // status() is what a daemon reads first; an unregistered app still has
        // to say so in one line rather than throw.
        assertTrue(reply.startsWith("OK "), reply);
        assertTrue(reply.contains("hotswapper=false"), reply);
        assertTrue(reply.contains("frontend=unknown"), reply);
    }

    @Test
    void frontendStatus_withoutAService_isUnknown() {
        assertTrue("unknown".equals(DevLoopRedefiner.frontendStatus()));
    }

    @Test
    void theme_withoutAService_reportsIt() {
        String reply = DevLoopRedefiner.theme("/tmp/themes/t/styles.css");

        assertTrue(reply.startsWith("ERR kind=no-service"), reply);
    }

    @Test
    void reload_withoutABrowser_stillAnswersInOneLine() {
        String reply = DevLoopRedefiner.reload();

        // No live reload to ask means no browser was reloaded, which is a fact
        // the daemon reports rather than an error it fails on.
        assertTrue(reply.equals("OK reloaded=false"), reply);
    }

    @Test
    void publicRootOf_takesTheLastWholeSegment() {
        // The marker directory is part of the root: the URL the browser knows
        // is the path below it, so a root short by one segment pushes CSS under
        // a URL that matches nothing on the page.
        assertEquals(file("/p/src/main/resources/META-INF/resources"),
                DevLoopRedefiner.publicRootOf(
                        "/p/src/main/resources/META-INF/resources/app.css"));

        // "/resources/" also occurs in "src/main/resources", earlier. Taking
        // the first match would make the URL "META-INF/resources/app.css"
        // above, and "resources/a.css" here.
        assertEquals(file("/p/src/main/resources/resources"), DevLoopRedefiner
                .publicRootOf("/p/src/main/resources/resources/a.css"));

        // A directory named like a marker anywhere above the real root must not
        // win, however deep the checkout sits.
        assertEquals(file("/static-site/p/src/main/resources/static"),
                DevLoopRedefiner.publicRootOf(
                        "/static-site/p/src/main/resources/static/a.css"));

        assertEquals(file("C:/p/src/main/webapp"), DevLoopRedefiner
                .publicRootOf("C:\\p\\src\\main\\webapp\\css\\a.css"));

        // Under no public root at all, so there is nothing to resolve against
        // and the caller falls back to a reload.
        assertNull(DevLoopRedefiner
                .publicRootOf("/p/src/main/java/com/example/View.java"));
    }

    private static File file(String path) {
        return new File(path);
    }

    /** Where {@code @Theme} has to sit, and it is never a Component. */
    @Theme(value = "my-theme", variant = "dark")
    static class ThemedAppShell implements AppShellConfigurator {
    }

    /** {@code @JsModule} and friends are not Component-only either. */
    @JsModule("./holder.js")
    @NpmPackage(value = "some-pkg", version = "1.2.3")
    static class PlainFrontendHolder {
    }

    @Tag("some-view")
    @JsModule("./view.js")
    static class SomeView extends Component {
    }

    static class NothingDeclared {
    }

    @JsDefinition
    interface GreeterJs extends JsInvokers {
        @JsExpression("window.alert($0)")
        void showGreeting(String greeting);

        @JsExpression(SHOUT_EXPRESSION)
        void shout(String greeting, Object... names);
    }

    @JsDefinition
    interface LoggerJs extends JsSnippets {
        @JsExpression("console.log($0, value)")
        @JsFunctionParameterNames("value")
        JsFunction createLogger(String prefix);
    }

    @JsDefinition
    interface RenamedParameterLoggerJs extends JsSnippets {
        @JsExpression("console.log($0, value)")
        @JsFunctionParameterNames("message")
        JsFunction createLogger(String prefix);
    }

    @JsDefinition
    interface UnwrappedLoggerJs extends JsSnippets {
        @JsExpression("console.log($0, value)")
        JsFunction createLogger(String prefix);
    }

    @JsDefinition
    interface InvalidNameLoggerJs extends JsSnippets {
        @JsExpression("console.log($0, value)")
        @JsFunctionParameterNames("class")
        JsFunction createLogger(String prefix);
    }

    @JsDefinition
    interface EditedGreeterJs extends JsInvokers {
        @JsExpression("window.alert('edited ' + $0)")
        void showGreeting(String greeting);
    }

    /**
     * A view over a component supertype that carries imports of its own, which
     * is every real Vaadin view: {@code MainView extends VerticalLayout}.
     */
    static class ViewOverAnImportingSupertype extends SomeView {
    }

    /** An interface carrying imports, which is not @Inherited at all. */
    @JsModule("./mixin.js")
    interface ImportingMixin {
    }

    /** The same view after {@code implements ImportingMixin} was added. */
    static class ViewWithTheMixin extends SomeView implements ImportingMixin {
    }

    /** And after its base class was swapped for the annotated one. */
    static class ViewOverAnotherBase extends SomeView {
    }

    @Test
    void frontendDependencies_seesTheThemeOnAnAppShellThatIsNoComponent() {
        // @Theme belongs on the AppShellConfigurator, which is never a
        // Component. Read only from Components, it is invisible - so adding or
        // changing a theme redefines cleanly, reports frontendImports=-, and
        // apply calls Stable over a theme the build never generated imports
        // for.
        String imports = DevLoopRedefiner
                .frontendDependencies(ThemedAppShell.class);

        assertTrue(imports.contains("theme:my-theme"), imports);
        // The variant is read at startup the same way the name is, so a change
        // to it is the same kind of change.
        assertTrue(imports.contains("dark"), imports);
    }

    @Test
    void frontendDependencies_seesTheParametersASnippetIsCalledWith() {
        // The names a snippet is called with are parameters of the generated
        // function, so renaming one, or wrapping no function at all, changes
        // what the browser has to run even though the expression stays the
        // same
        String imports = DevLoopRedefiner.frontendDependencies(LoggerJs.class);

        assertNotEquals(imports, DevLoopRedefiner
                .frontendDependencies(RenamedParameterLoggerJs.class));
        assertNotEquals(imports,
                DevLoopRedefiner.frontendDependencies(UnwrappedLoggerJs.class));
    }

    @JsDefinition
    @JsStringFallback(filters = "event.key === 'Escape'")
    interface EscapeFallbacks extends JsInvokers {
        @JsExpression("this.focus()")
        void focus();
    }

    @JsDefinition
    @JsStringFallback(filters = "event.key === 'Enter'")
    interface EnterFallbacks extends JsInvokers {
        @JsExpression("this.focus()")
        void focus();
    }

    @JsDefinition
    interface UnmarkedFallbacks extends JsInvokers {
        @JsExpression("this.focus()")
        void focus();
    }

    @Test
    void frontendDependencies_seesWhatAStringFallbackLists() {
        // The listed filters are functions of the bundle, and a marked
        // interface generates its calls apart from other calls, while no
        // method changes in either case
        String imports = DevLoopRedefiner
                .frontendDependencies(EscapeFallbacks.class);

        assertNotEquals(imports,
                DevLoopRedefiner.frontendDependencies(EnterFallbacks.class));
        assertNotEquals(imports,
                DevLoopRedefiner.frontendDependencies(UnmarkedFallbacks.class));
    }

    @JsDefinition
    @JsDefinitionImport(from = "./grid.js", namespace = "grid")
    interface GridImportJs extends JsInvokers {
        @JsExpression("grid.refresh(this)")
        void refresh();
    }

    @JsDefinition
    @JsDefinitionImport(from = "./grid.js", namespace = "grid", exports = "refresh")
    interface GridImportWithExportJs extends JsInvokers {
        @JsExpression("grid.refresh(this)")
        void refresh();
    }

    @Test
    void frontendDependencies_seesTheImportsOfADefinition() {
        // The names are parameters of the generated function, so importing
        // one more export changes what the browser has to run while the
        // module and the expression stay the same
        assertNotEquals(
                DevLoopRedefiner.frontendDependencies(GridImportJs.class),
                DevLoopRedefiner
                        .frontendDependencies(GridImportWithExportJs.class));
    }

    // Only extended by definitions, so not annotated
    interface ScrollableJs extends JsInvokers {
        @JsExpression("this.scrollTop = $0")
        void scrollTo(int top);
    }

    interface EditedScrollableJs extends JsInvokers {
        @JsExpression("this.scrollLeft = $0")
        void scrollTo(int top);
    }

    @Test
    void frontendDependencies_seesTheJavaScriptOfAnExtendedInterface() {
        // Its methods are generated as part of every definition extending it,
        // so editing what it declares changes what the browser has to run
        assertNotEquals(
                DevLoopRedefiner.frontendDependencies(ScrollableJs.class),
                DevLoopRedefiner
                        .frontendDependencies(EditedScrollableJs.class));
    }

    // Calls the method of the same name on the element
    interface PopoverJs extends JsInvokers {
        void showPopover();
    }

    interface EditedPopoverJs extends JsInvokers {
        void showPopover(String source);
    }

    interface PlainPopover {
        void showPopover();
    }

    @Test
    void frontendDependencies_seesTheParametersOfAMethodWithoutExpression() {
        String imports = DevLoopRedefiner.frontendDependencies(PopoverJs.class);

        assertTrue(
                imports.contains("jsdefinition:" + JsCall
                        .functionId("return this.showPopover();", 0, false)),
                imports);
        String edited = DevLoopRedefiner
                .frontendDependencies(EditedPopoverJs.class);
        assertTrue(
                edited.contains("jsdefinition:" + JsCall
                        .functionId("return this.showPopover($0);", 1, false)),
                edited);
        assertNotEquals(imports, edited);
        // An interface that does not extend JsInvokers declares nothing, so
        // editing it is no frontend change
        assertEquals("",
                DevLoopRedefiner.frontendDependencies(PlainPopover.class));
    }

    @JsFunctionParameterNames({ "html", "item" })
    interface TemplateSnippet extends JsSnippet {
    }

    @JsFunctionParameterNames({ "html", "model" })
    interface RenamedParameterTemplateSnippet extends JsSnippet {
    }

    interface UnnamedTemplateSnippet extends JsSnippet {
    }

    @Test
    void frontendDependencies_seesTheParametersASnippetTypeDeclares() {
        // The names on a snippet type are parameters of the generated function
        // of every definition returning it, while only the type is redefined
        String imports = DevLoopRedefiner
                .frontendDependencies(TemplateSnippet.class);

        assertNotEquals(imports, DevLoopRedefiner
                .frontendDependencies(RenamedParameterTemplateSnippet.class));
        assertNotEquals(imports, DevLoopRedefiner
                .frontendDependencies(UnnamedTemplateSnippet.class));
    }

    @Test
    void frontendDependencies_nameNoFunctionCanDeclare_isStillAChange() {
        // What a developer gets by typing a bad name into a snippet method:
        // the redefinition is reported as a frontend change, for the restart
        // to report what is wrong, rather than failing the whole change set
        String imports = DevLoopRedefiner
                .frontendDependencies(InvalidNameLoggerJs.class);

        assertTrue(imports.contains("jsdefinition:invalid:"), imports);
        assertNotEquals(imports,
                DevLoopRedefiner.frontendDependencies(LoggerJs.class));
    }

    @Test
    void frontendDependencies_seesTheJavaScriptADefinitionDeclares() {
        // The declared JavaScript is generated into the bundle by the build, so
        // a redefined interface leaves the browser running the JavaScript the
        // bundle was built with until a restart regenerates it.
        String imports = DevLoopRedefiner.frontendDependencies(GreeterJs.class);

        assertTrue(
                imports.contains("jsdefinition:"
                        + JsCall.functionId("window.alert($0)", 1, false)),
                imports);
        // A method that collects its trailing arguments generates a function
        // with a rest parameter, which is not the function that the same
        // JavaScript for the same number of fixed parameters generates - so
        // turning Object... into Object[] has to be a change the browser is
        // told about rather than the same fingerprint.
        assertTrue(
                imports.contains("jsdefinition:"
                        + JsCall.functionId(SHOUT_EXPRESSION, 2, true)),
                imports);
        assertFalse(
                imports.contains("jsdefinition:"
                        + JsCall.functionId(SHOUT_EXPRESSION, 2, false)),
                imports);
        // What the browser has of a method is the function of what it
        // declares, so an edited expression is a different one.
        assertNotEquals(imports,
                DevLoopRedefiner.frontendDependencies(EditedGreeterJs.class));
    }

    @DomEvent(value = "offset", filter = "event.button === 0")
    public static class OffsetEvent extends ComponentEvent<Component> {
        public OffsetEvent(Component source, boolean fromClient,
                @EventData("event.clientX - 1") double offset, // NOSONAR
                @EventData("event.clientY") double clientY) {
            super(source, fromClient);
        }
    }

    @DomEvent(value = "offset", filter = "event.button === 0")
    public static class EditedOffsetEvent extends ComponentEvent<Component> {
        public EditedOffsetEvent(Component source, boolean fromClient,
                @EventData("event.clientX - 2") double offset, // NOSONAR
                @EventData("event.clientY") double clientY) {
            super(source, fromClient);
        }
    }

    @DomEvent(value = "offset", filter = "event.button === 1")
    public static class EditedFilterOffsetEvent
            extends ComponentEvent<Component> {
        public EditedFilterOffsetEvent(Component source, boolean fromClient,
                @EventData("event.clientX - 1") double offset, // NOSONAR
                @EventData("event.clientY") double clientY) {
            super(source, fromClient);
        }
    }

    @JsDefinition
    interface ImportingJs extends JsInvokers {
        @JsExpression("return import('./a.js')")
        void load();
    }

    @JsDefinition
    interface EditedImportingJs extends JsInvokers {
        @JsExpression("return import('./b.js')")
        void load();
    }

    @DomEvent(value = "offset", filter = "import.meta.env.DEV")
    public static class MetaFilterEvent extends ComponentEvent<Component> {
        public MetaFilterEvent(Component source, boolean fromClient) {
            super(source, fromClient);
        }
    }

    @DomEvent(value = "offset", filter = "import.meta.env.PROD")
    public static class EditedMetaFilterEvent
            extends ComponentEvent<Component> {
        public EditedMetaFilterEvent(Component source, boolean fromClient) {
            super(source, fromClient);
        }
    }

    @JsDefinition
    interface PartlyImportingJs extends JsInvokers {
        @JsExpression("return 1")
        Object one();

        @JsExpression("return import('./a.js')")
        Object load();
    }

    @JsDefinition
    interface EditedStringPartJs extends JsInvokers {
        @JsExpression("return 2")
        Object one();

        @JsExpression("return import('./a.js')")
        Object load();
    }

    @JsDefinition
    interface EditedBundlePartJs extends JsInvokers {
        @JsExpression("return 1")
        Object one();

        @JsExpression("return import('./b.js')")
        Object load();
    }

    @DomEvent("mixed")
    public static class MixedEvent extends ComponentEvent<Component> {
        public MixedEvent(Component source, boolean fromClient,
                @EventData("event.detail.count + 1") int count, // NOSONAR
                @EventData("import.meta.env.DEV") boolean dev) { // NOSONAR
            super(source, fromClient);
        }
    }

    @DomEvent("mixed")
    public static class EditedStringPartEvent
            extends ComponentEvent<Component> {
        public EditedStringPartEvent(Component source, boolean fromClient,
                @EventData("event.detail.count + 2") int count, // NOSONAR
                @EventData("import.meta.env.DEV") boolean dev) { // NOSONAR
            super(source, fromClient);
        }
    }

    @DomEvent("mixed")
    public static class EditedBundlePartEvent
            extends ComponentEvent<Component> {
        public EditedBundlePartEvent(Component source, boolean fromClient,
                @EventData("event.detail.count + 1") int count, // NOSONAR
                @EventData("import.meta.env.PROD") boolean dev) { // NOSONAR
            super(source, fromClient);
        }
    }

    @JsDefinition
    interface PlainValueJs extends JsInvokers {
        @JsExpression("this.hidden = !VITE_ENABLED")
        void hide();
    }

    @JsDefinition
    interface MarkedValueJs extends JsInvokers {
        // The build replaces the constant, which the browser does not know
        @JsExpression(value = "this.hidden = !VITE_ENABLED", requiresBundle = true)
        void hide();
    }

    @JsDefinition
    interface EditedMarkedValueJs extends JsInvokers {
        @JsExpression(value = "this.hidden = VITE_ENABLED", requiresBundle = true)
        void hide();
    }

    @Test
    void frontendDependencies_stringsAllowed_keepsWhatRequiresTheBundle()
            throws NoSuchMethodException {
        // Marking a function changes what the browser runs it from, and an
        // edit of a marked one needs a new bundle
        assertEquals("", DevLoopRedefiner
                .frontendDependencies(PlainValueJs.class, true));
        assertEquals(
                "jsdefinition:"
                        + JsCall.functionId(
                                MarkedValueJs.class.getMethod("hide"))
                        + ":requiresBundle",
                DevLoopRedefiner.frontendDependencies(MarkedValueJs.class,
                        true));
        assertEquals(
                "jsdefinition:"
                        + JsCall.functionId(
                                EditedMarkedValueJs.class.getMethod("hide"))
                        + ":requiresBundle",
                DevLoopRedefiner.frontendDependencies(EditedMarkedValueJs.class,
                        true));
        assertNotEquals(
                DevLoopRedefiner.frontendDependencies(MarkedValueJs.class,
                        true),
                DevLoopRedefiner.frontendDependencies(EditedMarkedValueJs.class,
                        true));
    }

    // Not a definition, so its functions are generated as part of the
    // definitions that extend it, which are not redefined along with it
    interface PlainParent extends JsInvokers {
        @JsExpression("this.hidden = !VITE_ENABLED")
        void hide();
    }

    interface MarkedParent extends JsInvokers {
        @JsExpression(value = "this.hidden = !VITE_ENABLED", requiresBundle = true)
        void hide();
    }

    @Test
    void frontendDependencies_parentInterfaceGetsRequiresBundle_changes()
            throws NoSuchMethodException {
        String fingerprint = "jsdefinition:"
                + JsCall.functionId(PlainParent.class.getMethod("hide"));
        assertEquals(fingerprint,
                DevLoopRedefiner.frontendDependencies(PlainParent.class, true));
        assertEquals(fingerprint + ":requiresBundle", DevLoopRedefiner
                .frontendDependencies(MarkedParent.class, true));
    }

    @JsDefinition
    @JsStringFallback
    interface PlainFallbacks extends JsInvokers {
        @JsExpression("this.focus()")
        void focus();
    }

    @JsDefinition
    @JsStringFallback
    interface EditedPlainFallbacks extends JsInvokers {
        @JsExpression("this.blur()")
        void focus();
    }

    @Test
    void frontendDependencies_stringsAllowed_leavesOutFallbackFunctions() {
        // A fallback function has the identifier the build gives it
        assertEquals("jsstringfallback", DevLoopRedefiner
                .frontendDependencies(PlainFallbacks.class, true));
        assertEquals("jsstringfallback", DevLoopRedefiner
                .frontendDependencies(EditedPlainFallbacks.class, true));
    }

    @JsDefinition
    @JsStringFallback
    interface ElementMethodFallbacks extends JsInvokers {
        void blur();
    }

    @Test
    void frontendDependencies_fallbackMethodWithoutExpression_fingerprintedByWhatItRuns()
            throws NoSuchMethodException {
        // Such a method calls the element method of its name
        assertEquals("jsdefinition:"
                + JsStringFallbacks.functionId(ElementMethodFallbacks.class,
                        ElementMethodFallbacks.class.getMethod("blur"))
                + ";jsstringfallback",
                DevLoopRedefiner.frontendDependencies(
                        ElementMethodFallbacks.class, false));
    }

    @Test
    void frontendDependencies_stringsAllowed_decidesPerFunction() {
        String definition = DevLoopRedefiner
                .frontendDependencies(PartlyImportingJs.class, true);
        assertEquals(definition, DevLoopRedefiner
                .frontendDependencies(EditedStringPartJs.class, true));
        assertNotEquals(definition, DevLoopRedefiner
                .frontendDependencies(EditedBundlePartJs.class, true));

        String event = DevLoopRedefiner.frontendDependencies(MixedEvent.class,
                true);
        assertEquals(event, DevLoopRedefiner
                .frontendDependencies(EditedStringPartEvent.class, true));
        assertNotEquals(event, DevLoopRedefiner
                .frontendDependencies(EditedBundlePartEvent.class, true));
    }

    @ParameterizedTest
    @CsvSource({ "OFF, true", "WARN, false", "STRICT, false" })
    void isSentAsStringsWhenNotBundled_onlyWithPolicyOff(
            ContentSecurityPolicyMode mode, boolean expected) {
        VaadinService service = mock(VaadinService.class);
        DeploymentConfiguration configuration = mock(
                DeploymentConfiguration.class);
        when(service.getDeploymentConfiguration()).thenReturn(configuration);
        when(configuration.getContentSecurityPolicyMode()).thenReturn(mode);

        assertEquals(expected,
                DevLoopRedefiner.isSentAsStringsWhenNotBundled(service));
    }

    @Test
    void isSentAsStringsWhenNotBundled_noService_false() {
        assertFalse(DevLoopRedefiner.isSentAsStringsWhenNotBundled(null));
    }

    @Test
    void frontendDependencies_stringsAllowed_leavesOutWhatRunsAsAString() {
        // The server sends these as strings when the bundle lacks them, so
        // editing them needs no restart
        assertEquals(
                DevLoopRedefiner.frontendDependencies(GreeterJs.class, true),
                DevLoopRedefiner.frontendDependencies(EditedGreeterJs.class,
                        true));
        assertEquals(
                DevLoopRedefiner.frontendDependencies(OffsetEvent.class, true),
                DevLoopRedefiner.frontendDependencies(EditedOffsetEvent.class,
                        true));
        assertEquals(
                DevLoopRedefiner.frontendDependencies(OffsetEvent.class, true),
                DevLoopRedefiner.frontendDependencies(
                        EditedFilterOffsetEvent.class, true));

        // What only works from the bundle still needs one
        assertNotEquals(
                DevLoopRedefiner.frontendDependencies(ImportingJs.class, true),
                DevLoopRedefiner.frontendDependencies(EditedImportingJs.class,
                        true));
        assertNotEquals(
                DevLoopRedefiner.frontendDependencies(MetaFilterEvent.class,
                        true),
                DevLoopRedefiner.frontendDependencies(
                        EditedMetaFilterEvent.class, true));
    }

    @Test
    void frontendDependencies_seesTheEventDataAndFilterTheBuildBundles() {
        // An @EventData value or a filter the client would compile is
        // generated into the bundle, so an edited one only reaches the browser
        // through a restart
        String imports = DevLoopRedefiner
                .frontendDependencies(OffsetEvent.class);

        assertEquals(
                "eventdata:"
                        + BundledEventData.getFunctionId("event.clientX - 1")
                        + ";eventfilter:"
                        + BundledEventData.getFunctionId("event.button === 0"),
                imports);
        assertNotEquals(imports,
                DevLoopRedefiner.frontendDependencies(EditedOffsetEvent.class));
        assertNotEquals(imports, DevLoopRedefiner
                .frontendDependencies(EditedFilterOffsetEvent.class));
    }

    @DomEvent("child")
    public static class ChildEvent extends ComponentEvent<Component> {
        public ChildEvent(Component source, boolean fromClient,
                @EventData("element.querySelector('span')") Element child) { // NOSONAR
            super(source, fromClient);
        }
    }

    @Test
    void frontendDependencies_seesTheEventDataOfAnElementByItsExpression() {
        // The bundle has the function of the expression, without the prefix
        // that tells the client to map what it returns to a state node
        assertEquals(
                "eventdata:" + BundledEventData
                        .getFunctionId("element.querySelector('span')"),
                DevLoopRedefiner.frontendDependencies(ChildEvent.class));
    }

    @DomEvent("offset")
    public static class UnlistenableOffsetEvent
            extends ComponentEvent<Component> {
        public UnlistenableOffsetEvent(Component source, boolean fromClient,
                double offset) { // NOSONAR
            super(source, fromClient);
        }
    }

    @Test
    void frontendDependencies_eventNoListenerCanUse_isStillAChange() {
        // A parameter without @EventData: the build leaves the event out, and
        // the edit still has to be told apart from the one before
        String imports = DevLoopRedefiner
                .frontendDependencies(UnlistenableOffsetEvent.class);

        assertTrue(imports.startsWith("eventdata:invalid:"), imports);
        assertNotEquals(imports,
                DevLoopRedefiner.frontendDependencies(OffsetEvent.class));
    }

    @Test
    void frontendDependencies_seesBuildTimeImportsOnANonComponent() {
        String imports = DevLoopRedefiner
                .frontendDependencies(PlainFrontendHolder.class);

        assertTrue(imports.contains("js:./holder.js"), imports);
        assertTrue(imports.contains("npm:some-pkg@1.2.3"), imports);
    }

    @Test
    void frontendDependencies_readsAComponentAndAnswersEmptyForNeither() {
        assertTrue(DevLoopRedefiner.frontendDependencies(SomeView.class)
                .contains("js:./view.js"));
        // And a class that declares none is not a change to any.
        assertEquals("",
                DevLoopRedefiner.frontendDependencies(NothingDeclared.class));
    }

    @Test
    void ownedBy_acceptsTheApplicationAndItsChildrenOnly() {
        // The shape that matters: under a build-plugin runtime the build runs
        // in the application's JVM, so the Vaadin Maven plugin's scanning
        // loader holds a second copy of every class it scanned. Redefining
        // that copy serves nobody and gives HotswapAgent one more class loader
        // to fail a transform in.
        ClassLoader application = new java.net.URLClassLoader(
                new java.net.URL[0], null);
        ClassLoader childOfApplication = new java.net.URLClassLoader(
                new java.net.URL[0], application);
        ClassLoader buildPluginScanner = new java.net.URLClassLoader(
                new java.net.URL[0], null);

        assertTrue(DevLoopRedefiner.ownedBy(application, application));
        // A framework may load application code in a child loader.
        assertTrue(DevLoopRedefiner.ownedBy(childOfApplication, application));
        assertFalse(DevLoopRedefiner.ownedBy(buildPluginScanner, application));
        // A parent that merely happens to see the same jar is not the
        // application either.
        assertFalse(DevLoopRedefiner.ownedBy(null, application), "boot loader");
    }

    @Test
    void frontendDependencies_ignoresWhatASupertypeDeclares() {
        // The regression behind "a TextField label edit escalated to a
        // restart". Every one of these annotations is @Inherited, so a view
        // extending VerticalLayout inherits its component supertypes' whole
        // import closure - and reading that closure means reading
        // Class.annotationData, which is thrown away and rebuilt whenever
        // classRedefinedCount moves. Comparing it across a redefine therefore
        // compared two rebuilds of a library's annotations rather than the
        // edited class's own.
        //
        // Nothing an edit to this class can do will change what its supertype
        // declares, so the supertype has no business being in the comparison.
        assertEquals("", DevLoopRedefiner
                .frontendDependencies(ViewOverAnImportingSupertype.class));
    }

    @Test
    void frontendDependencies_countsADeclaredImportExactlyOnce() {
        // @Inherited already surfaces a supertype's annotation on the subclass,
        // so walking the supertypes as well counted the same import twice.
        String imports = DevLoopRedefiner.frontendDependencies(SomeView.class);

        assertEquals("js:./view.js", imports);
    }

    @Test
    void declaresFromBytes_answersForAClassNothingHasLoaded()
            throws IOException {
        // The only questions that can be asked about a class the JVM has never
        // loaded, and both have to be, because a context that scanned before
        // the class existed has no bean definition for it and a metamodel
        // built then maps no entity that appeared afterwards.
        byte[] plain = classBytes(NothingDeclared.class);

        assertFalse(DevLoopRedefiner.declaresSpringBean(plain), "plain class");
        assertFalse(DevLoopRedefiner.declaresEntity(plain), "plain class");
        // Every entry, spelled out rather than read from the production list -
        // which would pass whatever that list happened to say. A stereotype is
        // matched by exactly one literal, so a typo in one of them is one
        // annotation that silently stops escalating while the rest keep
        // working, and this is where that is cheap to rule out. Spelled out
        // rather than compiled in for a second reason too: Spring is not on
        // this module's classpath, and what the check reads is the descriptor
        // javac writes into the constant pool.
        //
        // @RestController and the two advice annotations are listed in their
        // own right because each is a @Component through a meta-annotation
        // that the annotated class's own constant pool never mentions.
        for (String stereotype : List.of(
                "Lorg/springframework/stereotype/Component;",
                "Lorg/springframework/stereotype/Service;",
                "Lorg/springframework/stereotype/Repository;",
                "Lorg/springframework/stereotype/Controller;",
                "Lorg/springframework/web/bind/annotation/RestController;",
                "Lorg/springframework/web/bind/annotation/ControllerAdvice;",
                "Lorg/springframework/web/bind/annotation/RestControllerAdvice;",
                "Lorg/springframework/context/annotation/Configuration;")) {
            assertTrue(DevLoopRedefiner.declaresSpringBean(
                    withConstant(plain, stereotype)), stereotype);
        }
        // The two escalate on separate fields and carry separate reasons, so
        // neither may answer for the other.
        assertFalse(DevLoopRedefiner.declaresSpringBean(
                withConstant(plain, "Ljakarta/persistence/Entity;")));
        assertTrue(DevLoopRedefiner.declaresEntity(
                withConstant(plain, "Ljakarta/persistence/Entity;")));
    }

    private static byte[] classBytes(Class<?> type) throws IOException {
        try (InputStream in = DevLoopRedefinerTest.class.getResourceAsStream(
                "/" + type.getName().replace('.', '/') + ".class")) {
            return in.readAllBytes();
        }
    }

    /**
     * A real class file with one more entry in its constant pool, which is what
     * the check reads and all it reads.
     */
    private static byte[] withConstant(byte[] bytes, String descriptor) {
        byte[] added = descriptor.getBytes(StandardCharsets.ISO_8859_1);
        byte[] joined = Arrays.copyOf(bytes, bytes.length + added.length);
        System.arraycopy(added, 0, joined, bytes.length, added.length);
        return joined;
    }

    @Test
    void inspect_readsALoadedClassAndTheBytesItIsAboutToBeGiven() {
        String plain = NothingDeclared.class.getName();
        String view = SomeView.class.getName();

        // The same class twice is what a duplicate loaded copy looks like, and
        // both have to go into the one redefine call: redefining one leaves
        // the copy the application instantiates untouched, which is a green
        // apply over a stale page.
        DevLoopRedefiner.Inspection inspected = DevLoopRedefiner.inspect(
                List.of(plain, view),
                Map.of(plain,
                        List.of(NothingDeclared.class, NothingDeclared.class),
                        view, List.of(SomeView.class)),
                List.of(testClasses()));

        assertNull(inspected.error());
        assertEquals(3, inspected.definitions().size());
        assertEquals(1, inspected.duplicates());
        assertTrue(inspected.notLoaded().isEmpty());
        // What the loaded class says, which is the other source and reaches
        // the daemon on its own field: onHotswap visibly refreshes a
        // Component, and a change-set with none is reported as live but not
        // yet visible rather than simply stable. Under the binary tail of the
        // name, which is what a nested type is reported as.
        assertEquals(Set.of("DevLoopRedefinerTest$SomeView"),
                inspected.uiClasses());
        // Neither of them is a bean or an entity, by either source: the
        // redefine is the whole of this change.
        assertTrue(inspected.entities().isEmpty(), "entities");
        assertTrue(inspected.stereotypes().isEmpty(), "stereotypes");
        assertTrue(inspected.beans().isEmpty(), "beans");
    }

    @Test
    void inspect_namesTheBeansAndEntitiesThisJvmHasNoClassFor(
            @TempDir Path classes) throws IOException {
        // A class that did not exist when the application started. There is
        // nothing loaded to redefine, so every signal read off a loaded class
        // is empty and only the new bytes say anything - and what they say is
        // that component scanning and the metamodel, both of which ran at
        // startup, know nothing about these.
        writeClass(classes, "bean.NewBean",
                "Lorg/springframework/stereotype/Service;");
        writeClass(classes, "model.NewEntity", "Ljakarta/persistence/Entity;");

        DevLoopRedefiner.Inspection inspected = DevLoopRedefiner.inspect(
                List.of("bean.NewBean", "model.NewEntity", "gone.Nothing"),
                Map.of(), List.of(classes));

        // The third one is neither loaded nor on the search path - a class
        // from outside the loop - and is no error and nothing to answer for.
        assertNull(inspected.error());
        assertTrue(inspected.definitions().isEmpty());
        assertEquals(List.of("bean.NewBean", "model.NewEntity", "gone.Nothing"),
                inspected.notLoaded());
        // Binary names, because the daemon matches this field against the
        // change-set and a simple name is not an identity.
        assertEquals(Set.of("bean.NewBean"), inspected.stereotypes());
        assertEquals(Set.of("NewEntity"), inspected.entities());
    }

    @Test
    void inspect_aLoadedClassWithNoNewBytesIsTheOneError() {
        // The daemon compiled it before asking, so bytes that are not on the
        // search path mean the path is wrong. Redefining the rest of the
        // change-set would report success over a class that never got them.
        String name = NothingDeclared.class.getName();

        DevLoopRedefiner.Inspection inspected = DevLoopRedefiner.inspect(
                List.of(name), Map.of(name, List.of(NothingDeclared.class)),
                List.of(Path.of("no", "such", "directory")));

        assertEquals("ERR kind=missing-class-file searched=1 message=" + name,
                inspected.error());
    }

    @Test
    void hierarchy_changesWhenAnInterfaceIsAdded() {
        // The gap declared-only reading leaves: these annotations are
        // @Inherited across classes and not across interfaces at all, so a view
        // that starts implementing an annotated mixin needs an import the
        // generated imports file does not have - while declaring exactly what
        // it declared before.
        assertEquals(
                DevLoopRedefiner.frontendDependencies(
                        ViewOverAnImportingSupertype.class),
                DevLoopRedefiner.frontendDependencies(ViewWithTheMixin.class));

        assertNotEquals(
                DevLoopRedefiner.hierarchy(ViewOverAnImportingSupertype.class),
                DevLoopRedefiner.hierarchy(ViewWithTheMixin.class));
        assertTrue(
                DevLoopRedefiner.hierarchy(ViewWithTheMixin.class)
                        .contains(ImportingMixin.class.getName()),
                DevLoopRedefiner.hierarchy(ViewWithTheMixin.class));
    }

    @Test
    void hierarchy_changesWhenTheBaseClassIsSwapped() {
        assertNotEquals(DevLoopRedefiner.hierarchy(NothingDeclared.class),
                DevLoopRedefiner.hierarchy(ViewOverAnotherBase.class));
        assertTrue(
                DevLoopRedefiner.hierarchy(ViewOverAnotherBase.class)
                        .contains("extends:" + SomeView.class.getName()),
                DevLoopRedefiner.hierarchy(ViewOverAnotherBase.class));
    }

    @Test
    void hierarchy_isTheSameForAClassThatOnlyChangedItsBodies() {
        // What an ordinary edit looks like: same class, read twice. Names are
        // plain strings, so this holds across a redefine as well - which is the
        // reason for reading names rather than the supertypes' annotations.
        assertEquals(DevLoopRedefiner.hierarchy(SomeView.class),
                DevLoopRedefiner.hierarchy(SomeView.class));
        // Two classes with the same supertype and no interfaces are the same
        // shape, so neither is a change to the other.
        assertEquals(
                DevLoopRedefiner.hierarchy(ViewOverAnImportingSupertype.class),
                DevLoopRedefiner.hierarchy(ViewOverAnotherBase.class));
    }

    @Test
    void hierarchy_namesTheInterfacesInAStableOrder() {
        // The compiler reports them in the order they were written, and moving
        // one along the clause is not a change to what the class is.
        assertEquals(
                "extends:" + Object.class.getName() + ";implements:"
                        + AppShellConfigurator.class.getName(),
                DevLoopRedefiner.hierarchy(ThemedAppShell.class));
    }

    @Test
    void hierarchyOf_readsTheSameAnswerOutOfTheBytes() throws IOException {
        // The two halves have to agree exactly, or every apply would look like
        // a hierarchy change and restart. Asserted over the shapes a class file
        // spells differently from reflection: an interface, whose super_class
        // is java/lang/Object in the file and null through reflection, and a
        // nested class, which is its own class file.
        for (Class<?> type : List.of(NothingDeclared.class, SomeView.class,
                ViewWithTheMixin.class, ThemedAppShell.class,
                ImportingMixin.class, Object.class)) {
            assertEquals(DevLoopRedefiner.hierarchy(type),
                    DevLoopRedefiner.hierarchyOf(bytesOf(type)),
                    type.getName());
        }
    }

    @Test
    void hierarchyOf_answersNothingForWhatItCannotRead() {
        // Not a failure: the reading after the redefine is still there, and
        // every other check in the inspection is unaffected.
        assertNull(DevLoopRedefiner.hierarchyOf(new byte[] { 1, 2, 3 }));
        assertNull(DevLoopRedefiner.hierarchyOf(new byte[0]));
    }

    @Test
    void inspect_refusesToRedefineAClassThatChangedItsHierarchy()
            throws IOException {
        // The edit, simulated the only way a unit test can: the bytes on the
        // classpath belong to a class that implements the mixin, and the loaded
        // class does not. Nothing is redefined - an enhanced-redefinition JVM
        // has been seen to die on exactly this - and the daemon restarts, which
        // is what regenerates the imports.
        String name = ViewWithTheMixin.class.getName();

        DevLoopRedefiner.Inspection inspected = DevLoopRedefiner.inspect(
                List.of(name),
                Map.of(name, List.of(ViewOverAnImportingSupertype.class)),
                List.of(testClasses()));

        // Named as a reader would name it, nested type and all.
        String reported = "DevLoopRedefinerTest$ViewWithTheMixin";
        assertEquals("ERR kind=hierarchy-changed class=" + reported
                + " message=class hierarchy changed (" + reported + "): a new"
                + " supertype or interface brings imports that are read at"
                + " startup (dev bundle rebuild)", inspected.error());
    }

    @Test
    void inspect_redefinesAClassWhoseHierarchyIsUnchanged() {
        // The guard against restarting every apply: same class on both sides,
        // which is what an ordinary edit looks like to this check.
        String name = SomeView.class.getName();

        DevLoopRedefiner.Inspection inspected = DevLoopRedefiner.inspect(
                List.of(name), Map.of(name, List.of(SomeView.class)),
                List.of(testClasses()));

        assertNull(inspected.error());
        assertEquals(1, inspected.definitions().size());
    }

    private static byte[] bytesOf(Class<?> type) throws IOException {
        // Through the class itself, so a type in a named module - java.lang
        // here - answers as readily as one on the class path.
        try (InputStream in = type.getResourceAsStream(
                "/" + type.getName().replace('.', '/') + ".class")) {
            return in.readAllBytes();
        }
    }

    @Test
    void reply_carriesEveryFieldTheDaemonReadsAVerdictFrom() {
        // The daemon splits this line on whitespace and reads by name, so a
        // renamed or dropped field is a silently different answer rather than
        // a parse failure - which is why the whole line is asserted.
        DevLoopRedefiner.Inspection inspected = new DevLoopRedefiner.Inspection(
                List.of(), List.of("gone.Nothing"), 1, Set.of("Order"),
                Set.of("TaskService"), Set.of("com.example.NewBean"),
                Set.of("TaskListView"), null);
        DevLoopRedefiner.Applied applied = new DevLoopRedefiner.Applied(
                Set.of("TaskService"), Set.of("TaskRepository"),
                Set.of("TaskListView"), Set.of("TaskEditor"),
                Set.of("com.example.NewWidget"), true, false, 4, 7);

        // hotswapAgent is read off this JVM, which has no agent on its
        // classpath.
        assertEquals("OK redefined=0 notLoaded=1 dupes=1 completed=true"
                + " pageReload=false entities=Order beans=TaskService"
                + " proxied=TaskRepository structural=TaskService"
                + " ui=TaskListView frontendImports=TaskListView"
                + " hotswapAgent=false redefineMs=4 hotswapMs=7"
                + " stereotypes=com.example.NewBean" + " hierarchy=TaskEditor"
                + " unregisteredImports=com.example.NewWidget",
                DevLoopRedefiner.reply(inspected, applied));
    }

    @JsModule("./unregistered-widget.js")
    static class UnregisteredWidget extends Component {
    }

    @JsModule("./registered-widget.js")
    static class RegisteredWidget extends Component {
    }

    @Test
    void unregisteredImports_newClassReportedByBinaryName(@TempDir File project)
            throws IOException {
        MockDeploymentConfiguration deploymentConfiguration = new MockDeploymentConfiguration();
        deploymentConfiguration.setProjectFolder(project);
        MockVaadinServletService service = new MockVaadinServletService(
                deploymentConfiguration);
        File frontend = FrontendUtils
                .getProjectFrontendDir(deploymentConfiguration);
        File imports = FrontendUtils.getFlowGeneratedImports(frontend);
        imports.getParentFile().mkdirs();
        Files.writeString(imports.toPath(),
                "import 'Frontend/registered-widget.js';\n");
        for (String module : List.of("unregistered-widget.js",
                "registered-widget.js")) {
            Files.writeString(frontend.toPath().resolve(module), "");
        }
        ApplicationConfiguration configuration = mock(
                ApplicationConfiguration.class);
        when(configuration.getMode())
                .thenReturn(Mode.DEVELOPMENT_FRONTEND_LIVERELOAD);
        when(service.getLookup().lookup(ApplicationConfigurationFactory.class))
                .thenReturn(context -> configuration);
        ClassLoader loader = getClass().getClassLoader();
        String unregistered = UnregisteredWidget.class.getName();
        String registered = RegisteredWidget.class.getName();

        // Not loaded before the redefine: loaded by name, and reported by its
        // binary name, which a nested class spells with a '$'
        assertEquals(Set.of(unregistered), DevLoopRedefiner.unregisteredImports(
                service, List.of(unregistered, registered), Map.of(), loader));
        // A loaded copy answers as well
        assertEquals(Set.of(unregistered),
                DevLoopRedefiner.unregisteredImports(service,
                        List.of(unregistered),
                        Map.of(unregistered, List.of(UnregisteredWidget.class)),
                        loader));
        // What can not be told is reported, so that the daemon restarts
        assertEquals(Set.of("com.example.Gone"),
                DevLoopRedefiner.unregisteredImports(service,
                        List.of("com.example.Gone", registered), Map.of(),
                        loader));
        assertEquals(Set.of(registered), DevLoopRedefiner.unregisteredImports(
                null, List.of(registered), Map.of(), loader));
    }

    /** The module's own test output, which is a real classpath directory. */
    private static Path testClasses() {
        try {
            return Path.of(DevLoopRedefinerTest.class.getProtectionDomain()
                    .getCodeSource().getLocation().toURI());
        } catch (URISyntaxException e) {
            throw new AssertionError(e);
        }
    }

    /**
     * A class file for a name nothing has loaded, carrying one annotation
     * descriptor in its constant pool - which is all these checks read.
     */
    private static void writeClass(Path root, String binaryName,
            String descriptor) throws IOException {
        Path file = root.resolve(binaryName.replace('.', '/') + ".class");
        Files.createDirectories(file.getParent());
        Files.write(file,
                withConstant(classBytes(NothingDeclared.class), descriptor));
    }

    @Test
    void frontend_carriesTheFieldsTheDaemonDecidesModeWith() {
        String reply = DevLoopRedefiner.frontend(null);

        // frontend= keeps its exact previous meaning and position, so a daemon
        // reading only that field is unaffected by the added ones.
        assertTrue(reply.startsWith("OK frontend=unknown"), reply);
        assertTrue(reply.contains(" mode="), reply);
        assertTrue(reply.contains(" themes="), reply);
        assertTrue(reply.contains(" agree=?"), reply);
    }

    @Test
    void frontendCheck_withoutAService_reportsItInTheProtocolVocabulary() {
        // Nothing is registered in a unit test, so the connector has to say so
        // in one line - the daemon reads "kind" and falls back to the log
        // rather than blocking on a reply that never comes.
        String reply = DevLoopRedefiner.frontendCheck("/tmp/a.ts");

        assertTrue(reply.startsWith("ERR kind=no-service"), reply);
    }

    @Test
    void relativeName_isTheForwardSlashedPathUnderTheFrontendRoot() {
        Path root = Paths.get("/p/src/main/frontend").toAbsolutePath();

        // A file below the root has a URL on the dev server; the name is that
        // path, always with forward slashes so it reads as a URL on Windows
        // too.
        assertEquals("views/hello.tsx", DevLoopRedefiner.relativeName(root,
                root.resolve("views/hello.tsx").toString()));
    }

    @Test
    void relativeName_isNullForAFileOutsideTheRootOrTheRootItself() {
        Path root = Paths.get("/p/src/main/frontend").toAbsolutePath();

        // The dev server's root is the frontend folder, so nothing above or
        // beside it has a URL - and failing an apply over a file the server was
        // never going to serve would be a worse answer than the truth.
        assertNull(DevLoopRedefiner.relativeName(root,
                Paths.get("/p/src/main/java/View.java").toAbsolutePath()
                        .toString()));
        // The root itself is not a module either.
        assertNull(DevLoopRedefiner.relativeName(root, root.toString()));
    }

    @Test
    void viteErrorMessage_readsTheReportOutOfVitesErrorPage() {
        // Vite answers a module it could not transform with an HTML page that
        // carries the failure as a JSON message its overlay renders. A line
        // break rides back as the separator the daemon splits on; a tab, only
        // ever indentation, flattens to a space.
        String body = "<html><script>{\"message\":\"Transform failed with 1"
                + " error:\\n[PARSE_ERROR] Expected `}`\\t^\"}</script></html>";

        String message = DevLoopRedefiner.viteErrorMessage(body, "any/url");

        // The unit separator ('\u001f') is what AppLog.SEGMENT is on the
        // daemon side, the only reader of this field.
        assertEquals(
                List.of("Transform failed with 1 error:",
                        "[PARSE_ERROR] Expected `}` ^"),
                List.of(message.split("\u001f")));
    }

    @Test
    void viteErrorMessage_fallsBackWhenThePageHasNoMessage() {
        // Best-effort and never load-bearing: the refusal is the verdict, so a
        // page whose shape has moved - or one with an empty message - still
        // fails the apply, just less precisely.
        assertEquals("the dev server could not compile my/module.ts",
                DevLoopRedefiner.viteErrorMessage("not an error page at all",
                        "my/module.ts"));
        assertEquals("the dev server could not compile my/module.ts",
                DevLoopRedefiner.viteErrorMessage("{\"message\":\"\"}",
                        "my/module.ts"));
    }
}
