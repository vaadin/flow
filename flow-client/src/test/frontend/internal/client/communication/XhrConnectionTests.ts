// Beyond the Java suite: XhrConnection has no Java test class in src/test/java or
// src/test-gwt/java, so every case here is beyond the Java suite.
import { expect } from '@open-wc/testing';
import {
  XhrConnection,
  XhrResponseHandler
} from '../../../../../main/frontend/internal/client/communication/XhrConnection';
import { VaadinServerMessage } from '../../../../../main/frontend/internal/client/communication/VaadinServerMessage';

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
    getApplicationConfiguration: () => ({ getServiceUrl: () => '/app', getUIId: () => 7 })
  };
  return registry;
}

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
