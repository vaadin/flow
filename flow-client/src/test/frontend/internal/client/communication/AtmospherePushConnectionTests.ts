import { expect } from '@open-wc/testing';
import sinon from 'sinon';
import { testRegistry } from '../testRegistry';
import {
  AtmospherePushConnection,
  FragmentedMessage
} from '../../../../../main/frontend/internal/client/communication/AtmospherePushConnection';
import { URIResolver } from '../../../../../main/frontend/internal/client/URIResolver';
import { VaadinServerMessage } from '../../../../../main/frontend/internal/client/communication/VaadinServerMessage';

const tick = (): Promise<void> => new Promise((resolve) => setTimeout(resolve, 0));

interface AtmosphereConfigCapture {
  config: Record<string, (...args: unknown[]) => unknown> | null;
  configs: Array<Record<string, (...args: unknown[]) => unknown>>;
  sockets: Array<{ request: Record<string, unknown> }>;
}

function setupPush(serviceUrl = '/app/', contextRootUrl = '/', parameters = new Map<string, string>()) {
  const log = {
    pushOk: 0,
    pushError: 0,
    pushClosed: 0,
    pushInvalidContent: [] as string[],
    announced: [] as VaadinServerMessage[],
    pushNotConnected: 0,
    handled: [] as unknown[],
    pushed: [] as string[],
    disconnected: [] as string[]
  };
  const capture: AtmosphereConfigCapture = { config: null, configs: [], sockets: [] };
  const fakeSocket = {
    push: (message: string) => log.pushed.push(message),
    // The live atmosphere.js request, exposed by the socket.
    request: { curWebsocketErrorRetries: 0 }
  };
  // Install a fake Atmosphere library.
  (window as unknown as { vaadinPush?: unknown }).vaadinPush = {
    atmosphere: {
      subscribe: (config: Record<string, (...args: unknown[]) => unknown>) => {
        // The first subscription is the connection; later ones get sockets of their own.
        const socket = capture.configs.length === 0 ? fakeSocket : { push: fakeSocket.push, request: {} };
        capture.config ??= config;
        capture.configs.push(config);
        capture.sockets.push(socket as { request: Record<string, unknown> });
        return socket;
      },
      unsubscribeUrl: (url: string) => {
        log.disconnected.push(url);
        // atmosphere.js fires onClose while unsubscribing.
        capture.configs.find((config) => (config.url as unknown) === url)?.onClose?.(response('closed'));
      }
    }
  };
  const registry = testRegistry({
    UILifecycle: { addHandler: () => ({ remove: () => {} }) },
    PushConfiguration: {
      getParameters: () => parameters,
      getPushServletMapping: () => null,
      isAlwaysXhrToServer: () => false
    },
    ConnectionStateHandler: {
      pushOk: () => log.pushOk++,
      pushError: () => log.pushError++,
      pushClosed: () => log.pushClosed++,
      pushClientTimeout: () => {},
      pushReconnectPending: () => {},
      pushInvalidContent: (_c: unknown, message: string) => log.pushInvalidContent.push(message),
      pushNotConnected: () => log.pushNotConnected++,
      pushScriptLoadError: () => {}
    },
    ApplicationConfiguration: {
      getServiceUrl: () => serviceUrl,
      getContextRootUrl: () => contextRootUrl,
      getUIId: () => 1,
      isProductionMode: () => false
    },
    // The real resolver, so the push url is built from the context root as in
    // production.
    URIResolver: new URIResolver(
      testRegistry({ ApplicationConfiguration: { getContextRootUrl: () => contextRootUrl } })
    ),
    MessageHandler: {
      getPushId: () => null,
      getLastSeenServerSyncId: () => 5,
      announceMessage: () => {
        const message = new VaadinServerMessage();
        log.announced.push(message);
        return message;
      },
      handleMessage: (json: unknown, message: VaadinServerMessage) => log.handled.push({ json, message })
    },
    ResourceLoader: { loadScript: () => {} }
  });
  return { registry, log, capture, fakeSocket };
}

function response(transport: string, body = ''): { transport: string; responseBody: string } {
  // atmosphere.js exposes these as plain properties (not getX() methods).
  return { transport, responseBody: body };
}

