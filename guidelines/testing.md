# Testing

The rules for writing and debugging tests are in the Testing section of
[`CONVENTIONS.md`](../CONVENTIONS.md#testing). This chapter covers where the
tests live and how to build an integration test for a feature that wraps a
browser API.

## Where tests live

**Unit tests** live in `src/test/java/` in each module. They use JUnit and make
heavy use of Mockito, and they focus on the behavior of individual classes.

**Integration tests** live in `flow-tests/`. They use TestBench for browser
automation, exercise the full client-server interaction, and require a running
application server (the Maven build starts and stops it). See
[flow-tests/README.md](../flow-tests/README.md) for which module a new IT
belongs in.

**Client-side tests** live in `flow-client/src/test/frontend/`. They are
TypeScript tests run with Web Test Runner in a headless browser; run them with
`npm test` in `flow-client`.

## Testing a browser-API wrapper

When a browser-facing feature needs an IT, the real browser API is rarely
deterministic enough to test against — it asks for permission, depends on the
device, or never fails on demand. Mock the browser API in the test view
instead:

- Trigger the error branch with an option value rather than with timing. For
  geolocation, `maximumAge === -1` works.
- If the API streams updates (e.g. `watchPosition`), simulate them with
  `setInterval`, and verify that the matching cancel call (e.g. `clearWatch`)
  actually stops them.
- If floating-point arithmetic would make the assertions brittle, simplify the
  mock to emit stable values — different timestamps are enough to tell updates
  apart.
- Add a short settle pause before counting updates after a stop-like action.
  An event already in flight can still land right after the stop marker
  appears in the DOM.

## Testing client-side routing and history

The cases to check are in the Testing section of
[`CONVENTIONS.md`](../CONVENTIONS.md#testing). Each one has hidden a real bug:

- **Back alone is not enough.** A fix that is right for one step back can drop
  the entries ahead after a cancelled forward, or the entries in between after
  a cancelled `history.go(-2)`. Assert what back and forward reach after the
  cancel, not only the URL right after it.
- **Reload.** The session history survives a reload and client memory does
  not, so anything Flow left in an entry shows up only then.
- **Quick repeats.** Two back presses within one server round trip
  (`history.back(); setTimeout(() => history.back(), 20)`) run the server's
  answer to the first against the state of the second.
- **Query string and fragment.** A URL the code rebuilds instead of reading
  it from the browser only differs from the original once it has a query or a
  fragment.
- **Both routers.** The test module decides the router, not the test. React
  Router runs in `test-default`, vaadin-router in `test-vaadin-router`. Check
  which router a module runs before counting its ITs as coverage for a mode;
  a test that passes in the wrong module proves nothing about the other.
- **Client-only decisions.** A guard that keeps code out of one router mode,
  or decides how many steps to move, is client logic. A client-side test in
  `flow-client/src/test/frontend/` can call the container's callbacks
  directly and assert `history.state` and the URL, which an IT that only
  compares URLs cannot.

## Waiting for a state

When an assertion becomes a wait, a bare `TimeoutException` does not say what
went wrong. `verifyTitle` in
[PageIT](../flow-tests/test-default/src/test/java/com/vaadin/flow/test/dom/PageIT.java)
shows how to keep the failure message, with the expected and the actual value.

Calling `checkLogsForErrors()` after each step rather than once at the end
means a failure points at the step that caused it.
