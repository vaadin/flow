import { wiredRegistryBase } from '../flow/stateTreeTestRegistry';
import { testRegistry } from '../testRegistry';
import type {
  ResourceLoadEvent,
  ResourceLoadListener
} from '../../../../../main/frontend/internal/client/ResourceRegistry';
import { expect } from '@open-wc/testing';
import sinon from 'sinon';
import { Console } from '../../../../../main/frontend/internal/client/Console';
import {
  MessageHandler,
  parseJson,
  resolveWhatRuns
} from '../../../../../main/frontend/internal/client/communication/MessageHandler';
import { ConstantPool } from '../../../../../main/frontend/internal/client/flow/ConstantPool';
import {
  MessageSender,
  ResynchronizationState
} from '../../../../../main/frontend/internal/client/communication/MessageSender';
import { RequestResponseTracker } from '../../../../../main/frontend/internal/client/communication/RequestResponseTracker';
import { ServerRpcQueue } from '../../../../../main/frontend/internal/client/communication/ServerRpcQueue';
import { getScheduler } from '../../../../../main/frontend/internal/client/TrackingScheduler';
import { DependencyLoader } from '../../../../../main/frontend/internal/client/DependencyLoader';
import { ResourceLoader } from '../../../../../main/frontend/internal/client/ResourceLoader';
import { runWhenEagerDependenciesLoaded } from '../../../../../main/frontend/internal/client/EagerDependencyTracker';
import { StateNode } from '../../../../../main/frontend/internal/client/flow/StateNode';
import { StateTree } from '../../../../../main/frontend/internal/client/flow/StateTree';
import {
  type StateChangeHandler,
  UILifecycle,
  UIState
} from '../../../../../main/frontend/internal/client/UILifecycle';
import { Reactive } from '../../../../../main/frontend/internal/client/flow/reactive/Reactive';
import { NodeFeatures } from '../../../../../main/frontend/internal/flow/internal/nodefeature/NodeFeatures';
import { ClientEvents } from '../../../../../main/frontend/internal/client/ClientEvents';
import { VaadinRequest } from '../../../../../main/frontend/internal/client/communication/VaadinRequest';
import type { VaadinServerMessage } from '../../../../../main/frontend/internal/client/communication/VaadinServerMessage';

function makeRegistry(maxMessageSuspendTimeout = 10000) {
  const log = {
    constants: [] as unknown[],
    executed: [] as unknown[],
    endRequests: 0,
    stopLoadings: 0,
    states: [] as string[],
    clearedResources: [] as string[],
    resynchronized: false,
    sessionExpiredHandled: false,
    unrecoverableErrorHandled: false
  };
  // A response normally arrives while the request that triggered it is still
  // active, so the tracker starts out with one; ending it clears the flag, as
  // the real tracker does.
  let activeRequest = true;
  // The request the sender knows a reply to answer.
  const request = new VaadinRequest();
  const clientEvents = new ClientEvents();
  const registry = testRegistry({
    MessageSender: {
      getResynchronizationState: () => 'NOT_ACTIVE',
      clearResynchronizationState: () => {},
      setClientToServerMessageId: () => {},
      requestResynchronize: () => true,
      resynchronize: () => {
        log.resynchronized = true;
      },
      getRequest: () => request,
      findRequest: (nextClientId: number | undefined) => (nextClientId === 1 ? request : undefined)
    },
    ClientEvents: clientEvents,
    StateTree: { prepareForResync: () => {} },
    RequestResponseTracker: {
      endRequest: () => {
        // The real tracker throws when there is nothing to end.
        if (!activeRequest) {
          throw new Error('endRequest called when no request is active');
        }
        log.endRequests++;
        activeRequest = false;
      },
      hasActiveRequest: () => activeRequest
    },
    LoadingIndicatorStateHandler: { stopLoading: () => log.stopLoadings++ },
    ConstantPool: { importFromJson: (c: unknown) => log.constants.push(c) },
    ExecuteJavaScriptProcessor: { execute: (c: unknown) => log.executed.push(c) },
    DependencyLoader: { loadDependencies: () => {} },
    SystemErrorHandler: {
      handleSessionExpiredError: () => {
        log.sessionExpiredHandled = true;
      },
      handleUnrecoverableError: () => {
        log.unrecoverableErrorHandled = true;
      }
    },
    ApplicationConfiguration: { getMaxMessageSuspendTimeout: () => maxMessageSuspendTimeout },
    ResourceLoader: { clearLoadedResourceById: (id: string) => log.clearedResources.push(id) }
  }).registerResettable('UILifecycle', () => {
    // Recreated on a reset, as DefaultRegistry does.
    let state: UIState = UIState.INITIALIZING;
    const lifecycleHandlers: StateChangeHandler[] = [];
    return {
      getState: () => state,
      setState: (s: UIState) => {
        state = s;
        log.states.push(s);
        if (s === UIState.TERMINATED) {
          const terminated = new UILifecycle();
          terminated.setState(UIState.RUNNING);
          terminated.setState(UIState.TERMINATED);
          lifecycleHandlers.forEach((handler) => handler({ getUiLifecycle: () => terminated }));
        }
      },
      addHandler: (handler: StateChangeHandler) => {
        lifecycleHandlers.push(handler);
        return {
          remove: () => lifecycleHandlers.splice(lifecycleHandlers.indexOf(handler), 1)
        };
      }
    };
  });
  return {
    log,
    request,
    clientEvents,
    getState: () => registry.getUILifecycle().getState(),
    startRequest: () => {
      activeRequest = true;
    },
    registry
  };
}

// handleJSON is protected, and the Gwt test reaches it through Java package
// access; a subclass is the TypeScript equivalent, with no widening in the port.
class TestMessageHandler extends MessageHandler {
  callHandleJSON(json: Record<string, unknown>): void {
    this.handleJSON(json);
  }
}

