# Wire Protocol

What a server response actually contains, how the constant pool keeps it
small, and how an `executeJs` call gets from a Java method to a running
JavaScript function. Read this before adding anything new that travels
between the server and the client.

The mechanics here are internal and may change, but the constraints they
impose on new code are real — most of them only surface as a runtime
failure or a memory leak in a long-lived UI. The checkable form of those
constraints is in the Client-Side JavaScript section of
[`CONVENTIONS.md`](../CONVENTIONS.md); this chapter is the reasoning
behind them.

## The UIDL response

`UidlWriter.createUidl` builds one JSON object per server response. The
keys that matter for new code, in the order the client applies them:

| Key         | Contents                                                       |
| ----------- | -------------------------------------------------------------- |
| `constants` | New constant pool entries (see below), as `id` → value.         |
| `changes`   | State tree changes, each encoded by a `NodeChange`.              |
| `execute`   | Pending `executeJs` invocations, one array per invocation.       |

`MessageHandler` applies them in exactly that order. Constants are
imported as soon as a message arrives, before it is even decided whether
the message is handled now or queued — both changes and invocations
refer to constants, and so does the check for a forced reload during
resynchronization. Changes are applied next, and the `execute` list runs
last, behind a doubly nested post-flush listener, so the scripts see the
DOM that the same response's changes produced, including any post-flush
listener added while applying them.

**The server writes them in a different order: `changes`, then
`execute`, then `constants`.** `encodeChanges` runs first; the
`beforeClientResponse` executions that run during change encoding can
queue more JavaScript, so `dumpPendingJavaScriptInvocations` comes after
it. Both steps register constants — a change for the values it refers
to, an invocation for what it runs — so `dumpConstants` comes last: it
clears the new-key set, and a constant registered after it would miss the
message. Anything new that contributes to the response has to be slotted
into that sequence rather than appended at the end.

## Constant pool

The constant pool deduplicates JSON values that would otherwise be sent
again and again: listener settings shared by many state nodes, and what
each `executeJs` invocation runs. The value is sent once per UI under a
short id, and everything that uses it carries only the id.

- `ConstantPoolKey` wraps the `JsonNode`. Its id is the Base64 encoding
  of the first 64 bits of the SHA-256 digest of `json.toString()`, so
  **identity is by value**: two structurally equal values collapse into
  one entry, and the id is stable across UIs, sessions and server
  restarts.
- The id is computed lazily and cached. **Never mutate the JSON after
  building the key** — the id would then no longer describe the value,
  and the client would resolve the id to whatever was sent first.
- `ConstantPool` lives in `UIInternals`, one per UI. It keeps
  `knownValues` (every id ever sent to this client) and `newKeys` (the
  ids first seen since the last response). `getConstantId` registers,
  `dumpConstants` emits the new ones and clears the set.
- There are two ways in. A `ConstantPoolKey` that is the value of a
  `MapPutChange` is replaced by its id when the `NodeChange` encoders
  call `JacksonCodec.encodeWithConstantPool`; every other node value is
  encoded inline. The key usually sits in the state node, but a feature
  can also create it only while changes are collected. And `UidlWriter`
  registers what each `executeJs` invocation runs directly with the pool
  while encoding it —
  `UidlRequestHandler` does the same for a reload script it adds to a
  response that is already written, which is why it patches `constants`
  in place.

### What is in the pool today

