// Beyond the Java suite: XhrConnection has no Java test class in src/test/java or
// src/test-gwt/java, so every case here is beyond the Java suite.
import { expect } from '@open-wc/testing';
import {
  XhrConnection,
  XhrResponseHandler
} from '../../../../../main/frontend/internal/client/communication/XhrConnection';
import { VaadinServerMessage } from '../../../../../main/frontend/internal/client/communication/VaadinServerMessage';
import { MessageHandler } from '../../../../../main/frontend/internal/client/communication/MessageHandler';
import {
  MessageSender,
  ResynchronizationState
} from '../../../../../main/frontend/internal/client/communication/MessageSender';
import { RequestResponseTracker } from '../../../../../main/frontend/internal/client/communication/RequestResponseTracker';
import { ClientEvents } from '../../../../../main/frontend/internal/client/ClientEvents';
import { UILifecycle, UIState } from '../../../../../main/frontend/internal/client/UILifecycle';
import { testRegistry, type TestRegistry } from '../testRegistry';

function makeRegistry() {
  const calls: string[] = [];
  const message = new VaadinServerMessage();
  let handled: unknown[] = [];
  const registry: any = {
    calls,
    message,
    getHandled: () => handled,
    getConnectionStateHandler: () => ({
      xhrInvalidStatusCode: () => calls.push('invalidStatus'),
      xhrException: () => calls.push('exception'),
      xhrInvalidContent: () => calls.push('invalidContent'),
      xhrOk: () => calls.push('ok')
    }),
    getMessageHandler: () => ({
      announceMessage: () => {
        calls.push('announced');
        return message;
      },
      handleMessage: (...args: unknown[]) => {
        handled = args;
        calls.push('handled');
      }
    }),
    getMessageSender: () => ({ isStale: () => false, isAwaitingReply: () => false, replyArrived: () => {} }),
    getApplicationConfiguration: () => ({ getServiceUrl: () => '/app', getUIId: () => 7 })
  };
  return registry;
}

// A client whose sender, request tracker and message handler are the real ones,
// so a reply runs the whole way from the XHR response to the UI. Each XHR the
// sender makes is kept, to be answered whenever the test lets it complete.
function makeClient() {
  const log = { stopLoadings: 0, unrecoverableErrors: 0, connectionOks: 0, connectionFailures: 0 };
  const xhrs: XhrResponseHandler[] = [];
  let invocations: unknown[] = [];
  const registry: TestRegistry = testRegistry({
    ClientEvents: new ClientEvents(),
    ServerRpcQueue: {
      isEmpty: () => invocations.length === 0,
      toJson: () => invocations,
      clear: () => {
        invocations = [];
      },
      isFlushPending: () => false
    },
    XhrConnection: {
      send: (payload: Record<string, unknown>) => {
        const handler = new XhrResponseHandler(registry);
        handler.setPayload(payload);
        xhrs.push(handler);
      },
      clearWebkitMaybeIgnoringRequests: () => {}
    },
    ConnectionStateHandler: {
      xhrOk: () => {
        log.connectionOks++;
      },
      xhrInvalidStatusCode: () => {
        log.connectionFailures++;
      },
      xhrException: () => {
        log.connectionFailures++;
      }
    },
    LoadingIndicatorStateHandler: {
      startLoading: () => {},
      stopLoading: () => {
        log.stopLoadings++;
      }
    },
    SystemErrorHandler: {
      handleUnrecoverableError: () => {
        log.unrecoverableErrors++;
      }
    },
    StateTree: { prepareForResync: () => {} },
    ConstantPool: { importFromJson: () => {} },
    ExecuteJavaScriptProcessor: { execute: () => {} },
    DependencyLoader: { loadDependencies: () => {} },
    ResourceLoader: { clearLoadedResourceById: () => {} },
    ApplicationConfiguration: { getMaxMessageSuspendTimeout: () => 1000000 },
    PushConfiguration: { isPushEnabled: () => false }
  }).registerResettable('UILifecycle', () => {
    const lifecycle = new UILifecycle();
    lifecycle.setState(UIState.RUNNING);
    return lifecycle;
  });
  registry
    .register('MessageHandler', new MessageHandler(registry))
    .register('MessageSender', new MessageSender(registry))
    .register('RequestResponseTracker', new RequestResponseTracker(registry));
  const messages: VaadinServerMessage[] = [];
  registry.getClientEvents().addEventListener('vaadin-server-message', ({ detail }) => messages.push(detail));
  return {
    log,
    xhrs,
    messages,
    registry,
    // Sends an invocation, as a user action does.
    act: () => {
      invocations.push({ type: 'event' });
      registry.getMessageSender().sendInvocationsToServer();
    },
    reply: (xhr: XhrResponseHandler, json: Record<string, unknown>) =>
      xhr.onSuccess({ responseText: JSON.stringify(json) } as XMLHttpRequest)
  };
}