// Reassembles fragments produced by FragmentedMessage back into the original
// message (strips the "<length>|" header from the first fragment).
function reassemble(fragments: string[]): string {
  const first = fragments[0];
  const delimiterIndex = first.indexOf('|');
  const length = Number(first.substring(0, delimiterIndex));
  const body = first.substring(delimiterIndex + 1) + fragments.slice(1).join('');
  return body.substring(0, length);
}

describe('AtmospherePushConnection', () => {
  const win = window as unknown as { vaadinPush?: unknown };
  let saved: unknown;
  beforeEach(() => {
    saved = win.vaadinPush;
  });
  afterEach(() => {
    win.vaadinPush = saved;
  });

  it('does nothing until the atmosphere library is available', async () => {
    // Beyond the Java suite: GwtAtmospherePushConnectionTest sets the library up in every case, so the not-yet-loaded gate has no Java case.
    // isAtmosphereLoaded gates the deferred connect: with no library installed,
    // no subscription happens.
    const { registry, capture } = setupPush();
    win.vaadinPush = undefined;
    new AtmospherePushConnection(registry);
    await tick();
    expect(capture.config).to.equal(null);
  });

  describe('FragmentedMessage', () => {
    function fragmentsOf(message: string): string[] {
      const fragmented = new FragmentedMessage(message);
      const fragments: string[] = [];
      while (fragmented.hasNextFragment()) {
        fragments.push(fragmented.getNextFragment());
      }
      return fragments;
    }

    it('emits a short message as a single length-prefixed fragment', () => {
      // Beyond the Java suite: FragmentedMessage has no Java case of its own; the Gwt suite only asserts the disconnect url.
      const fragments = fragmentsOf('hello');
      expect(fragments).to.deep.equal(['5|hello']);
      expect(reassemble(fragments)).to.equal('hello');
    });

    it('splits a long message into multiple fragments that reassemble', () => {
      // Beyond the Java suite: No Java case covers multi-fragment websocket pushes.
      const message = 'a'.repeat(5000); // > the 4095-char fragment size
      const fragments = fragmentsOf(message);
      expect(fragments.length).to.be.greaterThan(1);
      // Each fragment is at most the websocket fragment size.
      for (const fragment of fragments) {
        expect(fragment.length).to.be.at.most(4095);
      }
      expect(reassemble(fragments)).to.equal(message);
    });
  });

  describe('class', () => {
    afterEach(() => {
      delete (window as { vaadinPush?: unknown }).vaadinPush;
    });

    it('is active and not yet bidirectional before connecting', async () => {
      // Beyond the Java suite: No Java case covers the state before a transport is known.
      const { registry } = setupPush();
      const connection = new AtmospherePushConnection(registry);
      await tick(); // let the deferred connect() run
      expect(connection.isActive()).to.be.true; // CONNECT_PENDING
      expect(connection.isBidirectional()).to.be.false; // no transport yet
      expect(connection.getTransportType()).to.equal(null);
    });

    it('subscribes with the default config and a sync-id supplier', async () => {
      // Beyond the Java suite: The Gwt suite reads the subscribe url only; the config defaults and the header supplier have no Java case.
      const { registry, capture } = setupPush();
      new AtmospherePushConnection(registry);
      await tick();

      const config = capture.config!;
      expect(config.url).to.equal('/app/VAADIN/push?v-r=push&v-uiId=1');
      expect(config.transport).to.equal('websocket');
      expect(config.fallbackTransport).to.equal('long-polling');
      expect(config.trackMessageLength).to.be.true;
      expect(config.messageDelimiter).to.equal('|');

      // The header is a supplier, so the id is re-read on every request rather
      // than frozen when the connection was made.
      const headers = config.headers as unknown as Record<string, () => unknown>;
      expect(headers['X-Vaadin-LastSeenServerSyncId']()).to.equal(5);
    });

    it('becomes connected and bidirectional on a websocket open, and fragments pushes', async () => {
      // Beyond the Java suite: No Java case drives onOpen through to a push.
      const { registry, log, capture } = setupPush();
      const connection = new AtmospherePushConnection(registry);
      await tick();
      expect(capture.config).to.not.equal(null); // subscribe was called

      capture.config!.onOpen(response('websocket'));
      expect(log.pushOk).to.equal(1);
      expect(connection.getTransportType()).to.equal('websocket');
      expect(connection.isBidirectional()).to.be.true;

      connection.push({ a: 1 });
      expect(log.pushed.length).to.be.greaterThan(0); // sent as websocket fragments
      expect(log.pushed.join('')).to.contain('{"a":1}');
    });

    it('routes a valid push message to the message handler and reports invalid content', async () => {
      // Beyond the Java suite: No Java case covers onMessage.
      const { registry, log, capture } = setupPush();
      new AtmospherePushConnection(registry);
      await tick();
      capture.config!.onOpen(response('websocket'));

      capture.config!.onMessage(response('websocket', '{"syncId":0}'));
      // Handed on with the message announced for it.
      expect(log.handled).to.deep.equal([{ json: { syncId: 0 }, message: log.announced[0] }]);

      capture.config!.onMessage(response('websocket', 'not json'));
      expect(log.pushInvalidContent).to.deep.equal(['not json']);
      // Each message is announced; the one that does not parse ends as discarded.
      expect(log.announced.map((message) => message.outcome)).to.deep.equal([undefined, 'discarded']);
    });

    it('reports errors and closes, and disconnects an open connection', async () => {
      // Beyond the Java suite: No Java case covers onError/onClose.
      const { registry, log, capture } = setupPush();
      const connection = new AtmospherePushConnection(registry);
      await tick();
      capture.config!.onOpen(response('websocket'));

      capture.config!.onClose(response('websocket'));
      expect(log.pushClosed).to.equal(1);
      expect(connection.isActive()).to.be.true; // CONNECT_PENDING after close

      // Re-open then disconnect cleanly.
      capture.config!.onOpen(response('websocket'));
      let disconnected = false;
      connection.disconnect(() => {
        disconnected = true;
      });
      expect(disconnected).to.be.true;
      expect(log.disconnected.length).to.equal(1);
      expect(connection.isActive()).to.be.false; // DISCONNECTED
    });
    it('resets the websocket error retries only when a stable connection is lost', async () => {
      // atmosphere.js falls back to long-polling for good once the retries
      // reach maxWebsocketErrorRetries. Errors from earlier outages must not
      // count against a later one, but a connection that keeps failing right
      // after opening must still fall back.
      const { registry, capture, fakeSocket } = setupPush();
      new AtmospherePushConnection(registry);
      await tick();
      const clock = sinon.useFakeTimers({ now: Date.now(), toFake: ['Date'] });
      try {
        capture.config!.onOpen(response('websocket'));
        fakeSocket.request.curWebsocketErrorRetries = 7;
        clock.tick(1000);
        capture.config!.onClose(response('websocket'));
        expect(fakeSocket.request.curWebsocketErrorRetries).to.equal(7);

        capture.config!.onReopen(response('websocket'));
        clock.tick(5 * 60 * 1000);
        capture.config!.onClose(response('websocket'));
        expect(fakeSocket.request.curWebsocketErrorRetries).to.equal(0);

        // A short-lived reconnect after the stable one must not count as stable
        capture.config!.onReopen(response('websocket'));
        fakeSocket.request.curWebsocketErrorRetries = 3;
        clock.tick(1000);
        capture.config!.onClose(response('websocket'));
        expect(fakeSocket.request.curWebsocketErrorRetries).to.equal(3);
      } finally {
        clock.restore();
      }
    });

    it('falls back through the fallback transports in order', async () => {
      const { registry, capture, fakeSocket } = setupPush(
        '/app/',
        '/',
        new Map([['fallbackTransport', 'sse,long-polling']])
      );
      new AtmospherePushConnection(registry);
      await tick();
      expect(capture.config!.fallbackTransport).to.equal('sse');
      const request = fakeSocket.request as Record<string, unknown>;

      // atmosphere.js reports the failure, then switches to the fallback and
      // clears it.
      request.fallbackTransport = 'sse';
      capture.config!.onTransportFailure('websocket failed', request);
      request.fallbackTransport = 'none';
      await Promise.resolve();
      expect(request.fallbackTransport).to.equal('long-polling');

      // Nothing left after the last one.
      capture.config!.onTransportFailure('sse failed', request);
      request.fallbackTransport = 'none';
      await Promise.resolve();
      expect(request.fallbackTransport).to.equal('none');
    });

    it('skips fallback transports equal to the one before them', async () => {
      const { registry, capture, fakeSocket } = setupPush(
        '/app/',
        '/',
        new Map([
          ['transport', 'sse'],
          ['fallbackTransport', 'sse,websocket,websocket,long-polling']
        ])
      );
      new AtmospherePushConnection(registry);
      await tick();
      expect(capture.config!.fallbackTransport).to.equal('websocket');
      const request = fakeSocket.request as Record<string, unknown>;

      capture.config!.onTransportFailure('sse failed', request);
      await Promise.resolve();
      expect(request.fallbackTransport).to.equal('long-polling');
    });

    it('keeps a fallback transport equal to the primary one if it is the only one', async () => {
      const { registry, capture } = setupPush('/app/', '/', new Map([['fallbackTransport', 'websocket']]));
      new AtmospherePushConnection(registry);
      await tick();
      expect(capture.config!.fallbackTransport).to.equal('websocket');
    });

    describe('switching back to the primary transport', () => {
      let clock: sinon.SinonFakeTimers;
      afterEach(() => clock?.restore());

      async function onFallback(parameters?: Map<string, string>) {
        const setup = setupPush('/app/', '/', parameters);
        const connection = new AtmospherePushConnection(setup.registry);
        await tick();
        clock = sinon.useFakeTimers({ now: Date.now(), toFake: ['setTimeout', 'clearTimeout', 'Date'] });
        // The websocket works at first and is then lost.
        setup.capture.config!.onOpen(response('websocket'));
        setup.capture.config!.onReconnect({}, response('websocket'));
        setup.capture.config!.onTransportFailure('websocket failed', {});
        setup.capture.config!.onOpen(response('long-polling'));
        return { ...setup, connection };
      }

      it('opens a websocket next to the fallback after the retry interval', async () => {
        const { capture, connection } = await onFallback();
        expect(connection.getTransportType()).to.equal('long-polling');

        clock.tick(29999);
        expect(capture.configs).to.have.length(1);
        clock.tick(1);
        expect(capture.configs).to.have.length(2);
        const probe = capture.configs[1] as Record<string, unknown>;
        expect(probe.url).to.equal('/app/VAADIN/push?v-r=push&v-uiId=1&v-pushAttempt=1');
        expect(probe.transport).to.equal('websocket');
        expect(probe.fallbackTransport).to.equal('none');
        // atmosphere.js would keep reconnect: false after the switch, so the
        // connection could never reconnect.
        expect(probe).to.not.have.property('reconnect');
        // The fallback connection keeps working until the websocket is open.
        expect(connection.getTransportType()).to.equal('long-polling');
      });

      it('switches to the websocket once it opens and closes the fallback quietly', async () => {
        const { capture, connection, log, fakeSocket } = await onFallback();
        clock.tick(30000);
        const fallback = capture.configs[0];
        const probe = capture.configs[1];

        probe.onOpen(response('websocket'));

        expect(connection.getTransportType()).to.equal('websocket');
        expect(connection.isBidirectional()).to.be.true;
        expect(log.pushOk).to.equal(2); // no new one: stayed connected throughout
        expect(log.disconnected).to.deep.equal(['/app/VAADIN/push?v-r=push&v-uiId=1']);
        // No close request: it would close the new connection on the server.
        expect(fakeSocket.request).to.include({ disableDisconnect: true });
        // The new connection reconnects and falls back like the first one.
        expect(capture.sockets[1].request).to.include({
          fallbackTransport: 'long-polling',
          maxWebsocketErrorRetries: 12,
          connectTimeout: -1,
          disableDisconnect: false
        });

        // Late events of the replaced connection are ignored.
        fallback.onClose(response('long-polling'));
        expect(log.pushClosed).to.equal(0);
        probe.onMessage(response('websocket', '{"syncId":1}'));
        expect(log.handled).to.have.length(1);

        // Nothing more to try, and disconnecting closes the new connection.
        clock.tick(60000);
        expect(capture.configs).to.have.length(2);
        connection.disconnect(() => {});
        expect(log.disconnected[1]).to.equal('/app/VAADIN/push?v-r=push&v-uiId=1&v-pushAttempt=1');
      });

      it('starts the fallback transports from the first one after switching back', async () => {
        const { capture } = await onFallback(new Map([['fallbackTransport', 'sse,long-polling']]));
        await Promise.resolve();
        clock.tick(30000);
        capture.configs[1].onOpen(response('websocket'));
        expect(capture.sockets[1].request).to.include({ fallbackTransport: 'sse' });

        // atmosphere.js switches to the first one and clears it.
        capture.configs[1].onTransportFailure('websocket failed', capture.sockets[1].request);
        capture.sockets[1].request.fallbackTransport = 'none';
        await Promise.resolve();
        expect(capture.sockets[1].request.fallbackTransport).to.equal('long-polling');
      });

      it('drops a failed attempt, keeps the fallback and tries again later', async () => {
        const { capture, connection, log } = await onFallback();
        clock.tick(30000);
        capture.configs[1].onClose(response('websocket'));

        expect(log.pushClosed).to.equal(0);
        expect(log.disconnected).to.deep.equal(['/app/VAADIN/push?v-r=push&v-uiId=1&v-pushAttempt=1']);
        expect(capture.sockets[1].request).to.include({ disableDisconnect: true });
        expect(connection.getTransportType()).to.equal('long-polling');
        expect(connection.isActive()).to.be.true;

        // Each failed attempt doubles the wait.
        clock.tick(59999);
        expect(capture.configs).to.have.length(2);
        clock.tick(1);
        expect((capture.configs[2] as Record<string, unknown>).url).to.contain('v-pushAttempt=2');
        capture.configs[2].onClose(response('websocket'));
        clock.tick(119999);
        expect(capture.configs).to.have.length(3);
        clock.tick(1);
        expect(capture.configs).to.have.length(4);
      });

      it('tries again soon when the fallback connection was lost', async () => {
        const { capture } = await onFallback();
        clock.tick(30000);
        capture.configs[1].onClose(response('websocket'));

        capture.configs[0].onReconnect({}, response('long-polling'));
        capture.configs[0].onReopen(response('long-polling'));
        clock.tick(30000);
        expect(capture.configs).to.have.length(3);
      });

      it('does not try when the primary transport never worked', async () => {
        const { registry, capture } = setupPush();
        new AtmospherePushConnection(registry);
        await tick();
        clock = sinon.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
        capture.config!.onTransportFailure('websocket failed', {});
        capture.config!.onOpen(response('long-polling'));
        clock.tick(600000);
        expect(capture.configs).to.have.length(1);
      });

      it('stops trying when the connection is disconnected', async () => {
        const { capture, connection, log } = await onFallback();
        clock.tick(30000);
        connection.disconnect(() => {});
        expect(log.disconnected).to.deep.equal([
          '/app/VAADIN/push?v-r=push&v-uiId=1&v-pushAttempt=1',
          '/app/VAADIN/push?v-r=push&v-uiId=1'
        ]);
        clock.tick(120000);
        expect(capture.configs).to.have.length(2);
      });

      it('follows the configured interval and can be turned off', async () => {
        let setup = await onFallback(new Map([['primaryTransportRetryInterval', '5000']]));
        clock.tick(5000);
        expect(setup.capture.configs).to.have.length(2);
        clock.restore();

        setup = await onFallback(new Map([['primaryTransportRetryInterval', '0']]));
        clock.tick(600000);
        expect(setup.capture.configs).to.have.length(1);
      });

      it('does not try while on the primary transport', async () => {
        const { registry, capture } = setupPush();
        new AtmospherePushConnection(registry);
        await tick();
        clock = sinon.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
        capture.config!.onOpen(response('websocket'));
        clock.tick(600000);
        expect(capture.configs).to.have.length(1);
      });
    });

    it('unsubscribes from the same url it subscribed to', async () => {
      // Ported from testDisconnect_disconnectUrlIsSameAsInConnect.
      const { registry, log, capture } = setupPush('context://foo', 'bar/');
      const connection = new AtmospherePushConnection(registry);
      await tick();
      const pushUri = capture.config!.url as unknown as string;

      capture.config!.onOpen(response('websocket'));
      connection.disconnect(() => {});

      expect(log.disconnected).to.have.length(1);
      expect(log.disconnected[0].startsWith('bar/')).to.be.true;
      expect(log.disconnected[0]).to.equal(pushUri);
    });
  });
});
