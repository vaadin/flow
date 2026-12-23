import { expect } from '@open-wc/testing';
import sinon from 'sinon';
import { type StateChangeHandler, UIState } from '../../../../../main/frontend/internal/client/UILifecycle';
import type { EventRemover } from '../../../../../main/frontend/internal/EventRemover';
import { testRegistry } from '../testRegistry';
import { DefaultConnectionStateHandler } from '../../../../../main/frontend/internal/client/communication/DefaultConnectionStateHandler';
import { LoadingIndicatorStateHandler } from '../../../../../main/frontend/internal/client/communication/LoadingIndicatorStateHandler';
import { XhrConnectionError } from '../../../../../main/frontend/internal/client/communication/XhrConnectionError';
import type {
  VaadinRequestFailure,
  VaadinRequestOutcome
} from '../../../../../main/frontend/internal/client/communication/VaadinRequest';
import type { PushConnection } from '../../../../../main/frontend/internal/client/communication/PushConnection';
import {
  CONNECTED,
  CONNECTION_LOST,
  getState,
  RECONNECTING
} from '../../../../../main/frontend/internal/client/ConnectionIndicator';

function makeRegistry(reconnectAttempts = 3, configuredHeartbeatInterval = 300) {
  const log = {
    reconnectionAttempts: [] as number[],
    requests: [] as Array<VaadinRequestFailure | VaadinRequestOutcome>,
    heartbeatSends: 0,
    sessionExpired: 0,
    unrecoverable: [] as string[],
    states: [] as string[],
    endRequests: 0,
    // The order of request aborts, failed attempts and ends, as ending a
    // request re-sends.
    requestCalls: [] as string[],
    failedPayloads: [] as Array<Record<string, unknown>>
  };
  // Whether a request is active, and whether it is an XHR left without a
  // response that going offline or back online aborts, with its payload.
  const payload: Record<string, unknown> = { rpc: [] };
  const request = { active: false, abortable: false, payload };
  const lifecycleHandlers: StateChangeHandler[] = [];
  let state: UIState = UIState.RUNNING;
  let heartbeatInterval = 300;
  const registry = testRegistry({
    UILifecycle: {
      isRunning: () => state === UIState.RUNNING,
      getState: () => state,
      setState: (s: UIState) => {
        state = s;
        log.states.push(s);
      },
      addHandler: (handler: StateChangeHandler): EventRemover => {
        lifecycleHandlers.push(handler);
        return { remove: () => lifecycleHandlers.splice(lifecycleHandlers.indexOf(handler), 1) };
      }
    },
    ReconnectConfiguration: {
      getReconnectAttempts: () => reconnectAttempts,
      getReconnectInterval: () => 5000,
      getDialogText: () => null,
      getDialogTextGaveUp: () => null
    },
    RequestResponseTracker: {
      hasActiveRequest: () => request.active,
      endRequest: () => {
        request.active = false;
        log.endRequests++;
        log.requestCalls.push('end');
      }
    },
    Heartbeat: {
      setInterval: (interval: number) => {
        heartbeatInterval = interval;
      },
      getInterval: () => heartbeatInterval,
      send: () => log.heartbeatSends++
    },
    ApplicationConfiguration: { getHeartbeatInterval: () => configuredHeartbeatInterval },
    MessageSender: {
      sendInvocationsToServer: () => {},
      resendQueuedMessages: (attempt: number) => log.reconnectionAttempts.push(attempt),
      failAttempt: (payload: Record<string, unknown>, failure: VaadinRequestFailure) => {
        log.requests.push(failure);
        log.failedPayloads.push(payload);
        log.requestCalls.push(`fail:${failure.reason}`);
      },
      failPushAttempt: (failure: VaadinRequestFailure) => log.requests.push(failure),
      settleRequest: (_payload: Record<string, unknown>, outcome: VaadinRequestOutcome) => log.requests.push(outcome),
      discardSentRequests: () => {}
    },
    XhrConnection: {
      abortActiveRequest: () => {
        const aborted = request.abortable;
        request.abortable = false;
        log.requestCalls.push('abort');
        return aborted ? request.payload : null;
      }
    },
    SystemErrorHandler: {
      handleSessionExpiredError: () => log.sessionExpired++,
      handleUnrecoverableError: (_caption: string, message: string) => log.unrecoverable.push(message)
    }
  });
  // The real loading handler, which shows connected when a reconnect resolves.
  registry.register('LoadingIndicatorStateHandler', new LoadingIndicatorStateHandler(registry));
  return { log, lifecycleHandlers, request, registry };
}