// What the server replies to a message id it has already processed, without
// the empty changes, which the fake state tree cannot take.
const SYNC_ERROR = {
  meta: { appError: { caption: 'Synchronization Error', url: null, message: null, details: null } },
  syncId: -1
};

describe('XhrConnection', () => {
  describe('class', () => {
    it('builds the UIDL request URI from the configuration', () => {
      const connection = new XhrConnection(makeRegistry());
      expect(connection.getUri()).to.equal('/app?v-r=uidl&v-uiId=7');
    });

    it('routes a valid 200 response to the message handler', () => {
      const registry = makeRegistry();
      const handler = new XhrResponseHandler(registry);
      const payload = { rpc: [] };
      handler.setPayload(payload);
      handler.onSuccess({ responseText: '{"syncId":3}' } as any);
      // The message is announced before parsing, and handed on with the payload
      // the response replies to.
      expect(registry.calls).to.deep.equal(['announced', 'ok', 'handled']);
      const [json, message, repliedTo] = registry.getHandled();
      expect(json).to.deep.equal({ syncId: 3 });
      expect(message).to.equal(registry.message);
      expect(repliedTo).to.equal(payload);
    });

    it('reports invalid content when the response is not JSON', () => {
      const registry = makeRegistry();
      const handler = new XhrResponseHandler(registry);
      handler.setPayload({ rpc: [] });
      handler.onSuccess({ responseText: 'not json' } as any);
      expect(registry.calls).to.deep.equal(['announced', 'invalidContent']);
      expect(registry.message.outcome).to.equal('discarded');
    });

    it('routes an invalid status code (no exception) to xhrInvalidStatusCode', () => {
      const registry = makeRegistry();
      const handler = new XhrResponseHandler(registry);
      handler.setPayload({ rpc: [] });
      handler.onFail({} as any, null);
      expect(registry.calls).to.deep.equal(['invalidStatus']);
    });

    it('routes a network exception to xhrException', () => {
      const registry = makeRegistry();
      const handler = new XhrResponseHandler(registry);
      handler.setPayload({ rpc: [] });
      handler.onFail({} as any, new Error('boom'));
      expect(registry.calls).to.deep.equal(['exception']);
    });

    // A fake XMLHttpRequest standing in for the real one, so send() can be
    // driven without a server. It records whether an "error" listener was
    // registered, which is what would report a network failure twice.
    function fakeXhr(behaviour: { throwOnSend?: boolean; status?: number; stayOpened?: boolean }) {
      const state = { errorListener: false, opened: '', sent: 0 };
      const xhr = {
        readyState: 0,
        status: 0,
        responseText: '',
        withCredentials: false,
        onreadystatechange: null as (() => void) | null,
        set onerror(_listener: unknown) {
          state.errorListener = true;
        },
        open: (_method: string, url: string) => {
          state.opened = url;
        },
        setRequestHeader: () => {},
        abort: () => {
          // A request in progress completes synchronously with status 0.
          xhr.readyState = 4;
          xhr.status = 0;
          xhr.onreadystatechange?.();
        },
        send: () => {
          state.sent += 1;
          if (behaviour.throwOnSend === true) {
            throw new Error('blocked by the browser');
          }
          if (behaviour.stayOpened === true) {
            // OPENED: the request was never actually dispatched.
            xhr.readyState = 1;
            return;
          }
          xhr.readyState = 4;
          xhr.status = behaviour.status ?? 0;
          xhr.onreadystatechange?.();
          // A network failure fires "error" after the DONE ready state; the
          // connection must not be listening for it.
          if (state.errorListener) {
            throw new Error('the error event would report the failure twice');
          }
        }
      };
      return { xhr, state };
    }

    function withFakeXhr<T>(fake: ReturnType<typeof fakeXhr>, run: () => T): T {
      const original = window.XMLHttpRequest;
      const stub = function XhrStub() {
        return fake.xhr;
      };
      // The code under test compares against XMLHttpRequest.DONE.
      (stub as unknown as { DONE: number }).DONE = 4;
      (window as unknown as { XMLHttpRequest: unknown }).XMLHttpRequest = stub;
      try {
        return run();
      } finally {
        (window as unknown as { XMLHttpRequest: unknown }).XMLHttpRequest = original;
      }
    }

    it('reports a failed request once, from the ready-state handler only', () => {
      const registry = makeRegistry();
      const fake = fakeXhr({ status: 0 });
      withFakeXhr(fake, () => new XhrConnection(registry).send({ rpc: [] }));
      expect(registry.calls).to.deep.equal(['invalidStatus']);
      expect(fake.state.errorListener).to.be.false;
    });

    it('reports a synchronous send failure as an exception', () => {
      const registry = makeRegistry();
      const fake = fakeXhr({ throwOnSend: true });
      const connection = new XhrConnection(registry);
      withFakeXhr(fake, () => connection.send({ rpc: [] }));
      expect(registry.calls).to.deep.equal(['exception']);
      // The failed request is no longer waiting for its response.
      expect(connection.abortActiveRequest()).to.be.null;
    });

    it('re-sends a request WebKit may have ignored during navigation', async () => {
      // A request that never leaves readyState OPENED is re-sent every 250 ms
      // while the beforeunload flag is set, which is the browser bug this
      // retry loop works around. The test browser reports the WebKit engine,
      // so the branch is reachable.
      const registry = makeRegistry();
      const fake = fakeXhr({ stayOpened: true });
      const connection = new XhrConnection(registry);
      // beforeunload sets the flag that arms the retry.
      window.dispatchEvent(new Event('beforeunload'));

      withFakeXhr(fake, () => connection.send({ rpc: [] }));
      expect(fake.state.sent).to.equal(1);

      await new Promise((resolve) => {
        setTimeout(resolve, 400);
      });
      expect(fake.state.sent).to.be.greaterThan(1);

      // Ending the response handling clears the flag, which stops the loop.
      // The retry already scheduled still re-sends once — it checks the flag
      // only after resending, as Java does — and no further one is scheduled.
      connection.clearWebkitMaybeIgnoringRequests();
      await new Promise((resolve) => {
        setTimeout(resolve, 400);
      });
      const sentWhenStopped = fake.state.sent;
      await new Promise((resolve) => {
        setTimeout(resolve, 400);
      });
      expect(fake.state.sent).to.equal(sentWhenStopped);
    });

    it('aborts a request left without a response without reporting it', () => {
      const registry = makeRegistry();
      const fake = fakeXhr({ stayOpened: true });
      const connection = new XhrConnection(registry);
      const payload = { rpc: [] };
      withFakeXhr(fake, () => connection.send(payload));

      expect(connection.abortActiveRequest()).to.equal(payload);
      expect(fake.xhr.readyState).to.equal(4);
      // The request is aborted only once.
      expect(connection.abortActiveRequest()).to.be.null;
      expect(registry.calls).to.deep.equal([]);
    });

    it('does not abort a request that already completed', () => {
      const registry = makeRegistry();
      const connection = new XhrConnection(registry);
      withFakeXhr(fakeXhr({ status: 0 }), () => connection.send({ rpc: [] }));

      expect(connection.abortActiveRequest()).to.be.null;
      expect(registry.calls).to.deep.equal(['invalidStatus']);
    });

    it('keeps tracking a re-sent request when the earlier one completes', () => {
      const registry = makeRegistry();
      const connection = new XhrConnection(registry);
      const first = fakeXhr({ stayOpened: true });
      const second = fakeXhr({ stayOpened: true });
      const resent = { rpc: [], clientId: 1 };
      withFakeXhr(first, () => connection.send({ rpc: [], clientId: 0 }));
      withFakeXhr(second, () => connection.send(resent));

      // The earlier request finally fails while the re-sent one still waits.
      first.xhr.readyState = 4;
      first.xhr.onreadystatechange?.();

      expect(connection.abortActiveRequest()).to.equal(resent);
      expect(second.xhr.readyState).to.equal(4);
    });

    describe('reply to a payload the client no longer waits for', () => {
      // A request delayed in the network, a reconnect that resends its payload
      // and gets it confirmed, and a newer request: the reply the server gives
      // the delayed copy is a synchronization error.
      function reconnectWhileFirstRequestIsHeld() {
        const client = makeClient();
        client.act(); // client id 0, held in the network
        const held = client.xhrs[0];
        client.registry.getMessageSender().resendQueuedMessages(1);
        client.reply(client.xhrs[1], { syncId: 0, clientId: 1 });
        client.act(); // client id 1
        client.reply(client.xhrs[2], { syncId: 1, clientId: 2 });
        return { client, held };
      }

      it('keeps the UI running when the reply to a delayed copy of a confirmed payload is a sync error', () => {
        const { client, held } = reconnectWhileFirstRequestIsHeld();
        const stopLoadings = client.log.stopLoadings;
        const connectionOks = client.log.connectionOks;

        client.reply(held, SYNC_ERROR);

        expect(client.registry.getUILifecycle().getState()).to.equal(UIState.RUNNING);
        expect(client.log.unrecoverableErrors).to.equal(0);
        expect(client.messages.at(-1)!.outcome).to.equal('discarded');
        expect(client.log.stopLoadings).to.equal(stopLoadings);
        expect(client.log.connectionOks).to.equal(connectionOks);
      });

      it('does not start a reconnect when a delayed copy of a confirmed payload fails', () => {
        const { client, held } = reconnectWhileFirstRequestIsHeld();

        held.onFail({ status: 0 } as XMLHttpRequest, null);
        held.onFail({ status: 0 } as XMLHttpRequest, new Error('network'));

        expect(client.log.connectionFailures).to.equal(0);
      });

      it('leaves a newer request active until its own reply arrives', () => {
        const { client, held } = reconnectWhileFirstRequestIsHeld();
        client.act(); // client id 2, in flight
        const tracker = client.registry.getRequestResponseTracker();
        const stopLoadings = client.log.stopLoadings;

        client.reply(held, SYNC_ERROR);
        expect(tracker.hasActiveRequest()).to.be.true;
        expect(client.log.stopLoadings).to.equal(stopLoadings);

        client.reply(client.xhrs[3], { syncId: 2, clientId: 3 });
        expect(tracker.hasActiveRequest()).to.be.false;
        expect(client.messages.at(-1)!.outcome).to.equal('applied');
        expect(client.registry.getMessageSender().hasQueuedMessages()).to.be.false;
        expect(client.registry.getUILifecycle().getState()).to.equal(UIState.RUNNING);
      });

      for (const ending of ['reply', 'failure']) {
        it(`leaves the request active when the held copy ends with a ${ending} while the reply to the resent copy is applied`, () => {
          const original = Object.getOwnPropertyDescriptor(document, 'startViewTransition');
          let pendingUpdate: (() => void) | null = null;
          // Like the real API, runs the update only once the snapshot is taken.
          Object.defineProperty(document, 'startViewTransition', {
            configurable: true,
            writable: true,
            value: (update: () => void) => {
              pendingUpdate = update;
              const done = Promise.resolve();
              return { ready: done, updateCallbackDone: done, finished: done };
            }
          });
          try {
            const client = makeClient();
            client.act(); // client id 0, held in the network
            const held = client.xhrs[0];
            client.registry.getMessageSender().resendQueuedMessages(1);
            // The reply confirms the payload, then waits for the view transition.
            client.reply(client.xhrs[1], { syncId: 0, clientId: 1, meta: { viewTransition: true } });
            const tracker = client.registry.getRequestResponseTracker();
            expect(tracker.hasActiveRequest()).to.be.true;

            if (ending === 'reply') {
              client.reply(held, SYNC_ERROR);
            } else {
              held.onFail({ status: 0 } as XMLHttpRequest, null);
            }
            expect(tracker.hasActiveRequest()).to.be.true;
            expect(client.log.connectionFailures).to.equal(0);

            pendingUpdate!();
            expect(tracker.hasActiveRequest()).to.be.false;
            expect(client.registry.getUILifecycle().getState()).to.equal(UIState.RUNNING);
          } finally {
            if (original) {
              Object.defineProperty(document, 'startViewTransition', original);
            } else {
              delete (document as { startViewTransition?: unknown }).startViewTransition;
            }
          }
        });
      }

      it('applies the reply of a payload a resync dropped in flight, ending its request and cancelling the resync', () => {
        const client = makeClient();
        client.act(); // client id 0, in flight
        // As after giving up on an out-of-order message: the resync drops the
        // payload and waits for its request to end.
        client.registry.getMessageSender().resynchronize();
        expect(client.xhrs).to.have.length(1);

        client.reply(client.xhrs[0], { syncId: 0, clientId: 1 });

        expect(client.messages.at(-1)!.outcome).to.equal('applied');
        expect(client.registry.getRequestResponseTracker().hasActiveRequest()).to.be.false;
        // As before this check existed: an applied message ends a pending resync.
        const sender = client.registry.getMessageSender();
        expect(sender.getResynchronizationState()).to.equal(ResynchronizationState.NOT_ACTIVE);
        expect(client.xhrs).to.have.length(1);
      });

      it('reports the failure of a payload a resync dropped in flight', () => {
        const client = makeClient();
        client.act(); // client id 0, in flight
        client.registry.getMessageSender().resynchronize();

        client.xhrs[0].onFail({ status: 0 } as XMLHttpRequest, null);

        expect(client.log.connectionFailures).to.equal(1);
      });

      it('applies the reply to a payload a pushed message confirmed first', () => {
        const client = makeClient();
        client.act(); // client id 0, in flight
        // Pushed by the server while it handled the payload, so it arrives first.
        client.registry.getMessageHandler().handleMessage({ syncId: 0, clientId: 1, meta: { async: true } });
        const sender = client.registry.getMessageSender();
        expect(sender.hasQueuedMessages()).to.be.false;

        client.reply(client.xhrs[0], { syncId: 1, clientId: 1 });

        expect(client.messages.at(-1)!.outcome).to.equal('applied');
        expect(client.registry.getRequestResponseTracker().hasActiveRequest()).to.be.false;
        expect(sender.getResynchronizationState()).to.equal(ResynchronizationState.NOT_ACTIVE);
        expect(client.xhrs).to.have.length(1);
      });

      it('still stops the UI on an application error replying to a pending payload', () => {
        const client = makeClient();
        client.act(); // client id 0

        client.reply(client.xhrs[0], SYNC_ERROR);

        expect(client.log.unrecoverableErrors).to.equal(1);
        expect(client.registry.getUILifecycle().getState()).to.equal(UIState.TERMINATED);
      });
    });

    it('refuses to send a payload holding a dom node reference', () => {
      const registry = makeRegistry();
      const fake = fakeXhr({ status: 200 });
      expect(() =>
        withFakeXhr(fake, () => new XhrConnection(registry).send({ rpc: [document.createElement('div')] }))
      ).to.throw(/dom node reference/);
      expect(fake.state.sent).to.equal(0);
    });
  });
});