// The dependency-ordering cases assert that a dependency finishes loading before
// tree changes are applied, so they need the real DependencyLoader and StateTree
// wired into one registry the way the Java suite assembles its Registry. Both
// record into a shared list — the Java suite subclasses ResourceLoader and
// StateTree for exactly that — so the order can be compared.
function makeWiredRegistry() {
  const order: string[] = [];
  const scriptUrls: string[] = [];

  const uiLifecycle = new UILifecycle();
  uiLifecycle.setState(UIState.RUNNING);
  const registry = wiredRegistryBase(uiLifecycle);
  registry.register('ServerConnector', {
    sendEventMessage: () => {},
    sendNodeSyncMessage: () => {},
    sendTemplateEventMessage: () => {},
    sendExistingElementAttachToServer: () => {},
    sendExistingElementWithIdAttachToServer: () => {},
    sendReturnChannelMessage: () => {}
  });

  // Records when changes reach the tree, as the Java suite's TestStateTree does.
  class RecordingStateTree extends StateTree {
    override setUpdateInProgress(updateInProgress: boolean): void {
      if (updateInProgress) {
        order.push('StateTree');
      }
      super.setUpdateInProgress(updateInProgress);
    }
  }
  const tree = new RecordingStateTree(registry);
  registry.register('StateTree', tree);

  // Records the load, as the Java suite's TestResourceLoader does, and completes
  // it on a later task: a real load is asynchronous, and only then does the
  // eager-dependency gate — the thing these cases assert — decide the order.
  // loadDynamicImport runs the expression, which is what the real loader does
  // and what the dynamic-import case asserts on.
  // Only the loader identity is read from the event, and nothing under test reads
  // it, so it stands in for the one a real load would carry.
  const event = { getResourceLoader: () => null, getResourceData: () => '' } as unknown as ResourceLoadEvent;
  // The Java fake records the load when it is requested; recording it when it
  // completes is what makes "handled before applying changes" checkable, since a
  // real load finishes on a later task.
  const complete = (listener: ResourceLoadListener | null) => {
    setTimeout(() => {
      order.push('ResourceLoader');
      listener?.onLoad(event);
    }, 0);
  };
  const recordScript = (url: string, listener: ResourceLoadListener | null) => {
    scriptUrls.push(url);
    complete(listener);
  };
  registry
    .register('ResourceLoader', {
      loadJsModule: recordScript,
      loadScript: recordScript,
      loadDynamicImport: (expression: string, listener: ResourceLoadListener) => {
        setTimeout(() => {
          new Function(expression)();
          order.push('ResourceLoader');
          listener.onLoad(event);
        }, 0);
      },
      clearLoadedResourceById: () => {}
    })
    .register('URIResolver', { resolveVaadinUri: (uri: string) => uri })
    .register('RequestResponseTracker', {
      // The Java suite's TestRequestResponseTracker makes endRequest a no-op.
      endRequest: () => {},
      hasActiveRequest: () => true
    })
    .register('LoadingIndicatorStateHandler', { stopLoading: () => {} })
    .register('MessageSender', {
      getResynchronizationState: () => 'NOT_ACTIVE',
      clearResynchronizationState: () => {},
      setClientToServerMessageId: () => {},
      requestResynchronize: () => true,
      resynchronize: () => {}
    })
    .register('ExecuteJavaScriptProcessor', { execute: () => {} })
    .register('SystemErrorHandler', { handleSessionExpiredError: () => {}, handleUnrecoverableError: () => {} });
  registry.register('DependencyLoader', new DependencyLoader(registry));

  const messageHandler = new TestMessageHandler(registry);
  return { order, scriptUrls, tree, messageHandler };
}

// Recovering from a lost message is an interplay of the handler, the sender and
// the request tracker, so the cases for it need the real ones, connected to a
// bidirectional push connection that records what reaches the wire.
function makeBidirectionalPushClient(maxMessageSuspendTimeout: number) {
  const sent: Array<Record<string, unknown>> = [];
  const uiLifecycle = new UILifecycle();
  uiLifecycle.setState(UIState.RUNNING);
  const registry = testRegistry({
    UILifecycle: uiLifecycle,
    ClientEvents: new ClientEvents(),
    StateTree: { prepareForResync: () => {} },
    DependencyLoader: { loadDependencies: () => {} },
    LoadingIndicatorStateHandler: { startLoading: () => {}, stopLoading: () => {} },
    XhrConnection: { clearWebkitMaybeIgnoringRequests: () => {} },
    ApplicationConfiguration: { getMaxMessageSuspendTimeout: () => maxMessageSuspendTimeout }
  });
  const sender = new MessageSender(registry, () => ({
    isActive: () => true,
    isBidirectional: () => true,
    push: (payload) => {
      const { clientId, rpc, resynchronize = false } = payload;
      sent.push({ clientId, rpc, resynchronize });
    },
    disconnect: () => {},
    getTransportType: () => 'websocket'
  }));
  const tracker = new RequestResponseTracker(registry);
  const handler = new MessageHandler(registry);
  registry
    .register('MessageSender', sender)
    .register('RequestResponseTracker', tracker)
    .register('MessageHandler', handler)
    .register('ServerRpcQueue', new ServerRpcQueue(registry));
  sender.setPushEnabled(true);
  return { sent, sender, tracker, handler };
}

// The handler defers dependency loading, change processing and the after-update
// callbacks; these await them.
const afterDeferred = (): Promise<void> =>
  new Promise((resolve) => {
    setTimeout(resolve, 50);
  });