// The handler listens on window for the browser's connectivity events.
function dispatch(type: 'online' | 'offline'): void {
  window.dispatchEvent(new Event(type));
}

function xhrError(payload: Record<string, unknown>, status = 500, responseText = ''): XhrConnectionError {
  const xhr = { status, responseText } as unknown as XMLHttpRequest;
  return new XhrConnectionError(xhr, payload, null);
}

describe('DefaultConnectionStateHandler', () => {
  beforeEach(() => {
    (window as { Vaadin?: unknown }).Vaadin = { connectionState: { state: '' } };
  });
  afterEach(() => {
    delete (window as { Vaadin?: unknown }).Vaadin;
  });

  it('re-sends the queued payload immediately on the first xhr failure', () => {
    // Beyond the Java suite: GwtDefaultConnectionStateHandlerTest covers the browser events only; the xhr and push entry points have no Java case.
    const registry = makeRegistry(3);
    const handler = new DefaultConnectionStateHandler(registry.registry);
    handler.xhrException(xhrError({ rpc: 1 }));
    // First attempt -> immediate doReconnect -> resendQueuedMessages(1).
    expect(registry.log.reconnectionAttempts).to.deep.equal([1]);
  });

  it('runs one reconnect when failures overlap, not one per failure', () => {
    // Beyond the Java suite: No Java case covers overlapping scheduled
    // reconnects. Each failure schedules its own retry, but only one of them
    // may run: firing them all makes the client retry faster than it is
    // configured to and re-send the same payload more often than intended.
    const clock = sinon.useFakeTimers();
    try {
      const registry = makeRegistry(10);
      const handler = new DefaultConnectionStateHandler(registry.registry);

      // The first failure retries immediately, the next two each schedule one.
      handler.xhrException(xhrError({ rpc: 1 }));
      handler.xhrException(xhrError({ rpc: 2 }));
      clock.tick(2000);
      handler.xhrException(xhrError({ rpc: 3 }));
      clock.tick(20000);

      expect(registry.log.reconnectionAttempts).to.deep.equal([1, 3]);
    } finally {
      clock.restore();
    }
  });

  it('sends a heartbeat (not a payload) to reconnect a heartbeat failure', () => {
    // Beyond the Java suite: No Java case covers the heartbeat reconnect path.
    const registry = makeRegistry(3);
    const handler = new DefaultConnectionStateHandler(registry.registry);
    handler.heartbeatException({} as XMLHttpRequest, new Error('down'));
    expect(registry.log.heartbeatSends).to.equal(1);
    expect(registry.log.reconnectionAttempts).to.deep.equal([]);
  });

  it('treats a 403 heartbeat as session expiry and stops the application', () => {
    // Beyond the Java suite: No Java case covers the 403 heartbeat.
    const registry = makeRegistry(3);
    const handler = new DefaultConnectionStateHandler(registry.registry);
    handler.heartbeatInvalidStatusCode({ status: 403 } as XMLHttpRequest);
    expect(registry.log.sessionExpired).to.equal(1);
    expect(registry.log.states).to.deep.equal(['TERMINATED']);
  });

  it('treats a 401 xhr as unauthorized (session expired) without reconnecting', () => {
    // Beyond the Java suite: No Java case covers the 401 xhr.
    const registry = makeRegistry(3);
    const handler = new DefaultConnectionStateHandler(registry.registry);
    handler.xhrInvalidStatusCode(xhrError({}, 401));
    expect(registry.log.sessionExpired).to.equal(1);
    expect(registry.log.reconnectionAttempts).to.deep.equal([]);
    // The request fails with the status and ends as rejected, before the
    // application stops and discards what is left.
    expect(registry.log.requests).to.deep.equal([{ reason: 'http', status: 401 }, 'rejected']);
  });

  it('reports an unrecoverable error for invalid xhr content (no refresh token)', () => {
    // Beyond the Java suite: No Java case covers invalid xhr content.
    const registry = makeRegistry(3);
    const handler = new DefaultConnectionStateHandler(registry.registry);
    handler.xhrInvalidContent(xhrError({}, 200, 'not json'));
    expect(registry.log.unrecoverable).to.have.length(1);
    expect(registry.log.requests).to.deep.equal([{ reason: 'invalid-response', status: 200 }, 'discarded']);
    expect(registry.log.states).to.deep.equal(['TERMINATED']);
  });

  it('reports a push communication error', () => {
    // Beyond the Java suite: No Java case covers pushError.
    const registry = makeRegistry(3);
    const handler = new DefaultConnectionStateHandler(registry.registry);
    handler.pushError({ isBidirectional: () => true } as never, { transport: 'websocket' });
    expect(registry.log.unrecoverable[0]).to.contain('websocket');
  });
  it('reconnects a pending push reconnect only for a bidirectional transport', () => {
    // Beyond the Java suite: No Java case covers pushReconnectPending.
    const registry = makeRegistry(3);
    const handler = new DefaultConnectionStateHandler(registry.registry);
    const initialState = getState();

    // Long polling does not necessarily know when the connection is available
    // again, so the reconnect is left to the next failing xhr, however often
    // it closes.
    const longPolling: Partial<PushConnection> = {
      isBidirectional: () => false,
      getTransportType: () => 'long-polling'
    };
    handler.pushReconnectPending(longPolling as PushConnection);
    handler.pushReconnectPending(longPolling as PushConnection);
    expect(getState()).to.equal(initialState);
    expect(registry.log.heartbeatSends).to.equal(0);

    // A bidirectional transport tells us when it is back, so reconnect now.
    handler.pushReconnectPending({ isBidirectional: () => true } as never);
    expect(getState()).to.equal(RECONNECTING);
    expect(registry.log.heartbeatSends).to.equal(1);
  });

  it('reports why each failed attempt of a request failed', () => {
    const registry = makeRegistry(10);
    const handler = new DefaultConnectionStateHandler(registry.registry);

    handler.xhrException(xhrError({ rpc: 1 }));
    // A request that got no response at all completes with status 0.
    handler.xhrInvalidStatusCode(xhrError({ rpc: 1 }, 0));
    handler.xhrInvalidStatusCode(xhrError({ rpc: 1 }, 500));
    handler.pushNotConnected({ rpc: 1 });
    handler.pushReconnectPending({ isBidirectional: () => true } as never);
    handler.pushInvalidContent({ isBidirectional: () => true } as never, 'not json');

    expect(registry.log.requests).to.deep.equal([
      { reason: 'network' },
      { reason: 'network' },
      { reason: 'http', status: 500 },
      { reason: 'network' },
      { reason: 'network' },
      { reason: 'invalid-response' }
    ]);
  });

  it('checks the connection with a heartbeat when reopening a receive-only websocket fails', () => {
    // Beyond the Java suite: No Java case covers pushReconnectPending.
    const registry = makeRegistry(3);
    const handler = new DefaultConnectionStateHandler(registry.registry);
    const initialState = getState();
    const websocket: Partial<PushConnection> = { isBidirectional: () => false, getTransportType: () => 'websocket' };

    // The server may close the websocket on purpose, and it reopens.
    handler.pushReconnectPending(websocket as PushConnection);
    handler.pushOk(websocket as PushConnection);
    handler.pushReconnectPending(websocket as PushConnection);
    expect(getState()).to.equal(initialState);
    expect(registry.log.heartbeatSends).to.equal(0);

    // Reopening it failed, so the connection is checked over HTTP, which
    // decides whether to reconnect.
    handler.pushReconnectPending(websocket as PushConnection);
    expect(getState()).to.equal(initialState);
    expect(registry.log.heartbeatSends).to.equal(1);

    // The heartbeat succeeded, and further failed reopens add nothing to it.
    handler.pushReconnectPending(websocket as PushConnection);
    expect(registry.log.heartbeatSends).to.equal(1);
    // Messages to the server go over XHR, so no request failed with the
    // websocket.
    expect(registry.log.requests).to.deep.equal([]);

    // While reconnecting, the reconnect logic already sends heartbeats.
    handler.pushOk(websocket as PushConnection);
    handler.pushReconnectPending(websocket as PushConnection);
    handler.heartbeatException({} as XMLHttpRequest, new Error('down'));
    expect(getState()).to.equal(RECONNECTING);
    const heartbeatSends = registry.log.heartbeatSends;
    handler.pushReconnectPending(websocket as PushConnection);
    expect(registry.log.heartbeatSends).to.equal(heartbeatSends);
  });

  it('does not check a lost receive-only websocket while offline', () => {
    // Beyond the Java suite: No Java case covers pushReconnectPending.
    const registry = makeRegistry(3);
    const handler = new DefaultConnectionStateHandler(registry.registry);
    const websocket: Partial<PushConnection> = { isBidirectional: () => false, getTransportType: () => 'websocket' };

    // Going offline pauses heartbeats, and the websocket drops with it.
    dispatch('offline');
    handler.pushReconnectPending(websocket as PushConnection);
    handler.pushReconnectPending(websocket as PushConnection);
    expect(registry.log.heartbeatSends).to.equal(0);
    expect(getState()).to.equal(CONNECTION_LOST);
  });

  it('stops heartbeats while the browser is offline and resumes them', () => {
    // Ported from test_browserEvents_stopsHeartbeats.
    // The Java suite configures the same interval it sets on the heartbeat,
    // because resuming restores the configured one.
    const registry = makeRegistry(3, 10);
    new DefaultConnectionStateHandler(registry.registry);
    registry.registry.getHeartbeat().setInterval(10);

    dispatch('offline');
    expect(registry.registry.getHeartbeat().getInterval()).to.equal(0);

    dispatch('online');
    expect(registry.registry.getHeartbeat().getInterval()).to.equal(10);
  });

  it('goes to connection-lost offline, reconnecting online, and back', () => {
    // Ported from test_onlineEventFollowedByOffline_connectionLost.
    const registry = makeRegistry(3);
    new DefaultConnectionStateHandler(registry.registry);

    dispatch('offline');
    expect(getState()).to.equal(CONNECTION_LOST);

    dispatch('online');
    expect(getState()).to.equal(RECONNECTING);

    dispatch('offline');
    expect(getState()).to.equal(CONNECTION_LOST);
  });

  it('reports connected once the verifying heartbeat succeeds', () => {
    // Ported from test_onlineEventHeartbeatSucceeds_connected.
    const registry = makeRegistry(3);
    const handler = new DefaultConnectionStateHandler(registry.registry);

    dispatch('offline');
    expect(getState()).to.equal(CONNECTION_LOST);

    dispatch('online');
    expect(getState()).to.equal(RECONNECTING);

    handler.heartbeatOk();
    expect(getState()).to.equal(CONNECTED);
  });

  it('ends a request left without a response when back online', () => {
    // Beyond the Java suite: a request sent while the network is gone may wait
    // for a response forever, and no other message is sent before it ends.
    // Ending it re-sends the pending messages.
    const registry = makeRegistry(10);
    new DefaultConnectionStateHandler(registry.registry);

    // Returns how many times going online ended a request.
    const goOnline = (active: boolean, abortable: boolean): number => {
      dispatch('offline');
      registry.request.active = active;
      registry.request.abortable = abortable;
      registry.log.requestCalls.length = 0;
      const endRequests = registry.log.endRequests;
      dispatch('online');
      return registry.log.endRequests - endRequests;
    };

    // A request that is not waiting for an XHR response, e.g. one pushed over
    // a bidirectional websocket, is left alone.
    expect(goOnline(true, false)).to.equal(0);
    // An aborted XHR whose request has already ended is neither reported nor
    // ended again.
    expect(goOnline(false, true)).to.equal(0);
    expect(registry.log.requestCalls).to.deep.equal(['abort']);
    expect(goOnline(true, true)).to.equal(1);
    expect(registry.request.active).to.be.false;
    // Ending the request re-sends it, so the hung one is aborted and its
    // attempt reported as failed first.
    expect(registry.log.requestCalls).to.deep.equal(['abort', 'fail:network', 'end']);
    expect(registry.log.failedPayloads[0]).to.equal(registry.request.payload);
    // The heartbeat still verifies the connection.
    expect(registry.log.heartbeatSends).to.equal(1);
    expect(getState()).to.equal(RECONNECTING);
  });

  it('aborts a request left without a response when going offline', () => {
    // Beyond the Java suite: giving up ends the request, but its XHR stays
    // open, and a late failure or response would still be handled.
    const registry = makeRegistry(10);
    new DefaultConnectionStateHandler(registry.registry);
    registry.request.active = true;
    registry.request.abortable = true;

    dispatch('offline');

    // The attempt is reported as failed before giving up ends the request.
    expect(registry.log.requestCalls).to.deep.equal(['abort', 'fail:network', 'end']);
    expect(registry.log.failedPayloads[0]).to.equal(registry.request.payload);
    expect(getState()).to.equal(CONNECTION_LOST);
  });

  it('keeps reconnecting while heartbeats fail, then gives up', () => {
    // Ported from test_onlineEventButHeartbeatFails_continuesReconnectingAndFinallyGivesUp.
    const registry = makeRegistry(3);
    const handler = new DefaultConnectionStateHandler(registry.registry);

    dispatch('offline');
    expect(getState()).to.equal(CONNECTION_LOST);

    dispatch('online');
    expect(getState()).to.equal(RECONNECTING);

    // Second attempt (the first one follows the transition to RECONNECTING):
    // still reconnecting.
    handler.heartbeatException(new XMLHttpRequest(), new Error('some exception'));
    expect(getState()).to.equal(RECONNECTING);

    // Third attempt: gives up.
    handler.heartbeatException(new XMLHttpRequest(), new Error('some exception'));
    expect(getState()).to.equal(CONNECTION_LOST);
  });
});
