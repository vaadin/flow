# test-csp-strict

Integration tests for the `contentSecurityPolicy=strict` build setting: a production-mode Spring Boot
application where Vaadin sends its nonce-based `Content-Security-Policy`
header, the browser enforces it, and the string-based JavaScript APIs throw.

One view per scenario, in the package `com.vaadin.flow.test.cspstrict.<feature>`.
A scenario is done when its IT opens the view, does the ordinary thing the
view is about, and the browser reports no policy violation. The violations are
collected by the inline script that `CspViolationCollector` adds to every page
(nonced by Vaadin like every other script), and read back with
`assertNoCspViolations()`.

Every scenario below runs. An IT for a scenario that does not work yet is added
`@Disabled` with the issue that blocks it, and the annotation is removed when
the issue is fixed. To run a disabled IT anyway, for example to see how far a
fix gets, deactivate the condition:

```
mvn verify -pl flow-tests/test-csp-strict \
  -Djunit.jupiter.conditions.deactivate=org.junit.jupiter.engine.extension.DisabledCondition
```

| Scenario | View | IT |
|---|---|---|
| The policy header, a nonce on every script, a new nonce per response, a view rendered under the policy | `csp.PolicyView` | `PolicyIT` |
| A `data:` URL fetched in the browser, as `vaadin-icon` does for an `SvgIcon` | `csp.DataUrlFetchView` | `DataUrlFetchIT` |
| JavaScript run through a `JsInvokers` interface | `js.DeclaredJsView` | `DeclaredJsIT` |
| `executeJs(String)` throws in Java, trace leads to the caller | `js.StringJsView` | `StringJsIT` |
| String JavaScript declared with `@JsStringFallback` runs from the bundle: `executeJs` with parameters and a return value, a JS initializer, a listener filter and event data, a call without parameters that gets the element as `$0`, a function given arguments with `withArguments` | `js.StringFallbackView` | `StringFallbackIT` |
| A connector class of a module, created with `Element.initializeConnector` and called in the same round trip, refused a second time under the same name, created again for a new DOM node | `js.ConnectorView` | `ConnectorIT` |
| Framework JavaScript: focus, page title | `dom.FocusView` | `FocusIT` |
| Navigation through a router link | `routing.NavigationView` | `NavigationIT` |
| Click listener with event data, element listener with an event data property path | `dom.ClickView` | `ClickIT` |
| Keyboard shortcut | `components.ShortcutView` | `ShortcutIT` |
| Server push from a background thread over WebSocket, the default transport, with no fallback | `push.PushView` | `PushIT` |
| Server push from a background thread over long polling | `push.LongPollingPushView` | `LongPollingPushIT` |
| Navigation to a view whose frontend module is in a lazy chunk | `chunk.LazyChunkView` | `LazyChunkIT` |
| A server-side component embedded as a web component in a page that Vaadin does not serve, under the strict policy of that page: rendering, a property from the page, a click, an event to the page | `webcomponent.EmbeddedComponent`, `EmbeddedExporter`, `EmbeddedHostPage` | `EmbeddedWebComponentIT` |

The host page of an embedded web component is not served by Vaadin, so it
sends its own policy and puts its own nonce on the script that loads the web
component. The policy needs `'strict-dynamic'`: the script that Vaadin serves
for the web component adds the scripts of the bundle to the page, and without
`'strict-dynamic'` the browser blocks them.