describe('MessageHandler', () => {
  it('parseJson parses JSON text, and reports unparseable or missing text as null', () => {
    // Beyond the Java suite: GwtMessageHandlerTest exercises parseJson only through handleJSON, so its null paths have no Java case.
    expect(parseJson('{"a":1,"b":"x"}')).to.eql({ a: 1, b: 'x' });
    expect(parseJson('not json')).to.equal(null);
    expect(parseJson(null)).to.equal(null);
  });

  describe('class', () => {
    // The handler defers message processing through the eager-dependency
    // tracker, but the fake dependency loader starts no load, so the counter
    // stays at zero and the deferred work runs straight away.

    it('starts in an undefined sync-id state with default csrf and no push id', () => {
      // Beyond the Java suite: No Java case asserts the initial state.
      const handler = new MessageHandler(makeRegistry().registry);
      expect(handler.getLastSeenServerSyncId()).to.equal(-1);
      expect(handler.getCsrfToken()).to.equal('init');
      expect(handler.getPushId()).to.equal(null);
      expect(handler.isInitialUidlHandled()).to.be.false;
    });

    it('starts the UI and applies an in-order message (constants, csrf, sync id, end request)', () => {
      // Beyond the Java suite: No Java case walks a full in-order message.
      const registry = makeRegistry();
      const handler = new MessageHandler(registry.registry);
      handler.handleMessage({
        syncId: 0,
        'Vaadin-Security-Key': 'tok',
        constants: { c: 1 }
      });

      expect(registry.log.states).to.deep.equal(['RUNNING']);
      expect(registry.log.constants).to.deep.equal([{ c: 1 }]);
      expect(handler.getCsrfToken()).to.equal('tok');
      expect(handler.getLastSeenServerSyncId()).to.equal(0);
      expect(handler.isInitialUidlHandled()).to.be.true;
      expect(registry.log.endRequests).to.equal(1);
      expect(registry.log.stopLoadings).to.equal(1);
    });

    it('queues an out-of-order message without applying it', () => {
      // Beyond the Java suite: The Gwt suite covers the forced resync, not the queueing itself.
      const registry = makeRegistry();
      const handler = new MessageHandler(registry.registry);
      handler.handleMessage({ syncId: 0, constants: { first: 1 } });
      expect(handler.getLastSeenServerSyncId()).to.equal(0);

      // syncId 5 while expecting 1 -> queued, not applied.
      handler.handleMessage({ syncId: 5, constants: { skipped: 1 } });
      // The constants of a message go into the pool as it arrives, since what
      // an invocation of it runs is read out of there, but nothing of the
      // message itself is applied
      expect(registry.log.constants).to.deep.equal([{ first: 1 }, { skipped: 1 }]);
      expect(handler.getLastSeenServerSyncId()).to.equal(0);
    });

    it('ignores an already-seen (stale) message but still ends the request', () => {
      // Beyond the Java suite: No Java case covers a stale re-send.
      const registry = makeRegistry();
      const handler = new MessageHandler(registry.registry);
      handler.handleMessage({ syncId: 0 });
      registry.startRequest();
      handler.handleMessage({ syncId: 1 });
      const endRequestsBefore = registry.log.endRequests;

      // syncId 0 again: already seen -> ignored, but the request it responds to
      // is ended.
      registry.startRequest();
      handler.handleMessage({ syncId: 0, constants: { stale: 1 } });
      // Nothing of the message is applied; its constants are in the pool the
      // way those of any message that arrives are
      expect(registry.log.constants).to.deep.equal([{ stale: 1 }]);
      expect(registry.log.endRequests).to.equal(endRequestsBefore + 1);
    });

    it('ends the request of a response ignored because the application has stopped', () => {
      const registry = makeRegistry();
      const handler = new MessageHandler(registry.registry);
      handler.handleMessage({ syncId: 0 });
      registry.registry.getUILifecycle().setState(UIState.TERMINATED);

      // A push message arriving after the stop answers no request.
      registry.startRequest();
      handler.handleMessage({ syncId: 1, meta: { async: true } });
      expect(registry.log.endRequests).to.equal(1);

      // A reply to a request sent before the stop ends that request.
      handler.handleMessage({ syncId: 2 });
      expect(registry.log.endRequests).to.equal(2);
      expect(registry.log.stopLoadings).to.equal(2);
    });

    it('ignores a duplicate response arriving with no active request instead of throwing', () => {
      // Beyond the Java suite: No Java case covers a re-sent response.
      const registry = makeRegistry();
      const handler = new MessageHandler(registry.registry);
      handler.handleMessage({ syncId: 0 });
      expect(registry.log.endRequests).to.equal(1);

      // The same response once more, with the request already ended by the
      // first copy: ignored without ending a request that is not active.
      handler.handleMessage({ syncId: 0 });
      expect(registry.log.endRequests).to.equal(1);
      // The loading indicator is still stopped for the duplicate.
      expect(registry.log.stopLoadings).to.equal(2);
    });

    describe('server messages', () => {
      // Announces a message through the handler, and records the events it and
      // the request dispatch with the state each event comes with.
      function announce(registry: ReturnType<typeof makeRegistry>, handler: MessageHandler) {
        const events: string[] = [];
        let announced: VaadinServerMessage | undefined;
        registry.clientEvents.addEventListener('vaadin-server-message', ({ detail }) => {
          announced = detail;
        });
        const message = handler.announceMessage();
        expect(announced).to.equal(message);
        message.addEventListener('parsed', () => events.push(`message parsed ${message.request === registry.request}`));
        message.addEventListener('start', () => events.push('message start'));
        message.addEventListener('end', () => events.push(`message end ${message.outcome}`));
        registry.request.addEventListener('response', () => events.push('request response'));
        registry.request.addEventListener('end', () => events.push(`request end ${registry.request.outcome}`));
        return { message, events };
      }

      it('identifies a reply, then starts and applies it', () => {
        const registry = makeRegistry();
        const handler = new MessageHandler(registry.registry);
        const { message, events } = announce(registry, handler);

        handler.handleMessage({ syncId: 0, clientId: 1 }, message, { rpc: [] });
        expect(events).to.deep.equal([
          'message parsed true',
          'request response',
          'request end acknowledged',
          'message start',
          'message end applied'
        ]);
      });

      it('identifies a reply over push by the client id it carries', () => {
        const registry = makeRegistry();
        const handler = new MessageHandler(registry.registry);
        const { message, events } = announce(registry, handler);

        handler.handleMessage({ syncId: 0, clientId: 1 }, message);
        expect(message.request).to.equal(registry.request);
        expect(events).to.include('request response');
      });

      it('leaves a message the server pushed on its own without a request', () => {
        const registry = makeRegistry();
        const handler = new MessageHandler(registry.registry);
        const { message, events } = announce(registry, handler);

        // The client id would match the request, but the message is no reply.
        handler.handleMessage({ syncId: 0, clientId: 1, meta: { async: true } }, message);
        expect(message.request).to.be.undefined;
        expect(events).to.deep.equal(['message parsed false', 'message start', 'message end applied']);
      });

      [
        { refusal: 'the session expired', meta: { sessionExpired: true } },
        // What the server replies with when it refuses the request, e.g. for a
        // bad security key or a message id out of sync, or fails to process it.
        { refusal: 'an application error', meta: { appError: { caption: null, message: null } } }
      ].forEach(({ refusal, meta }) => {
        it(`settles a request as rejected by a reply with ${refusal}`, () => {
          const registry = makeRegistry();
          const handler = new MessageHandler(registry.registry);
          const { message } = announce(registry, handler);

          handler.handleMessage({ syncId: 0, meta }, message, { rpc: [] });
          expect(registry.request.outcome).to.equal('rejected');
        });
      });

      it('ends the messages it drops as discarded, once', () => {
        const registry = makeRegistry();
        const handler = new MessageHandler(registry.registry);
        handler.handleMessage({ syncId: 0 });
        handler.handleMessage({ syncId: 1 });

        // A message repeating one already handled.
        const stale = announce(registry, handler);
        handler.handleMessage({ syncId: 0, meta: { async: true } }, stale.message);
        expect(stale.events).to.deep.equal(['message parsed false', 'message end discarded']);

        // A message waiting for an earlier one when a resynchronization
        // overtakes it.
        const overtaken = announce(registry, handler);
        handler.handleMessage({ syncId: 4, meta: { async: true } }, overtaken.message);
        handler.handleMessage({ syncId: 6, resynchronize: true });
        expect(overtaken.events).to.deep.equal(['message parsed false', 'message end discarded']);

        // A message waiting for an earlier one when the application stops.
        const waiting = announce(registry, handler);
        handler.handleMessage({ syncId: 9, meta: { async: true } }, waiting.message);
        registry.registry.getUILifecycle().setState(UIState.TERMINATED);
        expect(waiting.events).to.deep.equal(['message parsed false', 'message end discarded']);

        // A message arriving after the application stopped.
        const late = announce(registry, handler);
        handler.handleMessage({ syncId: 2, meta: { async: true } }, late.message);
        expect(late.events).to.deep.equal(['message parsed false', 'message end discarded']);
      });

      it('ends a redirecting message as applied', () => {
        const registry = makeRegistry();
        const handler = new MessageHandler(registry.registry);
        const { message, events } = announce(registry, handler);
        const href = window.location.href;
        try {
          // Only the fragment changes, so the page stays.
          handler.handleMessage({ syncId: 0, meta: { async: true }, redirect: { url: '#redirected' } }, message);
          expect(window.location.hash).to.equal('#redirected');
          expect(events).to.deep.equal(['message parsed false', 'message start', 'message end applied']);
        } finally {
          window.history.replaceState(null, '', href);
        }
      });

      it('ends the waiting messages as discarded when the UI lifecycle that replaced the first one stops', () => {
        const registry = makeRegistry();
        const handler = new MessageHandler(registry.registry);
        handler.handleMessage({ syncId: 0 });

        // E.g. an exported web component resynchronizing its session.
        registry.registry.reset();
        registry.registry.getUILifecycle().setState(UIState.RUNNING);
        const waiting = announce(registry, handler);
        handler.handleMessage({ syncId: 2, meta: { async: true } }, waiting.message);
        registry.registry.getUILifecycle().setState(UIState.TERMINATED);
        expect(waiting.events).to.deep.equal(['message parsed false', 'message end discarded']);
      });

      it('ends a message waiting for one that never arrives as discarded', async () => {
        // The configuration allows 200 ms of message suspension.
        const registry = makeRegistry(200);
        const handler = new MessageHandler(registry.registry);
        handler.handleMessage({ syncId: 1 });
        const waiting = announce(registry, handler);
        handler.handleMessage({ syncId: 3, meta: { async: true } }, waiting.message);
        expect(waiting.events).to.deep.equal(['message parsed false']);

        await new Promise((resolve) => {
          setTimeout(resolve, 300);
        });
        expect(waiting.events).to.deep.equal(['message parsed false', 'message end discarded']);
      });

      it('ends a message whose handling throws as failed', () => {
        const registry = makeRegistry();
        const handler = new MessageHandler(registry.registry);
        // The tree has no node for the change to apply to.
        const applying = announce(registry, handler);
        expect(() =>
          handler.handleMessage(
            { syncId: 0, meta: { async: true }, changes: [{ node: 1, type: 'attach' }] },
            applying.message
          )
        ).to.throw();
        expect(applying.events).to.deep.equal(['message parsed false', 'message start', 'message end failed']);

        // Throwing before handling starts ends the message too.
        const error = new Error('cannot import');
        registry.registry.getConstantPool().importFromJson = () => {
          throw error;
        };
        const importing = announce(registry, handler);
        expect(() =>
          handler.handleMessage({ syncId: 1, meta: { async: true }, constants: {} }, importing.message)
        ).to.throw(error);
        expect(importing.events).to.deep.equal(['message parsed false', 'message end failed']);
      });

      it('ends the request and handles the next message after applying a message throws', () => {
        const registry = makeRegistry();
        const handler = new MessageHandler(registry.registry);
        // The tree has no node for the change to apply to.
        expect(() => handler.handleMessage({ syncId: 0, changes: [{ node: 1, type: 'attach' }] })).to.throw();
        expect(handler.isInitialUidlHandled()).to.be.true;
        expect(registry.log.endRequests).to.equal(1);

        registry.startRequest();
        handler.handleMessage({ syncId: 1, 'Vaadin-Security-Key': 'next' });
        expect(handler.getCsrfToken()).to.equal('next');
        expect(registry.log.endRequests).to.equal(2);
      });
    });

    it('runs a one-shot session-expired handler when set', () => {
      // Beyond the Java suite: No Java case covers setNextResponseSessionExpiredHandler.
      const registry = makeRegistry();
      const handler = new MessageHandler(registry.registry);
      let expiredHandled = 0;
      handler.setNextResponseSessionExpiredHandler(() => expiredHandled++);
      handler.handleMessage({ syncId: 0, meta: { sessionExpired: true } });
      expect(expiredHandled).to.equal(1);
    });

    // The session-expired handler runs after a delay, so these await it.
    const afterSessionExpiredDelay = async (): Promise<void> =>
      new Promise((resolve) => {
        setTimeout(resolve, 300);
      });

    it('handles a module dependency before applying changes to the tree', async () => {
      // Ported from testMessageProcessing_moduleDependencyIsHandledBeforeApplyingChangesToTree.
      const wired = makeWiredRegistry();
      // An empty changes list still starts change processing, which must happen
      // after the dependency has loaded.
      wired.messageHandler.callHandleJSON({
        syncId: 0,
        changes: [],
        EAGER: [{ type: 'JS_MODULE', url: 'foo' }]
      });
      await afterDeferred();

      expect(wired.scriptUrls).to.contain('foo');
      expect(wired.order.length).to.be.at.least(2);
      expect(wired.order[0]).to.equal('ResourceLoader');
      expect(wired.order[1]).to.equal('StateTree');
    });

    it('handles a dynamic dependency before applying changes to the tree', async () => {
      // Ported from testMessageProcessing_dynamicDependencyIsHandledBeforeApplyingChangesToTree.
      const wired = makeWiredRegistry();
      (window as { testEvents?: string[] }).testEvents = [];
      wired.messageHandler.callHandleJSON({
        syncId: 0,
        changes: [],
        LAZY: [{ type: 'DYNAMIC_IMPORT', url: "window.testEvents.push('test-dependency');" }]
      });
      await afterDeferred();

      // The dependency's own script ran, and it did so before the changes
      // reached the tree — the Java case asserts the same two events in order.
      const events = (window as { testEvents?: string[] }).testEvents!;
      expect(events[0]).to.equal('test-dependency');
      expect(wired.order).to.deep.equal(['ResourceLoader', 'StateTree']);
      delete (window as { testEvents?: string[] }).testEvents;
    });

    it('requests a resync when an out-of-order message is not resolved in time', async () => {
      // Ported from testForceHandleMessage_resyncIsRequested. The configuration
      // allows 200 ms of message suspension.
      const registry = makeRegistry(200);
      const handler = new MessageHandler(registry.registry);

      handler.handleMessage({ syncId: 1 });
      handler.handleMessage({ syncId: 3 });

      expect(registry.log.resynchronized).to.be.false;
      await new Promise((resolve) => {
        setTimeout(resolve, 300);
      });
      expect(registry.log.resynchronized).to.be.true;
    });

    describe('message lost while a message sent over bidirectional push is pending', () => {
      const SUSPEND_TIMEOUT = 5000;
      const async = { async: true };
      const click = { clientId: 0, rpc: ['click'], resynchronize: false };
      const resync = { clientId: 1, rpc: [], resynchronize: true };

      let clock: sinon.SinonFakeTimers;
      let client: ReturnType<typeof makeBidirectionalPushClient>;

      beforeEach(() => {
        clock = sinon.useFakeTimers();
        client = makeBidirectionalPushClient(SUSPEND_TIMEOUT);
        client.handler.handleMessage({ syncId: 0, clientId: 0, meta: async });
        // The message with sync id 1 is the one that never arrives.
      });

      afterEach(() => {
        clock.restore();
      });

      it('resynchronizes instead of re-sending a message the server has processed', () => {
        client.sender.send({ rpc: ['click'] });
        client.handler.handleMessage({ syncId: 2, clientId: 1 });
        clock.tick(SUSPEND_TIMEOUT);
        expect(client.sent).to.deep.equal([click, resync]);

        client.handler.handleMessage({ syncId: 3, clientId: 2, resynchronize: true });
        clock.tick(SUSPEND_TIMEOUT);
        expect(client.handler.getLastSeenServerSyncId()).to.equal(3);
        expect(client.tracker.hasActiveRequest()).to.be.false;
        expect(client.sent).to.deep.equal([click, resync]);
      });

      it('re-sends a message the server has not received before resynchronizing', () => {
        client.sender.send({ rpc: ['click'] });
        client.handler.handleMessage({ syncId: 2, clientId: 0, meta: async });
        clock.tick(SUSPEND_TIMEOUT);
        expect(client.sent).to.deep.equal([click, click]);

        client.handler.handleMessage({ syncId: 3, clientId: 1 });
        clock.tick(SUSPEND_TIMEOUT);
        expect(client.sent).to.deep.equal([click, click, resync]);
      });

      it('resynchronizes when the response is lost too and only a later push confirms the message', () => {
        client.handler.handleMessage({ syncId: 2, clientId: 0, meta: async });
        client.sender.send({ rpc: ['click'] });
        // The response, with sync id 3, never arrives either.
        client.handler.handleMessage({ syncId: 4, clientId: 1, meta: async });
        clock.tick(SUSPEND_TIMEOUT);
        expect(client.sent).to.deep.equal([click, resync]);
      });
    });

    it('shows no session-expired message when the UI is already terminated', async () => {
      // Ported from testHandleJSON_uiTerminated_sessionExpiredMessageNotShown.
      const registry = makeRegistry();
      const handler = new TestMessageHandler(registry.registry);
      // The UI has been terminated, for instance by the redirect JS that
      // Page::setLocation causes.
      registry.registry.getUILifecycle().setState(UIState.RUNNING);
      registry.registry.getUILifecycle().setState(UIState.TERMINATED);

      handler.callHandleJSON({ meta: { sessionExpired: true } });
      await afterSessionExpiredDelay();

      expect(registry.log.sessionExpiredHandled).to.be.false;
      expect(registry.log.unrecoverableErrorHandled).to.be.false;
      expect(registry.getState()).to.equal('TERMINATED');
    });

    it('shows no unrecoverable-error message when the UI is already terminated', async () => {
      // Ported from testHandleJSON_uiTerminated_unrecoverableErrorMessageNotShown.
      const registry = makeRegistry();
      const handler = new TestMessageHandler(registry.registry);
      registry.registry.getUILifecycle().setState(UIState.RUNNING);
      registry.registry.getUILifecycle().setState(UIState.TERMINATED);

      handler.callHandleJSON({ meta: { appError: true } });
      await afterSessionExpiredDelay();

      expect(registry.log.sessionExpiredHandled).to.be.false;
      expect(registry.log.unrecoverableErrorHandled).to.be.false;
      expect(registry.getState()).to.equal('TERMINATED');
    });

    it('shows the session-expired message and terminates a running UI', async () => {
      // Ported from testHandleJSON_sessionExpiredAndUIRunning_sessionExpiredMessageShown.
      const registry = makeRegistry();
      const handler = new TestMessageHandler(registry.registry);
      registry.registry.getUILifecycle().setState(UIState.RUNNING);

      handler.callHandleJSON({ meta: { sessionExpired: true } });
      await afterSessionExpiredDelay();

      expect(registry.log.sessionExpiredHandled).to.be.true;
      expect(registry.log.unrecoverableErrorHandled).to.be.false;
      expect(registry.getState()).to.equal('TERMINATED');
    });

    it('shows the unrecoverable-error message and terminates a running UI', async () => {
      // Ported from testHandleJSON_unrecoverableErrorAndUIRunning_unrecoverableErrorMessageShown.
      const registry = makeRegistry();
      const handler = new TestMessageHandler(registry.registry);
      registry.registry.getUILifecycle().setState(UIState.RUNNING);

      handler.callHandleJSON({ meta: { appError: { caption: 'error', message: 'oops' } } });
      await afterSessionExpiredDelay();

      expect(registry.log.unrecoverableErrorHandled).to.be.true;
      expect(registry.log.sessionExpiredHandled).to.be.false;
      expect(registry.getState()).to.equal('TERMINATED');
    });

    it('calls afterServerUpdate on the DOM node of an updated state node', async () => {
      // Beyond the Java suite: GwtMessageHandlerTest asserts the ordering of
      // dependency loading and tree updates, not the after-update callback.
      const wired = makeWiredRegistry();
      const node = new StateNode(2, wired.tree);
      wired.tree.registerNode(node);
      const element = document.createElement('div');
      let called = 0;
      (element as unknown as { afterServerUpdate: () => void }).afterServerUpdate = () => {
        called += 1;
      };
      node.setDomNode(element);

      wired.messageHandler.callHandleJSON({
        syncId: 0,
        changes: [{ node: 2, type: 'put', feat: NodeFeatures.ELEMENT_PROPERTIES, key: 'foo', value: 'bar' }]
      });
      await afterDeferred();

      expect(called).to.equal(1);
    });

    describe('view transition', () => {
      const original = Object.getOwnPropertyDescriptor(document, 'startViewTransition');
      let flushes: number;
      let pendingUpdate: (() => void) | null;

      beforeEach(() => {
        flushes = 0;
        pendingUpdate = null;
      });

      afterEach(() => {
        Reactive.reset();
        if (original) {
          Object.defineProperty(document, 'startViewTransition', original);
        } else {
          delete (document as { startViewTransition?: unknown }).startViewTransition;
        }
      });

      // Like the real API, the stub returns before running the update callback;
      // the test runs it through pendingUpdate once the snapshot would be taken.
      // An error thrown by the callback rejects updateCallbackDone and finished
      // instead of propagating. The returned transition is one the browser
      // skips, so its ready promise rejects.
      function stubStartViewTransition(supported: boolean): void {
        const value = supported
          ? (callback: () => void) => {
              let settle!: (error?: unknown) => void;
              const updateCallbackDone = new Promise<void>((resolve, reject) => {
                settle = (error) => (error === undefined ? resolve() : reject(error));
              });
              pendingUpdate = () => {
                try {
                  callback();
                  settle();
                } catch (e) {
                  settle(e);
                }
              };
              return {
                ready: Promise.reject(new DOMException('Transition was skipped', 'AbortError')),
                updateCallbackDone,
                finished: updateCallbackDone.then(() => {})
              };
            }
          : undefined;
        Object.defineProperty(document, 'startViewTransition', { configurable: true, writable: true, value });
      }

      function runPendingUpdate(): void {
        pendingUpdate!();
      }

      function handle(handler: MessageHandler, message: Record<string, unknown>): void {
        Reactive.addFlushListener(() => flushes++);
        handler.handleMessage(message);
      }

      it('applies the changes and ends the request only once the view transition runs its update', () => {
        stubStartViewTransition(true);
        const registry = makeRegistry();
        const handler = new MessageHandler(registry.registry);

        handle(handler, { syncId: 0, meta: { viewTransition: true } });

        expect(pendingUpdate).to.not.equal(null);
        expect(flushes).to.equal(0);
        expect(registry.log.endRequests).to.equal(0);
        expect(registry.log.stopLoadings).to.equal(0);

        pendingUpdate!();

        expect(flushes).to.equal(1);
        expect(registry.log.endRequests).to.equal(1);
        expect(registry.log.stopLoadings).to.equal(1);
      });

      it('applies the tree changes only once the view transition runs its update', async () => {
        stubStartViewTransition(true);
        const wired = makeWiredRegistry();
        const node = new StateNode(2, wired.tree);
        wired.tree.registerNode(node);
        const properties = node.getMap(NodeFeatures.ELEMENT_PROPERTIES);

        wired.messageHandler.callHandleJSON({
          syncId: 0,
          meta: { viewTransition: true },
          changes: [{ node: 2, type: 'put', feat: NodeFeatures.ELEMENT_PROPERTIES, key: 'foo', value: 'bar' }]
        });
        await new Promise((resolve) => setTimeout(resolve, 10));

        // Some tree changes, such as visibility, update the DOM right away, so
        // none may be applied before the browser has taken its snapshot
        expect(properties.hasPropertyValue('foo')).to.be.false;

        runPendingUpdate();

        expect(properties.getProperty('foo').getValue()).to.equal('bar');
      });

      it('holds back the next message until the view transition has applied the changes', () => {
        stubStartViewTransition(true);
        const registry = makeRegistry();
        const handler = new MessageHandler(registry.registry);

        handle(handler, { syncId: 0, meta: { viewTransition: true } });
        // e.g. a push message arriving while the transition is pending
        handle(handler, { syncId: 1, meta: { async: true } });

        expect(handler.getLastSeenServerSyncId()).to.equal(0);
        expect(flushes).to.equal(0);

        pendingUpdate!();

        expect(handler.getLastSeenServerSyncId()).to.equal(1);
      });

      it('keeps the client busy until the view transition of a pushed message has applied the changes', async () => {
        stubStartViewTransition(true);
        const handler = new MessageHandler(makeRegistry().registry);
        await new Promise((resolve) => setTimeout(resolve, 10));
        expect(getScheduler().hasWorkQueued()).to.be.false;

        handle(handler, { syncId: 0, meta: { async: true, viewTransition: true } });
        await new Promise((resolve) => setTimeout(resolve, 10));

        expect(flushes).to.equal(0);
        expect(getScheduler().hasWorkQueued()).to.be.true;

        runPendingUpdate();
        await new Promise((resolve) => setTimeout(resolve, 10));

        expect(flushes).to.equal(1);
        expect(getScheduler().hasWorkQueued()).to.be.false;
      });

      it('does not report a skipped view transition as an unhandled rejection', async () => {
        stubStartViewTransition(true);
        const unhandled: unknown[] = [];
        const listener = (e: PromiseRejectionEvent) => {
          unhandled.push(e.reason);
          e.preventDefault();
        };
        window.addEventListener('unhandledrejection', listener);
        try {
          handle(new MessageHandler(makeRegistry().registry), { syncId: 0, meta: { viewTransition: true } });
          pendingUpdate!();
          await new Promise((resolve) => setTimeout(resolve, 10));
        } finally {
          window.removeEventListener('unhandledrejection', listener);
        }

        expect(unhandled).to.deep.equal([]);
      });

      for (const supported of [true, false]) {
        it(`ends the request once and reports the error when applying the changes throws (view transitions ${supported ? 'supported' : 'unsupported'})`, async () => {
          stubStartViewTransition(supported);
          const registry = makeRegistry();
          const handler = new MessageHandler(registry.registry);
          const reportStacktrace = sinon.stub(Console, 'reportStacktrace');
          const unhandled: unknown[] = [];
          const listener = (e: PromiseRejectionEvent) => {
            unhandled.push(e.reason);
            e.preventDefault();
          };
          window.addEventListener('unhandledrejection', listener);
          try {
            // Reactive keeps a listener that throws, so only throw for the first message
            const error = new Error('boom');
            let thrown = false;
            Reactive.addFlushListener(() => {
              if (!thrown) {
                thrown = true;
                throw error;
              }
            });

            const first = () => handle(handler, { syncId: 0, meta: { viewTransition: true } });
            if (supported) {
              first();
              handle(handler, { syncId: 1, meta: { async: true } });
              runPendingUpdate();
              await new Promise((resolve) => setTimeout(resolve, 10));
              expect(reportStacktrace.calledOnceWithExactly(error)).to.be.true;
              expect(getScheduler().hasWorkQueued()).to.be.false;
            } else {
              expect(first).to.throw('boom');
              handle(handler, { syncId: 1, meta: { async: true } });
            }

            expect(unhandled).to.deep.equal([]);
            expect(registry.log.endRequests).to.equal(1);
            expect(registry.log.stopLoadings).to.equal(1);
            expect(handler.getLastSeenServerSyncId()).to.equal(1);
          } finally {
            window.removeEventListener('unhandledrejection', listener);
            reportStacktrace.restore();
          }
        });
      }

      it('applies the changes without a transition when starting the view transition throws', () => {
        const error = new DOMException('Invalid state', 'InvalidStateError');
        Object.defineProperty(document, 'startViewTransition', {
          configurable: true,
          writable: true,
          value: () => {
            throw error;
          }
        });
        const reportStacktrace = sinon.stub(Console, 'reportStacktrace');
        try {
          const registry = makeRegistry();

          handle(new MessageHandler(registry.registry), { syncId: 0, meta: { viewTransition: true } });

          expect(reportStacktrace.calledOnceWithExactly(error)).to.be.true;
          expect(flushes).to.equal(1);
          expect(registry.log.endRequests).to.equal(1);
          expect(getScheduler().hasWorkQueued()).to.be.false;
        } finally {
          reportStacktrace.restore();
        }
      });

      it('applies the changes only once when handling the started view transition throws', () => {
        let queuedUpdate: (() => void) | null = null;
        Object.defineProperty(document, 'startViewTransition', {
          configurable: true,
          writable: true,
          // e.g. a shim that returns a transition without its promises
          value: (callback: () => void) => {
            queuedUpdate = callback;
            return {};
          }
        });
        const reportStacktrace = sinon.stub(Console, 'reportStacktrace');
        try {
          const registry = makeRegistry();

          handle(new MessageHandler(registry.registry), { syncId: 0, meta: { viewTransition: true } });

          expect(reportStacktrace.calledOnce).to.be.true;
          expect(reportStacktrace.firstCall.args[0]).to.be.instanceOf(TypeError);
          expect(flushes).to.equal(1);

          queuedUpdate!();

          expect(registry.log.endRequests).to.equal(1);
          expect(registry.log.stopLoadings).to.equal(1);
          expect(getScheduler().hasWorkQueued()).to.be.false;
        } finally {
          reportStacktrace.restore();
        }
      });

      it('applies the changes directly when no view transition is requested', () => {
        stubStartViewTransition(true);
        const registry = makeRegistry();

        handle(new MessageHandler(registry.registry), { syncId: 0 });

        expect(pendingUpdate).to.equal(null);
        expect(flushes).to.equal(1);
        expect(registry.log.endRequests).to.equal(1);
      });

      it('applies the changes directly when the browser does not support view transitions', () => {
        stubStartViewTransition(false);
        const registry = makeRegistry();

        handle(new MessageHandler(registry.registry), { syncId: 0, meta: { viewTransition: true } });

        expect(flushes).to.equal(1);
        expect(registry.log.endRequests).to.equal(1);
      });
    });

    describe('beyond the Java suite', () => {
      it('removes the stylesheet elements a message lists, and clears them from the loader', () => {
        const link = document.createElement('link');
        link.setAttribute('data-id', 'dep-x');
        const style = document.createElement('style');
        style.setAttribute('data-id', 'dep-x');
        const keep = document.createElement('style');
        keep.setAttribute('data-id', 'dep-y');
        document.head.append(link, style, keep);

        const registry = makeRegistry();
        new MessageHandler(registry.registry).handleMessage({ syncId: 0, stylesheetRemovals: ['dep-x'] });

        expect(document.querySelector('[data-id="dep-x"]')).to.equal(null);
        expect(document.querySelector('[data-id="dep-y"]')).to.not.equal(null);
        expect(registry.log.clearedResources).to.deep.equal(['dep-x']);
        keep.remove();
      });

      it('removes the stylesheets a message lists before loading the dependencies it carries', async () => {
        // A theme swap removes a sheet and adds the same URL back in one round
        // trip, so one message carries both. The resource loader dedupes by URL,
        // so loading the dependency first drops the add as a duplicate of the
        // sheet the same message is about to remove, leaving the page with
        // neither. Both the real loader and the real DependencyLoader are wired
        // in, as that dedup is the thing under test.
        const url = '/src/test/frontend/stylesheet-swap.css';
        const oldLink = document.createElement('link');
        oldLink.rel = 'stylesheet';
        oldLink.href = url;
        oldLink.setAttribute('data-id', 'dep-old');
        const stylesheetEnd = document.createComment('Stylesheet end');
        document.head.append(oldLink, stylesheetEnd);

        const registry = testRegistry({
          UILifecycle: { getState: () => UIState.RUNNING, addHandler: () => ({ remove: () => {} }) },
          MessageSender: {
            getResynchronizationState: () => 'NOT_ACTIVE',
            clearResynchronizationState: () => {},
            setClientToServerMessageId: () => {}
          },
          RequestResponseTracker: {
            endRequest: () => {},
            hasActiveRequest: () => true
          },
          LoadingIndicatorStateHandler: { stopLoading: () => {} },
          ApplicationConfiguration: { getMaxMessageSuspendTimeout: () => 10000 },
          URIResolver: { resolveVaadinUri: (uri: string) => uri },
          // The assertions below are made before the load settles either way
          SystemErrorHandler: { handleError: () => {} }
        });
        // initFromDom: true, as in the browser, so the sheet already on the page
        // counts as loaded.
        registry.register('ResourceLoader', new ResourceLoader(registry, true));
        registry.register('DependencyLoader', new DependencyLoader(registry));

        new MessageHandler(registry).handleMessage({
          syncId: 0,
          EAGER: [{ type: 'STYLESHEET', url, id: 'dep-new' }],
          stylesheetRemovals: ['dep-old']
        });

        const sheets = Array.from(document.head.querySelectorAll(`link[href$="${url}"]`));
        expect(sheets.map((sheet) => sheet.getAttribute('data-id'))).to.deep.equal(['dep-new']);
        // The eager load settles on a later task, and the gate it counts
        // against is module-wide state that the cases after this one share, so
        // let it unwind before leaving. Removing the link first would cancel the
        // event the load settles on and leave the gate closed for good.
        await new Promise<void>((resolve) => {
          runWhenEagerDependenciesLoaded(() => resolve());
        });
        sheets.forEach((sheet) => sheet.remove());
        stylesheetEnd.remove();
      });

      it('reports finite processing and bootstrap timings after a message', () => {
        const registry = makeRegistry();
        const handler = new MessageHandler(registry.registry);
        handler.handleMessage({ syncId: 0 });

        // [lastProcessingTime, totalProcessingTime, ...serverTimings?, bootstrapTime].
        const profiling = handler.getProfilingData();
        expect(profiling.length).to.be.at.least(3);
        profiling.forEach((value) => expect(value).to.be.finite);
        expect(profiling[0]).to.be.at.least(0);
      });

      it('reads what an invocation runs out of the pool', () => {
        // Which decides whether a forced reload during a resynchronization is
        // seen; the constants of a message go into the pool as it arrives, so
        // the one it carries is there along with the ones before it.
        const pool = new ConstantPool();
        pool.importFromJson({ earlier: 'window.location.reload();' });

        expect(resolveWhatRuns([{}, 'earlier'], pool)).to.equal('window.location.reload();');
        expect(resolveWhatRuns([{}, 'neither'], pool)).to.be.null;
        expect(resolveWhatRuns([], pool)).to.be.null;
      });

      it('takes the constants of a message the server re-sends', () => {
        // The message is ignored as already seen, but its constants are read
        // before that, as they are for any message that arrives. They name
        // what the pool holds, which is what the pool makes of a key it has.
        const registry = makeRegistry();
        const handler = new MessageHandler(registry.registry);
        handler.handleMessage({ syncId: 0, constants: { c: 'window.alert($0)' } });

        registry.startRequest();
        handler.handleMessage({ syncId: 0, constants: { c: 'window.alert($0)' } });

        expect(registry.log.constants).to.deep.equal([{ c: 'window.alert($0)' }, { c: 'window.alert($0)' }]);
      });

      it('takes the constants of a message in before deciding what to do with it', () => {
        // What an invocation runs is read out of the pool, and a message that
        // arrives while a resynchronization is ongoing is only queued, so its
        // constants have to be in the pool by then.
        const pool = new ConstantPool();
        const registry = testRegistry({
          UILifecycle: { addHandler: () => ({ remove: () => {} }) },
          MessageSender: {
            getResynchronizationState: () => ResynchronizationState.WAITING_FOR_RESPONSE,
            clearResynchronizationState: () => {},
            setClientToServerMessageId: () => {}
          },
          ConstantPool: pool
        });

        new TestMessageHandler(registry).callHandleJSON({
          syncId: 3,
          constants: { c: 'window.alert($0)' },
          execute: [['c']]
        });

        expect(pool.get<string>('c')).to.equal('window.alert($0)');
      });

      it('keeps processing a message whose stylesheetRemovals is null', () => {
        const registry = makeRegistry();
        const handler = new MessageHandler(registry.registry);
        // Java early-returns on a null/empty array; iterating it here would throw
        // inside the processing try and skip everything after it.
        handler.handleMessage({ syncId: 0, stylesheetRemovals: null, constants: { c: 1 } });

        expect(registry.log.constants).to.deep.equal([{ c: 1 }]);
        expect(registry.log.endRequests).to.equal(1);
      });
    });
  });
});