Three kinds of value. Two node features send the settings of a DOM event
listener. `ElementListenerMap` sends one constant per event type on an
element. It stores only a marker in the node and builds the key from the
registered listeners in `collectChanges`, so the JSON is not kept in
memory between responses. `PolymerEventListenerMap` stores the event data
expressions of a Polymer template listener. The third kind is what an
`executeJs` invocation runs, covered [below](#wire-shape).

An `ElementListenerMap` value is an object keyed by the JavaScript
expressions the client evaluates when the event fires. The value of each
key says whether that expression is also a filter that decides whether
the event is sent at all. For an expression the client compiles or reads
itself, it takes one of exactly three forms (a function from the bundle
has an object instead, see
[Declared event data and filters](#declared-event-data-and-filters)):

- `false` — a plain expression, evaluated and sent as event data.
- `true` — a filter with no debounce.
- `[[timeout, phase…], …]` — a filter with debounce settings.

```json
"constants": {
  "RBNvo1WzZ4o=": {},
  "J4r/ss0KY+c=": { "event.clientX": false, "event.clientY": false },
  "24b7yiAh6SA=": { "event.button === 0": true },
  "vdAdQQWwVaQ=": { "1": [[250, "trailing"]] },
  "gKEp5ocBgAc=": { "}value": false }
}
```

Where each of those comes from:

- `{}` — a plain listener with no event data: nothing for the client to
  evaluate, it just sends the event.
- `{ "event.clientX": …, "event.clientY": … }` — two `addEventData(…)`
  calls.
- `{ "event.button === 0": true }` — `setFilter("event.button === 0")`.
- `{ "1": [[250, "trailing"]] }` — `debounce(250)`. There is no real
  filter, so the always-true filter expression `1` carries the debounce
  settings. `1` also shows up as `"1": true` when an element has both
  filtered and unfiltered listeners for one event type, so that the
  unfiltered ones are still notified when no filter matches.
- `{ "}value": false }` — `synchronizeProperty("value")`. The `}` prefix
  (`JsonConstants.SYNCHRONIZE_PROPERTY_TOKEN`) marks a property to read
  off the element and send back, rather than an expression to evaluate.

The change that uses one carries only the id — a `put` on the element's
listener feature with `"key": "click"` and `"value": "J4r/ss0KY+c="`.
That is where the saving is: two thousand buttons sharing one click
listener configuration cost one entry instead of two thousand copies of
the same object, which is what `ConstantPoolPerformanceView` in
`flow-tests` makes visible.

The ids above are the real hashes of those values, but the hash is taken
over `json.toString()` — the compact form, without the spaces the
snippet is pretty-printed with. Anything that changes the serialized
form, key order included, changes the id.

#### Declared event data and filters

`addEventData(DomEventData)` and `setFilterExpression(DomEventFilter)` use a
function that a method of a `@JsDefinition` interface extending `JsSnippets` declares, so the client compiles
nothing from a string. Such an entry is keyed by `@` followed by a short
hash of the function and its captured values (`JsCall.createSnippetKey()`).
No JavaScript expression starts with `@`, so this key never equals the
key of an expression. Its value is an object, not one of the three
debounce forms above, which is how the client tells that it runs a
declared function rather than compiling or reading the key. The
key alone does not tell it: a bundled `@EventData` value, described
below, keeps the expression as its key. The object holds:

- `f` — the id of the declared function. The client calls
  `window.Vaadin.Flow.jsSnippets[id]` with the captures, and calls what
  that returns with the event and the element.
- `j` — instead of `f`, when the bundle lacks the function: the source of
  the function the bundle would register (`EVENT_SETTINGS_SOURCE`). The
  client compiles it once and calls it like the function of `f`. This only
  happens with the Content Security Policy mode `OFF`, in production mode
  or with a development bundle, as described in "Wire shape" below.
- `d` — the debounce settings, in the same three forms as above.
- `c` — the captured values, left out when there are none.
- `s` — `preventDefault` or `stopPropagation`, for
  `preventDefault()` or `stopPropagation()` on a listener with a declared
  filter. The entry runs the filter, and the client calls that method of
  the event only when the filter passes. Its key is the key of the filter
  followed by `.` and the method name. A bundled `@DomEvent` filter,
  described below, uses `s` too, with a different key.
- `e` — `true` for event data declared as `DomEventData<Element>`, left
  out otherwise. The function returns a DOM node, and the client sends the
  id of the closest state node instead (`-1` when there is none), like it
  does for an expression added with `addEventDataElement(String)`. The
  server resolves the id to the element with the same lookup.

```json
{
  "event.clientX": false,
  "@<key of the filter>": { "f": "8f66…a044", "d": true, "c": ["Enter"] }
}
```

Here `<key of the filter>` stands for the 11 characters of the hash, and
`8f66…a044` for the 64 characters of the function id.

When all captured values are plain (strings, numbers, booleans, enums or
`null`), the entry is the same for every element, so it is pooled with the
other entries. A snippet that captures anything else, such as an element,
is sent for this element only, because an element is encoded with its
node id at the time the settings are sent. The `put` value is then a
`ParameterizedConstantPoolKey`, encoded as `[poolId, settings]`, where
`settings` holds the entries of this element in the same form. Pooled
captures are part of the pooled value, so each distinct captured value
adds one pool entry, like a value concatenated into an expression (see
the constraints below). Captures sent for one element only do not:

```json
["RBNvo1WzZ4o=", { "@<key>": { "f": "…", "d": false, "c": [{ "@v-node": 12 }] } }]
```

The client merges the two before it runs the entries. The value of a
declared entry is sent back under its key, and
`DomEvent.getEventData(DomEventData)` reads it with
`ElementListenerMap.getEventDataKey(DomEventData)`.

An `@EventData` value of a `@DomEvent` class is known when the
application is built, so a value that the client would otherwise compile
from a string is generated into `window.Vaadin.Flow.jsSnippets` as a
function of the event and the element, without captures. Its entry keeps
the expression as its key, so the server reads the value as before, but
the value is an object with only `f` and `d`, and the client runs the
function instead of compiling the key. A value mapped to a component or an
element keeps its key with the `]` prefix, its function is the expression
without the prefix, and its object also has `e: true`, so the client sends
the id of the closest state node to the DOM node that the function returns.
The client tells such an entry
from a declared snippet by its key, which does not start with `@`
(`JsonConstants.EVENT_SNIPPET_KEY_PREFIX`). When the bundle has no
function for it, for example because the class changed after the build,
the client compiles the key, without the `]` prefix of a mapped value, and
logs a warning once. When compiling is
blocked too, under a Content Security Policy without `unsafe-eval`, the
client logs an error and the event is not sent, so the server never gets
an event without the value. A declared snippet can fail in three ways:
the bundle lacks it, the source sent in its place does not compile, or a
module it imports is not loaded. It then has no expression to fall back
to, and the client sends `null` for it. It reports the error once with
`Console.reportStacktrace`, so the error also shows in production mode,
where `Console.error` logs nothing. The server sends a snippet the bundle
lacks by its id when it can not tell what the bundle has, or when the
snippet's interface has `@JsDefinitionImport`. Otherwise, with the mode
`OFF`, it sends a plain expression or the source of a snippet instead, as
described for strings below. `BundledEventData` decides for both the
build and the server which values those are and what their ids are:
property paths, including mapped ones such as `]event.target`, and the
keys of a `@PrebuiltEventData` event stay plain expressions.

```json
{
  "event.clientX - element.offsetLeft": { "f": "3a1c…77e0", "d": false },
  "]element.querySelector('.item')": { "f": "6532…c1f6", "d": false, "e": true }
}
```

The `filter` of a `@DomEvent` class is sent the same way when it is not a
property path, and shares the function of an `@EventData` value with the
same expression. Its object has the debounce settings of a filter in `d`.
For `preventDefault()` or `stopPropagation()` on a listener with such a
filter, the key is the conditional expression that a string filter would
get, such as `(event.button === 0) && event.preventDefault()`, and the
object has the function of the filter and `s`. The client runs the
function and calls the method when it returns a truthy value, or compiles
the key when the bundle has no function for it, which does the same. For
a filter that is a property path, the conditional expression is sent as a
plain expression, and the client reads it without compiling it: it reads
the path and calls the method when the value is truthy.

```json
{
  "event.button === 0": { "f": "9d02…5b1e", "d": true },
  "(event.button === 0) && event.preventDefault()": { "f": "9d02…5b1e", "d": false, "s": "preventDefault" }
}
```

### Constraints this puts on new code

- **Nothing is ever evicted, on either side.** The pool grows for the
  lifetime of the UI. A constant pool key is right for a value with few
  distinct shapes repeated over many nodes, and wrong for anything that
  varies per node or per interaction — that just leaks a JSON value per
  interaction into a map that is never cleaned. Declared event data and
  filters with plain captures are pooled too, so a capture that varies
  per node, such as a row id, adds one entry per value.
- **An id names one value, forever.** The client's
  `ConstantPool.importFromJson` accepts a key it already holds only with
  the value it already holds — the same message can legitimately be read
  twice, when it is queued or re-sent — and fails an assertion for a key
  that arrives with a different value. The TypeScript assertions are
  always on, unlike the GWT ones they were ported from. The server's
  `knownValues` set is what keeps each id to one message, so the two
  sides' bookkeeping must stay in step: do not clear or rebuild one
  without the other. Resynchronization deliberately resets neither —
  `StateTree.prepareForResync` rebuilds the client's state tree, and the
  ids in the replayed changes still have to resolve.
- **Read constants by key on the client, and assert presence**, as
  `SimpleElementBindingStrategy.handleDomEvent` does. A missing key means
  the two pools diverged, and failing loudly at that point is far cheaper
  to debug than the behaviour that follows —
  `ServerEventObject.getEventData` has no such guard, and a divergence
  there surfaces as a null dereference several frames away.

## `executeJs` over the wire

There are two ways to run JavaScript from the server, and they share one
wire shape:

- **An expression** — `Page.executeJs(String, Object...)` and
  `Element.executeJs(String, Object...)`. The JavaScript is a string built
  at the call site and compiled in the browser.
- **Declared JavaScript** — `Page.executeJs(Class)` and
  `Element.executeJs(Class)` with an interface annotated with
  `@JsDefinition` that extends `JsInvokers`, whose methods carry their JavaScript in
  `@JsExpression`, and `Page.executeModuleJs(Class)` with one that extends
  `JsModuleInvokers`, whose methods run with a module as `this`: the one
  the declaring interface imports with a `@JsDefinitionImport` without
  names. There a method without `@JsExpression` calls the module's export
  of the same name. The build collects every such method into the bundle as
  a function, so nothing is compiled in the browser: this is the path that
  works under a content security policy without `unsafe-eval`. An optimized
  production build collects only the definitions the bytecode scanner
  reaches, plus those in flow-server's jar and the `@JsStringFallback`
  interfaces; `@Uses` on a reached class keeps one it does not reach.
  The modules a definition imports with `@JsDefinitionImport` go into the
  chunks of the views that reach it, as a `@JsModule` of a reached class
  does. A chunk registers them in `window.Vaadin.Flow.jsDefinitionModules`
  when it loads, and a function takes them from there. A call whose module
  no loaded chunk registered fails through its error channel.
- **Connectors** — `Element.initializeConnector(Class)` with a `JsInvokers`
  interface annotated with `@JsConnectorModule`. The module is registered
  like a `@JsDefinitionImport` module of the interface. The build also
  generates one snippet per connector module into
  `window.Vaadin.Flow.jsSnippets`, as `JsConnectors` describes it. The
  snippet imports the default export and constructs it with the element.
  It stores the instance in the property named by its one capture. The server adds that
  snippet with `addJsInitializer` and sends the calls with the context
  `JsFunctions.elementProperty(name)`, as described below. The snippet is
  sent as `{"@v-fn": {"id": …, "captures": [name]}}`, like a declared
  snippet, though no `JsSnippets` method declares it.

### Server side

Both build a `JavaScriptInvocation` — an expression plus its parameters,
and for declared JavaScript also the `JsCall` it came from — wrap it in a
`PendingJavaScriptInvocation` owned by a `StateNode`, and queue it on
`UIInternals`.

- Parameters are **dry-run encoded in the constructor** so an unsupported
  parameter type throws at the call site, where the stack trace is
  useful. The encoding that actually ships happens when the response is
  written, which is why an `Element` parameter resolves against its
  attachment state at flush time, not at call time.
- `Element.executeJs(String, …)` appends the element itself as an extra
  trailing parameter and wraps the expression in
  `return (async function() { … }).apply($n)`, which is what makes `this`
  the element. A parameter index in user code therefore does not have to
  be the last index on the wire.
- An invocation is sent only once its owner node is attached and visible.
  `dumpPendingJavaScriptInvocations` partitions the queue on visibility
  and retains the rest; detaching the owner discards them. **New code
  must not assume an `executeJs` issued during a request is sent in that
  request's response.**
- The owner of a call of declared JavaScript made through the page is the
  first `Element`, other `Node` or `Component` parameter of the method
  that is not annotated with `@OptionalElement`, so
  `module.method(element)` is held the same way as
  `element.executeJs(Class)`: it is scheduled through the same path and
  queued when the response is written. A connector setup call that has to
  run before the element's other calls marks its element parameter with
  `@OptionalElement`, so it is owned by the root node and queued when made.
  A call without such a parameter, or of a method annotated with
  `@OptionalElement`, is owned by the root node and sent with the next
  response. `Element.executeJs(Class)` refuses an interface with a method
  annotated with `@OptionalElement`, since its calls are always owned by
  the element.
- `then(...)` subscribes to the return value and throws
  `IllegalStateException` once the invocation has been sent. When there
  is a subscriber, `UidlWriter` appends two return-channel parameters,
  success and then error. For an expression it also rewrites the
  expression into a
  `try { Promise.resolve((async function(){ … })()).then($ok, $err) }
  catch { … }` wrapper, so the expression the client runs is not the
  string that was passed in; for declared JavaScript the client does the
  same wrapping itself. The second channel is the error channel a call
  has to report through: anything the client cannot execute must reach
  it, or the `PendingJavaScriptResult` never completes.

### Wire shape

Each invocation is a JSON array whose **last element is a constant pool
id naming what to run** — not the JavaScript itself. The rest are the
parameters. The constant is one of two things:

```json
"constants": {
  "7ItLxuJbO4w=": "return (async function() { this.focus()}).apply($0)",
  "9SyADOkTfys=": { "f": "ef73ee9ae94cdca543ea12f4263d0fcaeec3bdd7f22ce6b1eef43c177cce865e" }
},
"execute": [
  [{ "@v-node": 5 }, "7ItLxuJbO4w="],
  [120, { "@v-node": 5 }, "9SyADOkTfys="]
]
```

- **A string** is an expression: here `element.executeJs("this.focus()")`,
  with the element as its one parameter. The client names the parameters
  `$0`, `$1`, … and compiles the string with them.
- **An object** is declared JavaScript. `f` (`UIDL_KEY_JS_FUNCTION`) is
  the function id — a hex SHA-256 of the method's parameter count, whether
  it is variadic, and its `@JsExpression`, see `JsCall.functionId` — so
  no Java class or method name reaches the browser. Here it is a one-argument method declaring
  `this.scrollTop = $0`. `n` (`UIDL_KEY_JS_ARGUMENT_COUNT`) is added only
  for a variadic method, whose rest parameter the client cannot count.
  The parameters are `[arguments…, element, success?, error?]`, with
  `null` as the element for `Page.executeJs(Class)` and
  `Page.executeModuleJs(Class)`. For the latter the generated function,
  not the wire, supplies the module as `this`. `c`
  (`UIDL_KEY_JS_CONTEXT`) is added for a call through
  `Element.executeJs(Class, JsFunction)` or
  `Page.executeJs(Class, JsFunction)`. The parameters are then
  `[arguments…, context, element, success?, error?]`: the client calls
  `context(element)` right before the call runs and uses the result as
  `this`, failing the call when it is `null` or `undefined`.

A call of declared JavaScript can also arrive as **a string**. With the
Content Security Policy mode `OFF`, in production mode and with a development
bundle, `UidlWriter` sends the declared JavaScript of a call whose function the
bundle lacks, when `JsDefinitionProxy.isSentAsExpression` allows it. A
connector call never arrives as a string, since only the bundle creates the
connector. The string
wraps the JavaScript the way the build generates the function, so the
parameters are the same as for the object form. For a call with a context
function, the script in the string calls the context function with the
element and runs the JavaScript on the result, failing on `null` or
`undefined` as the client does.

A snippet whose function the bundle lacks is sent the same way. Its `@v-fn`
carries `src` instead of `id`: the source of the function the bundle would
register. `JsDefinitionProxy.renderSnippetFunction` renders it, and the build
uses the same method for a snippet without imports. A snippet whose interface
has `@JsDefinitionImport` is never sent as source, since only the build
resolves its modules. The settings of a declared snippet of an event listener
carry `EVENT_SETTINGS_SOURCE` instead of `EVENT_SETTINGS_FUNCTION`, and an
`@EventData` value or `@DomEvent` filter is sent as a plain expression. The
client compiles a source once and keeps it by its text. Unlike an expression,
a source is not put in the constant pool on its own; the settings of a listener
are, as usual.

Because an invocation carries only the id, an expression that runs again
costs a reference, not its text. Declared JavaScript goes one step
further and sends no JavaScript code over the wire when the bundle carries
it, which it always does for the definitions of Flow itself.

Parameters are encoded by `JacksonCodec.encodeWithTypeInfo`. Native JSON
types travel as themselves; everything JSON has no representation for
travels as a single-key wrapper object whose key is reserved:

- `{"@v-node": <nodeId>}` — an `Element` or `Component`, decoded to its
  DOM node.
- `{"@v-return": [<nodeId>, <channelId>]}` — a return channel, decoded to
  a callback that sends a `channel` RPC back to the server.
- `{"@v-fn": {"body": …, "captures": […], "args": […]}}` — a `JsFunction`,
  manifested on the client as a real function with its captures pre-bound.
  This is how `Element.addJsInitializer` ships a user expression as an
  argument of the declared framework call that runs initializers.
- `{"@v-fn": {"id": …, "captures": […]}}` — a `JsFunction` declared as a
  `JsSnippet` by a method of a `@JsDefinition` interface extending
  `JsSnippets`. The client looks the id up in
  `window.Vaadin.Flow.jsSnippets` and calls that function with the
  captures; what it returns is the decoded value, so nothing is compiled
  from a string. That is a function whose body is the declared expression
  and whose parameters are the names of `@JsFunctionParameterNames`, or none without
  it, so no declared JavaScript runs while decoding. The registry is
  separate from `jsDefinitions` because a snippet function is not
  `async`: whatever it is passed to may need its value synchronously. A
  missing id decodes to a function that throws when it is called rather
  than failing the decoding of the whole invocation. Where the error ends up depends on
  the caller: an invocation that calls it reports it through its error
  channel, while a call from an event listener only reaches the browser
  console. A snippet whose interface has `@JsDefinitionImport` takes its
  modules from `window.Vaadin.Flow.jsDefinitionModules` while it is
  decoded, so the declared expression gets the imported names without
  waiting for anything. A module that no loaded chunk registered is logged
  with `Console.error` at that point, so only outside production mode or
  with the `vaadin.browserLog` flag, and
  the value decodes to a function that throws the same error, as for a
  missing id.

`ClientJsonCodec.decodeWithTypeInfo` decodes these **recursively through
objects and arrays**. So that user data can never be mistaken for one of
them, `encodeWithTypeInfo` **prefixes every key of user data that starts
with `@` with another `@`** (`@v-fn` travels as `@@v-fn`, `@@x` as
`@@@x`), and the client removes one `@` from every key that starts with
two. A key with a single leading `@` is therefore always written by the
codec itself: the wrapper keys above, and any other `@v-` key is rejected
outright. The codec tells its own node references apart from user data by
type, not by key: while encoding, `JacksonUtils.NodeSerializer` writes a
node as an embedded `NodeReference` that only the codec turns into
`@v-node`. Declared snippets follow the same rule: a `JsSnippet` or
`JsFunction` that server code puts into a JSON parameter with `putPOJO`,
or into a map, a list or a bean, is written as an unescaped `@v-fn` with
its id and captures, so a library configuration can carry functions at
nested paths. While encoding, `JacksonUtils.SnippetSerializer` writes a
snippet as an embedded POJO, as for a node. Only a snippet declared by a
`@JsDefinition` qualifies, and any other snippet in such a place, such as
a `JsFunction` with a body, fails to encode. Parsing JSON text never
creates a POJO, so data can not produce this marker. This applies only to
parameters of JavaScript calls, not to property values. Elsewhere, such
as in the JSON text of a tree, Jackson writes a function or a declared
snippet as the JSON the client gets for it, as data. The session can be
serialized while such a tree is still kept on the server: by a call that
waits for its response or for a detached element to be attached, by an
initializer that runs again on each attach, or by a snippet that either of
them holds. Java serialization writes a JSON tree as JSON text, which
would turn the snippet into `{}`, or fail for a POJO such as an element.
So the three holders of call arguments, `JavaScriptInvocation` for its
parameters, `JsCall` for its arguments and `JsFunction` for its captures,
write them with `JacksonCodec.toSerializableArguments`: a JSON argument
that holds a snippet, an element or a component becomes plain Java maps
and lists that keep those objects, also inside the array of a variadic
call such as `callJsFunction`, and is turned back into a tree when read.
Any other POJO in it is written as JSON text, as before, since it can hold
values that Java serialization can not write. This covers an argument
itself and a JSON tree inside an array, a map or a collection of an
argument, but not one inside a bean, where Java serialization still
writes the tree as JSON text. The holder writes its own copy of a
converted tree, so after a restore it is no longer the tree that server
code may still hold. That tree is written by Jackson as JSON text and
loses its snippets anyway, so code that keeps such a tree in the session
should build it again when it sends it. A new wrapper type has
to be added to both codecs at once, under a new `@v-` key.

### Client side

`ExecuteJavaScriptProcessor` decodes the parameters and looks up the
constant the invocation names. A missing constant is logged and the
invocation dropped.

- For a string it builds `new Function('$0', …, expression)` and applies
  it with a context object as `this`. That context carries `getNode`,
  `$appId`, the registry and the framework callbacks
  (`attachExistingElement`, `registerInitializer`, `disposeInitializer`,
  `stopApplication`, …) that framework-authored expressions rely on.
- For an object it looks the function up in
  `window.Vaadin.Flow.jsDefinitions`, which the generated bundle fills,
  and applies it to the element with the arguments. A function missing
  from the bundle, or a parameter count that does not match it, is
  reported through the error channel rather than run.
- A method annotated with the internal `@JsWithExecutionContext` is
  generated into `window.Vaadin.Flow.jsDefinitionsWithExecutionContext`
  instead, as a function taking the same context object an expression
  runs against as its first parameter, `$executionContext`, ahead of the
  arguments; `this` is still the element. The client passes the context
  only to a function it finds in that registry, so the bundle decides
  which functions get it and nothing on the wire can ask for it. The
  marker is part of the function id, so the same JavaScript with and
  without it is two functions. It is for framework code that needs the
  callbacks of the context, such as `stopApplication`, and not an API.

**An invocation referencing a node that is not bound yet is deferred, not
dropped**: the processor registers a DOM-node listener and retries the
whole invocation afterwards. An invocation can therefore run after
invocations from a later message, so do not rely on ordering between
`executeJs` calls targeting different elements.

Exceptions thrown by the JavaScript are caught and reported. Outside
production mode the failing expression is logged too; a declared function
is named by what the developer wrote when the development bundle carries
it, and by its function id otherwise.

### Constraints this puts on new code

- **Declared JavaScript** is what the Client-Side JavaScript section of
  [`CONVENTIONS.md`](../CONVENTIONS.md#client-side-javascript) asks for in
  new framework code, because of the properties above: it works without
  `unsafe-eval`, sends no JavaScript code over the wire at runtime when
  bundled, as framework definitions are in the pre-compiled bundles, and
  keeps Java names off the wire.
- **A value concatenated into an expression is a leak.** Every distinct
  expression string becomes a pool entry that is never evicted, so an
  expression with a value baked in adds one per call for the lifetime of
  the UI.
- **Keep what an invocation runs stable.** For the same reason, do not
  generate expression variants per case — one expression with parameters
  is one constant, sent once.
- **Subscribe before it is sent.** Attach `then(...)` on the same server
  visit that created the invocation.
