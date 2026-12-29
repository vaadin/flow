import { expect } from '@open-wc/testing';

// API to test
import { ConnectionState, ConnectionStateStore } from '../../main/frontend/ConnectionState';
import { contentSecurityPolicyViolationSender } from '../../main/frontend/ContentSecurityPolicyViolations';
import { Flow, type NavigationParameters } from '../../main/frontend/Flow';
// Intern does not serve webpack chunks, adding deps here in order to
// produce one chunk, because dynamic imports in Flow.ts  will not work.
import '../../main/frontend/FlowBootstrap';
import '../../main/frontend/FlowClient';
// Mock XMLHttpRequest so as we don't need flow-server running for tests.
import { type MockXhrServer, newServer } from 'mock-xmlhttprequest';
import sinon from 'sinon';
import {
  getLoadedAtmosphere,
  loadAtmosphere,
  setAtmosphereModule
} from '../../main/frontend/internal/client/communication/AtmosphereLoader';
import { ACTIVITY_CHANGED_EVENT } from '../../main/frontend/internal/client/ActivityNotifier';

const $wnd = window as any;
const flowRoot = window.document.body as any;

/**
 * Stubs window.Vaadin.Flow.ready with a sentinel value so the preservation
 * test can verify that constructing a Flow instance does not overwrite the
 * definition from the inline bootstrap script. The real implementation lives
 * in flow-server's ready.js and is tested in ReadyTests.
 */
const READY_SENTINEL = () => {};
function stubReady() {
  $wnd.Vaadin = $wnd.Vaadin || {};
  $wnd.Vaadin.Flow = $wnd.Vaadin.Flow || {};
  $wnd.Vaadin.Flow.ready = READY_SENTINEL;
}

const stubVaadinPushSrc = '/src/test/frontend/stubVaadinPush.js';
let server: MockXhrServer;
// The event that stubServerRemoteFunction fails with an "Internal error", which stops the UI
let failingEvent: string | undefined;
// A `changes` array that adds a div with 'Foo' text to body
const changesResponse = `[
  {
    "node":1,
    "type":"put",
    "key":"tag",
    "feat":0,
    "value":"body"
  },
  {
    "node":1,
    "type":"splice",
    "feat":2,
    "index":0,
    "addNodes":[
      2
    ]
  },
  {
    "node":2,
    "type":"attach"
  },
  {
    "node":2,
    "type":"put",
    "key":"tag",
    "feat":0,
    "value":"div"
  },
  {
    "node":2,
    "type":"splice",
    "feat":2,
    "index":0,
    "addNodes":[
      3
    ]
  },
  {
    "node":3,
    "type":"attach"
  },
  {
    "node":3,
    "type":"put",
    "key":"text",
    "feat":7,
    "value":"Foo"
  }
]`;

function createInitResponse(appId: string, changes = '[]', pushScript?: string): string {
  return `
      {
        "appConfig": {
          "heartbeatInterval" : 300,
          "maxMessageSuspendTimeout": 5000,
          "contextRootUrl" : "../",
          "debug" : true,
          "v-uiId" : 0,
          "serviceUrl" : "//localhost:8080/flow/",
          "productionMode": false,
          "appId": "${appId}",
          "uidl": {
            "syncId": 0,
            "clientId": 0,
            "timings": [],
            "Vaadin-Security-Key": "119a6005-e663-4a4c-a882-bbfa8bd0c304",
            "Vaadin-Push-ID": "4b915ffb-4e0a-484c-9995-09500fe9fa3a",
            "changes": ${changes}
          }
        }
        ${pushScript !== undefined ? `, "pushScript": "${pushScript}"` : ''}
      }
    `;
}

describe('Flow', () => {
  before(() => {
    // keep track of all event listeners added by Flow client to window and
    // document for removal between tests
    $wnd.originalAddEventListener = $wnd.addEventListener;
    $wnd.originalDocumentAddEventListener = document.addEventListener;
  });

  after(() => {
    $wnd.addEventListener = $wnd.originalAddEventListener;
    document.addEventListener = $wnd.originalDocumentAddEventListener;
  });

  let listeners: Array<{ target: EventTarget; type: string; listener: any; options?: any }> = [];

  beforeEach(() => {
    delete $wnd.Vaadin;
    $wnd.Vaadin = {
      connectionState: new ConnectionStateStore(ConnectionState.CONNECTED)
    };
    const indicator = $wnd.document.body.querySelector('vaadin-connection-indicator');
    if (indicator) {
      indicator.remove();
    }
    Array.from(document.body.children)
      .filter((e) => e.tagName.toLowerCase().startsWith('flow-container'))
      .forEach((e) => e.remove());

    $wnd.addEventListener = (type, listener) => {
      listeners.push({ target: $wnd, type: type, listener: listener });
      $wnd.originalAddEventListener(type, listener);
    };
    document.addEventListener = (type: string, listener: any, options?: any) => {
      listeners.push({ target: document, type, listener, options });
      $wnd.originalDocumentAddEventListener.call(document, type, listener, options);
    };

    server = newServer({});
    server.install();
  });

  afterEach(() => {
    // Every spy and stub below is created on the default sandbox, so one
    // restore covers them all and keeps a case that throws mid-way from
    // leaking a replaced function (e.g. console.error) into later cases.
    sinon.restore();
    setAtmosphereModule(null);
    server.remove();
    failingEvent = undefined;
    delete $wnd.Vaadin;
    delete flowRoot.$;
    if (flowRoot.timers) {
      // clear timers started in stubServerRemoteFunction
      flowRoot.timers.forEach(clearTimeout);
      delete flowRoot.timers;
    }
    listeners.forEach((recorded) => {
      recorded.target.removeEventListener(recorded.type, recorded.listener, recorded.options);
    });
    listeners = [];
  });

  it('should accept a configuration object', () => {
    const flow = new Flow({ imports: () => {} });
    expect(flow.config).not.to.be.undefined;
    expect(flow.config.imports).not.to.be.undefined;
  });

  it('should initialize window.Flow object', () => {
    new Flow({ imports: () => {} });

    expect($wnd.Vaadin).not.to.be.undefined;
    expect($wnd.Vaadin.Flow).not.to.be.undefined;
  });

  it('should initialize a flow loading indicator', async () => {
    new Flow({ imports: () => {} });
    await $wnd.Vaadin.connectionIndicator.updateComplete;
    expect($wnd.Vaadin.connectionIndicator.isConnected).to.be.true;
    const indicator = $wnd.document.querySelector('.v-loading-indicator') as HTMLElement;
    const styles = $wnd.document.querySelector('style#css-loading-indicator') as HTMLElement;
    expect(indicator).not.to.be.null;
    expect(styles).not.to.be.null;
    expect(indicator.getAttribute('style')).to.equal('display: none');
  });

  it('should throw when an incorrect server response is received', () => {
    // Configure an invalid server response
    server.addHandler('GET', /^.*\?v-r=init&location=.*/, (req) => {
      expect('GET').to.equal(req.method);
      return req.respond(500, {}, `Unexpected Server Error`);
    });

    return (new Flow() as any)
      .flowInit(true)
      .then(() => {
        throw new Error('Should not happen');
      })
      .catch((error) => {
        expect(error.toString()).to.match(/500/);
      });
  });

  it('should start sending CSP violations once the client has connected', async () => {
    stubServerRemoteFunction('foobar-1111111');
    mockInitResponse('foobar-1111111');
    // Whether the UI could receive the violations when sending started
    const connectedAtStart: boolean[] = [];
    sinon.stub(contentSecurityPolicyViolationSender, 'startSending').callsFake(() => {
      const client = $wnd.Vaadin.Flow.clients.foobar;
      connectedAtStart.push(client !== undefined && !client.isActive());
    });

    await new Flow().serverSideRoutes[0].action({ pathname: 'Foo/Bar.baz', search: '' });

    expect(connectedAtStart).to.deep.equal([true]);
  });

  it('should connect client and server on route action', async () => {
    stubServerRemoteFunction('foobar-1111111');
    mockInitResponse('foobar-1111111');

    const flow = new Flow();
    // Check that the Flow puts a client object for TypeScript
    expect($wnd.Vaadin.Flow.clients.TypeScript.isActive).not.to.be.undefined;
    expect($wnd.Vaadin.Flow.clients.TypeScript.isActive()).to.be.false;

    const route = flow.serverSideRoutes[0];

    sinon.spy(flow, 'loadingStarted');
    sinon.spy(flow, 'loadingFinished');

    return route.action({ pathname: 'Foo/Bar.baz', search: '' }).then(async () => {
      // Check that flowInit() was called
      if (!flow.response) {
        expect.fail('Response should be defined');
      }

      expect(flow.response.appConfig).not.to.be.undefined;
      // Check that bootstrap was initialized
      expect($wnd.Vaadin.Flow.initApplication).not.to.be.undefined;
      expect($wnd.Vaadin.Flow.registerWidgetset).not.to.be.undefined;
      // Check that flowClient was initialized
      expect($wnd.Vaadin.Flow.clients.foobar.resolveUri).not.to.be.undefined;
      expect($wnd.Vaadin.Flow.clients.foobar.isActive()).to.be.false;

      // Check that pushScript is not initialized, and that a push connection
      // turned on later can still load it
      expect(getLoadedAtmosphere()).to.equal(null);
      expect(await loadAtmosphere(stubVaadinPushSrc)).to.have.property('isStub', true);

      // Assert that element was created amd put in flowRoot so as server can find it
      expect(flowRoot.$).not.to.be.undefined;
      expect(flowRoot.$['foobar-1111111']).not.to.be.undefined;

      // Check that `loadingStarted` and `loadingFinished` pair was called
      sinon.assert.calledOnce(flow.loadingStarted);
      sinon.assert.calledOnce(flow.loadingFinished);

      // Check that `isActive` flag is set to false after the action
      expect($wnd.Vaadin.Flow.clients.foobar.isActive()).to.be.false;
    });
  });

  it('loadingStarted and loadingFinished should update isActive and connection indicator', async () => {
    const flow = new Flow();
    sinon.spy($wnd.Vaadin.connectionState, 'loadingStarted');
    sinon.spy($wnd.Vaadin.connectionState, 'loadingFinished');

    flow.loadingStarted();
    expect($wnd.Vaadin.Flow.clients.TypeScript.isActive()).to.be.true;
    sinon.assert.calledOnce($wnd.Vaadin.connectionState.loadingStarted);
    sinon.assert.notCalled($wnd.Vaadin.connectionState.loadingFinished);

    flow.loadingFinished();
    expect($wnd.Vaadin.Flow.clients.TypeScript.isActive()).to.be.false;
    sinon.assert.calledOnce($wnd.Vaadin.connectionState.loadingStarted);
    sinon.assert.calledOnce($wnd.Vaadin.connectionState.loadingFinished);
  });

  it('loadingFinished notifies that the client activity may have changed', async () => {
    const flow = new Flow();
    flow.loadingStarted();
    const activeWhenNotified: boolean[] = [];
    const listener = () => activeWhenNotified.push($wnd.Vaadin.Flow.clients.TypeScript.isActive());
    window.addEventListener(ACTIVITY_CHANGED_EVENT, listener);
    try {
      flow.loadingFinished();
      await new Promise((resolve) => setTimeout(resolve, 0));
      expect(activeWhenNotified).to.deep.equal([false]);
    } finally {
      window.removeEventListener(ACTIVITY_CHANGED_EVENT, listener);
    }
  });

  it('should remove context-path in request', () => {
    stubServerRemoteFunction('foobar-1111111', false, new RegExp('^Foo/Bar.baz$'));
    mockInitResponse('foobar-1111111');

    const flow = new Flow();
    flow['baseRegex'] = /^\/foo\//;
    const route = flow.serverSideRoutes[0];

    return route.action({ pathname: '/foo/Foo/Bar.baz' }).then(() => {
      if (!flow.response) {
        expect.fail('Response should be defined');
      }
    });
  });

  it('should bind Flow serverSideRoutes function to the flow context', () => {
    // A mock class for router
    class TestRouter {
      routes: [];
    }

    stubServerRemoteFunction('ROOT-12345');
    mockInitResponse('ROOT-12345');

    const router = new TestRouter();
    router.routes = new Flow().serverSideRoutes;

    return router.routes[0].action({ pathname: 'another-route' }).then((elem) => {
      expect(elem).not.to.be.undefined;
    });
  });

  it('should reuse container element in flow navigation', () => {
    stubServerRemoteFunction('ROOT-12345');
    mockInitResponse('ROOT-12345');

    const route = new Flow().serverSideRoutes[0];

    return route.action({ pathname: 'Foo' }).then((e1) => {
      return route.action({ pathname: 'Bar' }).then((e2) => {
        expect(1).to.equal(Object.keys(flowRoot.$).length);
        expect(e1).to.equal(e2);
        expect(e1.id).to.equal(e2.id);
      });
    });
  });

  it('navigation should be delayed to onBeforeEnter when using router API', () => {
    stubServerRemoteFunction('foobar-12345');
    mockInitResponse('foobar-12345');

    const route = new Flow().serverSideRoutes[0];

    return route.action({ pathname: 'Foo/Bar.baz' }).then(async (elem) => {
      // Check that flowInit() was called
      expect($wnd.Vaadin.Flow.clients.foobar.resolveUri).not.to.be.undefined;
      // Assert that flowRoot namespace was created
      expect(flowRoot.$).not.to.be.undefined;
      // Assert that container was created and put in the flowRoot
      expect(flowRoot.$['foobar-12345']).not.to.be.undefined;

      // Assert server side has not put anything in the container
      expect(0).to.equal(elem.children.length);

      // When using router API, it should expose the onBeforeEnter handler
      expect(elem.onBeforeEnter).not.to.be.undefined;

      // after action TB isActive flag should be false
      expect($wnd.Vaadin.Flow.clients.TypeScript.isActive()).to.be.false;

      // Store `isActive` flag when the onBeforeEnter is being executed
      let wasActive = false;
      setTimeout(() => (wasActive = wasActive || $wnd.Vaadin.Flow.clients.TypeScript.isActive()), 5);
      // @ts-ignore
      await elem.onBeforeEnter({ pathname: 'Foo/Bar.baz' }, {});
      // TB should be informed when the server call was in progress and when it is finished
      expect(wasActive).to.be.true;
      expect($wnd.Vaadin.Flow.clients.TypeScript.isActive()).to.be.false;

      // Assert server side has put content in the container
      expect(1).to.equal(elem.children.length);
    });
  });

  it('should be possible to cancel navigation when using router onBeforeEnter API', () => {
    // true means that server will prevent navigation
    stubServerRemoteFunction('foobar-12345', true);

    mockInitResponse('foobar-12345');

    const route = new Flow().serverSideRoutes[0];

    return route.action({ pathname: 'Foo/Bar.baz' }).then((elem) => {
      // Check that flowInit() was called
      expect($wnd.Vaadin.Flow.clients.foobar.resolveUri).not.to.be.undefined;
      // Assert that flowRoot namespace was created
      expect(flowRoot.$).not.to.be.undefined;
      // Assert that container was created and put in the flowRoot
      expect(flowRoot.$['foobar-12345']).not.to.be.undefined;

      // Assert server side has not put anything in the container
      expect(0).to.equal(elem.children.length);

      // When using router API, it should expose the onBeforeEnter handler
      expect(elem.onBeforeEnter).not.to.be.undefined;

      // @ts-ignore
      elem
        .onBeforeEnter(
          { pathname: 'Foo/Bar.baz' },
          {
            prevent: () => {
              return { cancel: true };
            }
          }
        )
        .then((obj) => expect(obj.cancel).to.be.true);
    });
  });

  it('onBeforeLeave should cancel `server->client` navigation', () => {
    // true to prevent navigation from server
    stubServerRemoteFunction('foobar-12345', true);
    mockInitResponse('foobar-12345');

    const flow = new Flow();
    const route = flow.serverSideRoutes[0];

    return route.action({ pathname: 'Foo' }).then((elem: any) => {
      expect(elem.onBeforeLeave).not.to.be.undefined;
      expect('Foo').to.equal(flow.pathname);

      return elem
        .onBeforeEnter(
          { pathname: 'Foo' },
          {
            prevent: () => {
              // set cancel to false even though server is cancelling
              return { cancel: false };
            }
          }
        )
        .then((result: any) => {
          // view content was set
          expect(result.cancel).to.be.false;
          expect(1).to.equal(elem.children.length);

          return elem
            .onBeforeLeave(
              { pathname: 'Lorem' },
              {
                prevent: () => {
                  // set cancel to true
                  return { cancel: true };
                }
              }
            )
            .then((result: any) => {
              // Navigation cancelled onBeforeLeave
              expect(result.cancel).to.be.true;
            });
        });
    });
  });

  it('should cancel a server navigation when the UI stops before the server answers it', async () => {
    failingEvent = 'ui-navigate';
    const loadPage = sinon.stub(Flow.prototype as any, 'loadPage');
    stubServerRemoteFunction('foobar-12345');
    mockInitResponse('foobar-12345');
    const elem: any = await new Flow().serverSideRoutes[0].action({ pathname: 'Foo' });
    const cmd = { prevent: () => 'prevented' };

    expect(await settledSoon(elem.onBeforeEnter({ pathname: 'Foo' }, cmd))).to.equal('prevented');
    // The error notification stays on screen
    expect(loadPage.called).to.be.false;
    expect($wnd.Vaadin.Flow.clients.TypeScript.isActive()).to.be.false;
    document.querySelectorAll('.v-system-error').forEach((e) => e.remove());
  });

  it('should keep navigating on the server when only an exported web component on the page stops', async () => {
    stubServerRemoteFunction('foobar-12345');
    mockInitResponse('foobar-12345');
    let embeddedTerminated = false;
    const embedded = {
      // Busy until the main client is published, so that the router waits for it
      isActive: () => !$wnd.Vaadin.Flow.clients.foobar,
      isTerminated: () => embeddedTerminated,
      sendEventMessage: () => {},
      events: new EventTarget()
    };
    const flow = new Flow();
    $wnd.Vaadin.Flow.clients.embedded = embedded;
    const elem: any = await flow.serverSideRoutes[0].action({ pathname: 'Foo' });
    const cmd = { prevent: () => 'prevented' };
    // The view itself is not compared, as chai cannot print it when it differs
    const shown = (result: unknown) => (result === elem ? 'view' : String(result));

    // Stops while the navigation waits for the server
    const navigation = elem.onBeforeEnter({ pathname: 'Foo' }, cmd);
    embeddedTerminated = true;
    embedded.events.dispatchEvent(new CustomEvent('vaadin-ui-terminated'));
    expect(shown(await settledSoon(navigation))).to.equal('view');

    // Has stopped before the next navigation starts
    const leave = { prevent: () => 'prevented', continue: () => 'continued' };
    expect(await settledSoon(elem.onBeforeLeave({ pathname: 'Lorem' }, leave))).to.equal('continued');
  });

  it('should load other routes as a new page when the UI stopped while the client started', async () => {
    const loadPage = sinon.stub(Flow.prototype as any, 'loadPage');
    stubServerRemoteFunction('foobar-12345');
    server.addHandler('GET', /^.*\?v-r=init.*/, (req) => {
      req.respond(
        200,
        { 'content-type': 'application/json' },
        createInitResponse('foobar-12345').replace('"timings": [],', `"timings": [], "meta": ${internalErrorMeta},`)
      );
    });
    const { pathname, search } = window.location;
    const elem: any = await new Flow().serverSideRoutes[0].action({ pathname, search });
    const cmd = { prevent: () => 'prevented' };

    // The initial navigation to the page already loaded is cancelled, as
    // loading it again could stop the same way
    expect(await settledSoon(elem.onBeforeEnter({ pathname, search }, cmd))).to.equal('prevented');
    expect(loadPage.called).to.be.false;
    expect($wnd.Vaadin.Flow.clients.TypeScript.isActive()).to.be.false;

    // Also when the browser already shows the target, as on back and forward
    const navigation = { pathname: '/Foo', search: '?a=1', hash: '#b' };
    window.history.pushState(null, '', '/Foo?a=1#b');
    try {
      expect(await settledSoon(elem.onBeforeEnter(navigation, cmd))).to.equal('prevented');
    } finally {
      window.history.replaceState(null, '', pathname + search);
    }
    expect(loadPage.calledOnceWith('/Foo?a=1#b')).to.be.true;
    expect($wnd.Vaadin.Flow.clients.TypeScript.isActive()).to.be.false;
    document.querySelectorAll('.v-system-error').forEach((e) => e.remove());
  });

  it('should load the page on the app origin for the route paths that Flow.tsx passes when the UI stopped while starting', async () => {
    const loadPage = sinon.stub(Flow.prototype as any, 'loadPage');
    stubServerRemoteFunction('foobar-12345');
    server.addHandler('GET', /^.*\?v-r=init.*/, (req) => {
      req.respond(
        200,
        { 'content-type': 'application/json' },
        createInitResponse('foobar-12345').replace('"timings": [],', `"timings": [], "meta": ${internalErrorMeta},`)
      );
    });
    const { pathname, search } = window.location;
    const elem: any = await new Flow().serverSideRoutes[0].action({ pathname, search });
    const cmd = { prevent: () => 'prevented' };
    // Flow.tsx enters a route with `basename + location.pathname`, and the
    // basename is '/' for an app deployed at the root context path
    const basename = '/';

    expect(await settledSoon(elem.onBeforeEnter({ pathname: basename + pathname, search }, cmd))).to.equal('prevented');
    expect(loadPage.called).to.be.false;

    // '//Foo' as a URL would be the host 'Foo'
    expect(await settledSoon(elem.onBeforeEnter({ pathname: basename + '/Foo', search: '?a=1' }, cmd))).to.equal(
      'prevented'
    );
    expect(loadPage.args).to.deep.equal([['/Foo?a=1']]);
    document.querySelectorAll('.v-system-error').forEach((e) => e.remove());
  });

  it('should load the page under the context path when the UI stopped while starting', async () => {
    const loadPage = sinon.stub(Flow.prototype as any, 'loadPage');
    stubServerRemoteFunction('foobar-12345');
    server.addHandler('GET', /^.*\?v-r=init.*/, (req) => {
      req.respond(
        200,
        { 'content-type': 'application/json' },
        createInitResponse('foobar-12345').replace('"timings": [],', `"timings": [], "meta": ${internalErrorMeta},`)
      );
    });
    const base = document.createElement('base');
    base.href = '/app/';
    document.head.prepend(base);
    try {
      const elem: any = await new Flow().serverSideRoutes[0].action({ pathname: '/app/Bar' });
      // Flow.tsx passes '/app/Foo' for an app at the context path '/app'
      const cmd = { prevent: () => 'prevented' };
      expect(await settledSoon(elem.onBeforeEnter({ pathname: '/app/Foo' }, cmd))).to.equal('prevented');
      // A colon in the first segment does not make it a URL scheme
      expect(await settledSoon(elem.onBeforeEnter({ pathname: '/app/user:42' }, cmd))).to.equal('prevented');
    } finally {
      base.remove();
    }
    expect(loadPage.args).to.deep.equal([['/app/Foo'], ['/app/user:42']]);
    document.querySelectorAll('.v-system-error').forEach((e) => e.remove());
  });

  it('should let a `server->client` navigation leave when the UI stops before the server answers it', async () => {
    failingEvent = 'ui-leave-navigation';
    stubServerRemoteFunction('foobar-12345');
    mockInitResponse('foobar-12345');
    const elem: any = await new Flow().serverSideRoutes[0].action({ pathname: 'Foo' });
    await elem.onBeforeEnter({ pathname: 'Foo' }, {});
    const cmd = { prevent: () => 'prevented', continue: () => 'continued' };

    expect(await settledSoon(elem.onBeforeLeave({ pathname: 'Lorem' }, cmd))).to.equal('continued');
    expect($wnd.Vaadin.Flow.clients.TypeScript.isActive()).to.be.false;

    // A later navigation leaves without waiting for the stopped UI
    expect(await settledSoon(elem.onBeforeLeave({ pathname: 'Ipsum' }, cmd))).to.deep.equal({});
    expect($wnd.Vaadin.Flow.clients.TypeScript.isActive()).to.be.false;
    document.querySelectorAll('.v-system-error').forEach((e) => e.remove());
  });

  it('should load the page it was loaded from as a new page when the UI stops after it started', async () => {
    failingEvent = 'ui-leave-navigation';
    const loadPage = sinon.stub(Flow.prototype as any, 'loadPage');
    stubServerRemoteFunction('foobar-12345');
    mockInitResponse('foobar-12345');
    const elem: any = await new Flow().serverSideRoutes[0].action({ pathname: 'Foo' });
    await elem.onBeforeEnter({ pathname: 'Foo' }, {});
    await settledSoon(elem.onBeforeLeave({ pathname: 'Lorem' }, { prevent: () => 'prevented', continue: () => {} }));

    // The UI started, so loading the page again cannot loop on a failing start
    const { pathname, search } = window.location;
    expect(await settledSoon(elem.onBeforeEnter({ pathname, search }, { prevent: () => 'prevented' }))).to.equal(
      'prevented'
    );
    expect(loadPage.args).to.deep.equal([[pathname + search]]);
    document.querySelectorAll('.v-system-error').forEach((e) => e.remove());
  });

  it('onBeforeEnter should handle forwardTo `server->client` navigation', () => {
    // true to prevent navigation from server
    stubServerRemoteFunction('foobar-12345', false, undefined, { pathname: 'Lorem', search: '' });
    mockInitResponse('foobar-12345');

    const flow = new Flow();
    const route = flow.serverSideRoutes[0];

    return route.action({ pathname: 'Foo' }).then((elem: any) => {
      return elem
        .onBeforeEnter(
          { pathname: 'Foo' },
          {
            redirect: (context: any) => {
              return { redirectContext: context };
            }
          }
        )
        .then((result: any) => {
          // Navigate to expect destination
          expect('Lorem').to.equal(result.redirectContext);
        });
    });
  });

  it('onBeforeLeave should not cause double round-trip on `server->server` navigation', () => {
    // true to prevent navigation from server
    stubServerRemoteFunction('foobar-12345', true);
    mockInitResponse('foobar-12345');

    const flow = new Flow();
    const route = new Flow().serverSideRoutes[0];

    return route.action({ pathname: 'Foo' }).then((elem: any) => {
      return elem
        .onBeforeEnter(
          { pathname: 'Foo' },
          {
            prevent: () => {
              // set cancel to false even though server is cancelling
              return { cancel: false };
            }
          }
        )
        .then(() => {
          return elem
            .onBeforeLeave(
              { pathname: 'Foo' },
              {
                prevent: () => {
                  // set cancel to true
                  return { cancel: true };
                }
              }
            )
            .then((result: any) => {
              // since server call is skipped, prevent() above is not executed
              // checking that cancel was not set demonstrates that there
              // were no double round-trip
              expect(result.cancel).to.be.undefined;
            });
        });
    });
  });

  it('should load pushScript on init', async () => {
    stubServerRemoteFunction('foobar-1111111');
    mockInitResponse('foobar-1111111', undefined, stubVaadinPushSrc);

    const flow = new Flow();
    const flowInitClient = sinon.spy(flow as any, 'flowInitClient');

    const route = flow.serverSideRoutes[0];
    await route.action({ pathname: 'Foo/Bar.baz' });

    expect(getLoadedAtmosphere()).to.have.property('isStub', true);
    // The load is handed to the client engine, which has its own copy of the
    // loader when Vite pre-bundles it in dev mode
    expect(await flowInitClient.firstCall.args[1]).to.have.property('isStub', true);
  });

  it('should load pushScript on route action', async () => {
    stubServerRemoteFunction('foobar-1111111');
    mockInitResponse('foobar-1111111', undefined, stubVaadinPushSrc);

    const flow = new Flow();

    const route = flow.serverSideRoutes[0];
    await route.action({ pathname: 'Foo/Bar.baz', search: '' });

    expect(getLoadedAtmosphere()).to.have.property('isStub', true);
  });

  it('should not throw error when response header content type has charset', async () => {
    stubServerRemoteFunction('foobar-1111112');
    mockInitResponse('foobar-1111113', undefined, stubVaadinPushSrc, true);
    const flow = new Flow();
    const route = flow.serverSideRoutes[0];
    await route.action({ pathname: 'Foo/Bar.baz', search: '' });
  });

  it('should not throw error when response header content type has no charset', async () => {
    stubServerRemoteFunction('foobar-1111113');
    mockInitResponse('foobar-1111113', undefined, stubVaadinPushSrc);
    const flow = new Flow();
    const route = flow.serverSideRoutes[0];
    await route.action({ pathname: 'Foo/Bar.baz', search: '' });
  });

  it('should show stub when navigating to server view offline', async () => {
    stubServerRemoteFunction('foobar-123');
    $wnd.Vaadin.connectionState.state = ConnectionState.CONNECTION_LOST;
    const consoleError = sinon.stub(console, 'error');
    const flow = new Flow();
    const route = flow.serverSideRoutes[0];
    const params: NavigationParameters = {
      pathname: 'Foo/Bar.baz',
      search: ''
    };
    const view = await route.action(params);
    expect(view.localName).to.equal('iframe');
    expect(view.getAttribute('src')).to.equal('./offline-stub.html');
    // Nothing was attempted, so there is nothing to report. Staying silent
    // here is what makes the log of the initialization failure below a
    // reliable way to tell the two routes to the stub apart.
    sinon.assert.notCalled(consoleError);

    // @ts-ignore
    let onBeforeEnterReturns = view.onBeforeEnter(params, {});
    expect(onBeforeEnterReturns).to.equal(undefined);

    // @ts-ignore
    let onBeforeLeaveReturns = view.onBeforeLeave(params, {});
    expect(onBeforeLeaveReturns).to.equal(undefined);
  });

  [
    { description: 'without a content type', headers: {}, body: 'unable to connect' },
    {
      description: 'with a JSON body',
      headers: { 'content-type': 'application/json' },
      body: '{"status":500,"error":"Internal Server Error","path":"/"}'
    }
  ].forEach(({ description, headers, body }) => {
    it(`should show stub when navigating to server view and Flow initialization fails with an HTTP error ${description}`, async () => {
      server.addHandler('GET', /^.*\?v-r=init.*/, (req) => {
        req.respond(500, headers, body);
      });
      const flow = new Flow();
      const route = flow.serverSideRoutes[0];
      const params: NavigationParameters = {
        pathname: 'Foo/Bar.baz',
        search: ''
      };

      await $wnd.Vaadin.connectionIndicator.updateComplete;
      const indicator = $wnd.document.querySelector('.v-loading-indicator');

      const consoleError = sinon.stub(console, 'error');
      const view = await route.action(params);
      expect(view).not.to.be.null;
      expect(view.localName).to.equal('iframe');
      expect(view.getAttribute('src')).to.equal('./offline-stub.html');

      expect(indicator.getAttribute('style')).to.equal('display: none');

      // The stub replaces the view without a trace of why, so the failure has
      // to reach the console: the reported error carries the status and body of
      // the failed init request, which is the only clue to what went wrong.
      sinon.assert.calledOnce(consoleError);
      const reportedError = consoleError.getCall(0).args[1];
      expect(reportedError).to.be.instanceOf(Error);
      expect(reportedError.message).to.contain('500');
      expect(reportedError.message).to.contain(body);

      // @ts-ignore
      let onBeforeEnterReturns = view.onBeforeEnter(params, {});
      expect(onBeforeEnterReturns).to.equal(undefined);

      // @ts-ignore
      let onBeforeLeaveReturns = view.onBeforeLeave(params, {});
      expect(onBeforeLeaveReturns).to.deep.equal(undefined);
    });
  });

  it('should retry navigation when back online', async () => {
    stubServerRemoteFunction('foobar-123');
    $wnd.Vaadin.connectionState.state = ConnectionState.CONNECTION_LOST;
    const flow = new Flow();
    const route = flow.serverSideRoutes[0];
    const params: NavigationParameters = {
      pathname: 'Foo/Bar.baz',
      search: ''
    };
    const clientSideRouter = { render: sinon.spy() };
    const view = await route.action(params);
    await view.onBeforeEnter(params, {}, clientSideRouter);

    $wnd.Vaadin.connectionState.state = ConnectionState.CONNECTED;
    sinon.assert.calledOnce(clientSideRouter.render);
    sinon.assert.calledWithExactly(clientSideRouter.render.getCall(0), params, false);
  });

  it("when no Flow client loaded, should transition to CONNECTED when receiving 'offline' and then 'online' events and connection is reestablished", async () => {
    server.addHandler('HEAD', /^.*sw.js/, (req) => {
      req.respond(200);
    });
    new Flow();
    expect($wnd.Vaadin.connectionState.state).to.equal(ConnectionState.CONNECTED);
    $wnd.dispatchEvent(new Event('offline')); // caught by Flow.ts
    expect($wnd.Vaadin.connectionState.state).to.equal(ConnectionState.CONNECTION_LOST);
    $wnd.dispatchEvent(new Event('online')); // caught by Flow.ts
    expect($wnd.Vaadin.connectionState.state).to.equal(ConnectionState.RECONNECTING);
    await new Promise((resolve) => setTimeout(resolve, 100));
    expect($wnd.Vaadin.connectionState.state).to.equal(ConnectionState.CONNECTED);
  });

  it("when no Flow client loaded, should transition to CONNECTION_LOST when receiving 'offline' and then 'online' events and connection is not reestablished", async () => {
    server.addHandler('HEAD', /^.*sw.js/, (req) => {
      req.setNetworkError();
    });

    new Flow();
    expect($wnd.Vaadin.connectionState.state).to.equal(ConnectionState.CONNECTED);
    $wnd.dispatchEvent(new Event('offline')); // caught by Flow.ts
    expect($wnd.Vaadin.connectionState.state).to.equal(ConnectionState.CONNECTION_LOST);
    $wnd.dispatchEvent(new Event('online')); // caught by Flow.ts
    expect($wnd.Vaadin.connectionState.state).to.equal(ConnectionState.RECONNECTING);
    await new Promise((resolve) => setTimeout(resolve, 100));
    expect($wnd.Vaadin.connectionState.state).to.equal(ConnectionState.CONNECTION_LOST);
  });

  it("when Flow client loaded, should transition to RECONNECTING on receiving 'offline' and then 'online' events", async () => {
    stubServerRemoteFunction('FooBar-12345');
    mockInitResponse('FooBar-12345', undefined, stubVaadinPushSrc);
    const flow = new Flow();
    await (flow as any).flowInit(true);
    expect($wnd.Vaadin.connectionState.state).to.equal(ConnectionState.CONNECTED);
    $wnd.dispatchEvent(new Event('offline')); // caught by DefaultConnectionStateHandler
    expect($wnd.Vaadin.connectionState.state).to.equal(ConnectionState.CONNECTION_LOST);
    $wnd.dispatchEvent(new Event('online')); // caught by DefaultConnectionStateHandler
    expect($wnd.Vaadin.connectionState.state).to.equal(ConnectionState.RECONNECTING);
  });

  it('should preserve ready defined by inline script after construction', () => {
    stubReady();
    new Flow({ imports: () => {} });
    expect($wnd.Vaadin.Flow.ready).to.equal(READY_SENTINEL);
  });

  [
    { click: true, attribute: 'router-link', trigger: 'link' },
    { click: true, attribute: undefined, trigger: 'client' },
    { click: false, attribute: undefined, trigger: '' }
  ].forEach(({ click, attribute, trigger }) => {
    it(`should send '${trigger}' trigger for the first navigation ${click ? 'started by a link click' : 'on page load'}`, async () => {
      stubServerRemoteFunction('foobar-12345');
      mockInitResponse('foobar-12345');

      const route = new Flow().serverSideRoutes[0];

      if (click) {
        // Flow is not initialized yet when the link that starts the first server navigation is clicked
        const link = document.createElement('a');
        if (attribute) {
          link.setAttribute(attribute, '');
        }
        document.body.appendChild(link);
        try {
          link.click();
        } finally {
          link.remove();
        }
      }

      const flowRouteParams = { pathname: 'Foo', search: '' };
      const container = await route.action(flowRouteParams);
      // @ts-ignore
      await container.onBeforeEnter(flowRouteParams, {});

      const navigateTriggers = server
        .getRequestLog()
        .filter((req) => req.method === 'POST' && /\?v-r=uidl/.test(req.url))
        .map((req) => JSON.parse(req.body as string).rpc?.[0])
        .filter((rpc) => rpc?.event === 'ui-navigate')
        .map((rpc) => rpc.data.trigger);
      expect(navigateTriggers).to.deep.equal([trigger]);
    });
  });

  it('should pre-attach container element on every navigation', async () => {
    stubServerRemoteFunction('foobar-12345');
    mockInitResponse('foobar-12345');

    const flow = new Flow();
    const route = flow.serverSideRoutes[0];

    const flowRouteParams = { pathname: 'Foo', search: '' };
    const otherRouteParams = { pathname: 'Lorem', search: '' };

    // Initial navigation
    const container = await route.action(flowRouteParams);
    expect(container.isConnected).to.be.true;
    expect(container.style.display).to.equal('none');

    // @ts-ignore
    await container.onBeforeEnter(flowRouteParams, {});
    expect(container.isConnected).to.be.true;
    expect(container.style.display).to.equal('');

    // Leave

    // @ts-ignore
    await container.onBeforeLeave(otherRouteParams, {});
    // The router detaches the container, possibly because it renders a client-side view
    container.parentNode!.removeChild(container);

    await route.action(flowRouteParams);
    expect(container.isConnected).to.be.true;
    expect(container.style.display).to.equal('none');

    // @ts-ignore
    await container.onBeforeEnter(flowRouteParams, {});
    expect(container.isConnected).to.be.true;
    expect(container.style.display).to.equal('');
  });

  describe('postponed back/forward navigation', () => {
    const activeUrl = '/postponed-active';
    const firstUrl = '/postponed-first';
    const secondUrl = '/postponed-second';
    const ownState = { own: 'state' };
    let originalUrl: string;
    let originalState: any;
    let routerPopstates: string[];
    // historyState of every ui-navigate event sent to the server
    let navigations: unknown[];
    let navigated: Promise<void>;

    beforeEach(() => {
      originalUrl = window.location.href;
      originalState = window.history.state;
      routerPopstates = [];
      // The router subscribes after Flow's module has loaded
      window.addEventListener('popstate', () => routerPopstates.push(window.location.pathname));

      navigations = [];
      let resolveNavigated: () => void;
      navigated = new Promise((resolve) => (resolveNavigated = resolve));
      server.addHandler('POST', /^.*\?v-r=uidl.*/, (req) => {
        const payload = JSON.parse(req.body);
        const rpc = payload.rpc?.[0];
        if (rpc?.type === 'event' && rpc.event === 'ui-navigate') {
          navigations.push(rpc.data.historyState);
          resolveNavigated();
          navigated = new Promise((resolve) => (resolveNavigated = resolve));
        }
        req.respond(
          200,
          { 'content-type': 'application/json' },
          '{"syncId":' + (payload['syncId'] + 1) + ',"clientId":' + (payload['clientId'] + 1) + '}'
        );
      });
      mockInitResponse('foobar-12345');
    });

    afterEach(() => {
      window.history.replaceState(originalState, '', originalUrl);
    });

    // A step that does not finish in time fails the case with the step and
    // where the browser is, rather than with the anonymous timeout of the case
    const STEP_TIMEOUT = 3000;

    function stepFailure(step: string): Error {
      return new Error(
        `${step} did not finish within ${STEP_TIMEOUT} ms, at ${window.location.pathname} with history state ${JSON.stringify(window.history.state)}`
      );
    }

    async function inTime<T>(promise: Promise<T>, step: string): Promise<T> {
      let timer: ReturnType<typeof setTimeout> | undefined;
      const timeout = new Promise<never>((_, reject) => {
        timer = setTimeout(() => reject(stepFailure(step)), STEP_TIMEOUT);
      });
      try {
        return await Promise.race([promise, timeout]);
      } finally {
        clearTimeout(timer);
      }
    }

    // The result of a navigation, once Flow has settled it
    function navigationResult(navigation: Promise<any>): Promise<any> {
      return inTime(navigation, `Navigation from ${window.location.pathname}`);
    }

    async function go(delta: number) {
      const done = new Promise((resolve) => window.addEventListener('popstate', resolve, { once: true }));
      window.history.go(delta);
      await inTime(done, `popstate of history.go(${delta}) from ${window.location.pathname}`);
    }

    // Flow keeps its own moves from every later popstate listener, so wait
    // for the URL instead
    async function waitForUrl(pathname: string) {
      const deadline = Date.now() + STEP_TIMEOUT;
      while (window.location.pathname !== pathname) {
        if (Date.now() > deadline) {
          throw stepFailure(`Move to ${pathname}`);
        }
        await new Promise((resolve) => setTimeout(resolve, 5));
      }
    }

    // Lets the browser handle a move that Flow might have started
    async function settle() {
      await new Promise((resolve) => setTimeout(resolve, 50));
    }

    async function startFlow(flow: Flow): Promise<any> {
      return inTime(flow.serverSideRoutes[0].action({ pathname: activeUrl, search: '' }), 'Flow start');
    }

    const commands = {
      prevent: () => ({ cancel: true }),
      redirect: (pathname: string) => ({ redirect: pathname })
    };

    // Starts the navigation that the router starts after the browser moved.
    // The navigation is wrapped, so that awaiting this does not wait for it.
    async function navigateToCurrentUrl(container: any): Promise<{ navigation: Promise<any> }> {
      const sent = navigated;
      const { pathname } = window.location;
      const navigation = container.onBeforeEnter({ pathname, search: '' }, commands);
      await inTime(sent, `ui-navigate to ${pathname}`);
      return { navigation };
    }

    // Shows the view of the current entry, as a completed navigation does
    async function enterView(container: any) {
      const { navigation } = await navigateToCurrentUrl(container);
      container.serverConnected(false);
      await navigationResult(navigation);
      navigations = [];
    }

    // Creates the history first, second, active, or active, first, second
    // when the active view comes first, and moves the browser by delta
    async function navigateInHistory(delta: number, activeFirst = false, beforeEntries = async () => {}) {
      // Entries get their positions once Flow has started
      const container = await startFlow(new Flow());
      await beforeEntries();
      const urls = activeFirst ? [activeUrl, firstUrl, secondUrl] : [firstUrl, secondUrl, activeUrl];
      urls.forEach((url) => window.history.pushState(ownState, '', url));
      if (activeFirst) {
        await go(-2);
      }
      await enterView(container);
      const historyLength = window.history.length;

      routerPopstates = [];
      await go(delta);
      const targetUrl = window.location.pathname;
      const { navigation } = await navigateToCurrentUrl(container);
      return { container, navigation, targetUrl, historyLength };
    }

    async function postpone(container: any) {
      container.serverPaused();
      await waitForUrl(activeUrl);
    }

    [
      { name: 'back', delta: -1, activeFirst: false },
      { name: 'forward', delta: 1, activeFirst: true },
      { name: 'multi-step back', delta: -2, activeFirst: false }
    ].forEach(({ name, delta, activeFirst }) => {
      it(`should return to the active entry while a ${name} navigation is postponed and stay there on cancel`, async () => {
        const { container, navigation, targetUrl, historyLength } = await navigateInHistory(delta, activeFirst);

        sinon.spy($wnd.Vaadin.connectionState, 'loadingFinished');
        const activeWhenNotified: boolean[] = [];
        const listener = () => activeWhenNotified.push($wnd.Vaadin.Flow.clients.TypeScript.isActive());
        window.addEventListener(ACTIVITY_CHANGED_EVENT, listener);
        container.serverPaused();
        // Busy until the browser is back on the active entry, while the
        // loading indicator finishes right away
        expect($wnd.Vaadin.Flow.clients.TypeScript.isActive()).to.be.true;
        sinon.assert.calledOnce($wnd.Vaadin.connectionState.loadingFinished);
        await waitForUrl(activeUrl);
        await settle();
        window.removeEventListener(ACTIVITY_CHANGED_EVENT, listener);
        expect($wnd.Vaadin.Flow.clients.TypeScript.isActive()).to.be.false;
        // Readiness checks hear about it once the browser is back
        expect(activeWhenNotified[activeWhenNotified.length - 1]).to.be.false;
        container.serverConnected(true);
        expect((await navigationResult(navigation)).cancel).to.be.true;
        expect(window.location.pathname).to.equal(activeUrl);
        expect(window.history.length).to.equal(historyLength);
        // Flow's own moves are not navigations
        expect(routerPopstates).to.deep.equal([targetUrl]);
        expect(navigations.length).to.equal(1);

        // The cancelled target is where it was, with its own state
        await go(delta);
        expect(window.location.pathname).to.equal(targetUrl);
        expect(window.history.state).to.include(ownState);
      });

      it(`should move on to the target entry when a postponed ${name} navigation proceeds`, async () => {
        const { container, navigation, targetUrl, historyLength } = await navigateInHistory(delta, activeFirst);
        await postpone(container);

        container.serverConnected(false);
        // Busy until the browser is on the target entry and the view is shown
        expect($wnd.Vaadin.Flow.clients.TypeScript.isActive()).to.be.true;
        expect(await navigationResult(navigation)).to.equal(container);
        expect($wnd.Vaadin.Flow.clients.TypeScript.isActive()).to.be.false;
        expect(window.location.pathname).to.equal(targetUrl);
        expect(window.history.state).to.include(ownState);
        expect(window.history.length).to.equal(historyLength);
        expect(routerPopstates).to.deep.equal([targetUrl]);
        expect(navigations.length).to.equal(1);

        // The entry of the view that was left is still there
        await go(-delta);
        expect(window.location.pathname).to.equal(activeUrl);
      });
    });

    it('should wait for the return to the active entry when the server answers right away', async () => {
      const { container, navigation, targetUrl } = await navigateInHistory(-1);

      const activeWhenNotified: boolean[] = [];
      const listener = () => activeWhenNotified.push($wnd.Vaadin.Flow.clients.TypeScript.isActive());
      window.addEventListener(ACTIVITY_CHANGED_EVENT, listener);
      try {
        container.serverPaused();
        container.serverConnected(false);
        expect(await navigationResult(navigation)).to.equal(container);
        expect(window.location.pathname).to.equal(targetUrl);
        expect(routerPopstates).to.deep.equal([targetUrl]);
        await settle();
        // Idle only once the view is shown, not between the moves
        expect(activeWhenNotified.filter((active) => !active)).to.have.length(1);
        expect(activeWhenNotified[activeWhenNotified.length - 1]).to.be.false;
      } finally {
        window.removeEventListener(ACTIVITY_CHANGED_EVENT, listener);
      }
    });

    it('should stay active after a round trip that ends during the return to the active entry', async () => {
      const { container } = await navigateInHistory(-1);

      container.serverPaused();
      // A navigation to a client view asks the server while Flow moves back
      const leave = container.onBeforeLeave({ pathname: '/postponed-client', search: '' }, commands);
      container.serverConnected(false);
      await navigationResult(leave);
      expect($wnd.Vaadin.Flow.clients.TypeScript.isActive()).to.be.true;

      await waitForUrl(activeUrl);
      await settle();
      expect($wnd.Vaadin.Flow.clients.TypeScript.isActive()).to.be.false;
      // History changes are applied again once the browser is back
      window.history.replaceState(ownState, '', '/postponed-replaced');
      expect(window.location.pathname).to.equal('/postponed-replaced');
    });

    it('should apply history changes made during the move to the target entry', async () => {
      const { container, navigation } = await navigateInHistory(-1);
      await postpone(container);
      let navigatedUrl: string | undefined;
      const onNavigated = () => (navigatedUrl = window.location.pathname);
      window.addEventListener('vaadin-navigated', onNavigated);

      container.serverConnected(false);
      // The server forwards to another URL in the same round trip
      window.history.replaceState(null, '', '/postponed-forwarded');
      window.dispatchEvent(new CustomEvent('vaadin-navigated'));
      expect(navigatedUrl).to.be.undefined;
      expect(await navigationResult(navigation)).to.equal(container);
      expect(window.location.pathname).to.equal('/postponed-forwarded');
      expect(navigatedUrl).to.equal('/postponed-forwarded');
      window.removeEventListener('vaadin-navigated', onNavigated);

      await go(1);
      expect(window.location.pathname).to.equal(activeUrl);
    });

    // History first, second, active, ahead, further with the active view on
    // its entry, then two back navigations before the server answers
    async function navigateBackTwice() {
      const container = await startFlow(new Flow());
      [firstUrl, secondUrl, activeUrl, '/postponed-ahead', '/postponed-further'].forEach((url) =>
        window.history.pushState(ownState, '', url)
      );
      await go(-2);
      await enterView(container);
      routerPopstates = [];

      await go(-1);
      await navigateToCurrentUrl(container);
      await go(-1);
      const { navigation } = await navigateToCurrentUrl(container);

      // The server answers both navigations
      container.serverPaused();
      container.serverPaused();
      await waitForUrl(activeUrl);
      await settle();
      expect(window.location.pathname).to.equal(activeUrl);
      return { container, navigation };
    }

    it('should return to the active entry after two quick back navigations and stay there on cancel', async () => {
      const { container, navigation } = await navigateBackTwice();

      container.serverConnected(true);
      expect((await navigationResult(navigation)).cancel).to.be.true;
      expect(window.location.pathname).to.equal(activeUrl);
      expect(routerPopstates).to.deep.equal([secondUrl, firstUrl]);
    });

    it('should move on to the last target when a navigation after two quick backs proceeds', async () => {
      const { container, navigation } = await navigateBackTwice();

      container.serverConnected(false);
      expect(await navigationResult(navigation)).to.equal(container);
      expect(window.location.pathname).to.equal(firstUrl);
      await go(1);
      expect(window.location.pathname).to.equal(secondUrl);
      await go(1);
      expect(window.location.pathname).to.equal(activeUrl);
    });

    it('should stop holding history calls when the browser does not arrive', async () => {
      const { container, navigation } = await navigateInHistory(-1);
      // A move that never produces a popstate event
      sinon.stub(window.history, 'go');

      container.serverPaused();
      window.history.replaceState(ownState, '', '/postponed-held');
      expect(window.location.pathname).to.equal(secondUrl);
      container.serverConnected(true);
      expect((await navigationResult(navigation)).cancel).to.be.true;
      expect(window.location.pathname).to.equal('/postponed-held');

      // The move arrives after all, which is still not a navigation
      sinon.restore();
      window.history.go(1);
      await waitForUrl(activeUrl);
      await settle();
      expect(routerPopstates).to.deep.equal([secondUrl]);
    });

    it('should stay on the active entry when the UI stops while a navigation is postponed', async () => {
      const { container, navigation } = await navigateInHistory(-1);

      container.serverPaused();
      // Stops before Flow's move back to the active entry has finished
      $wnd.Vaadin.Flow.clients.foobar.events.dispatchEvent(new CustomEvent('vaadin-ui-terminated'));
      expect((await navigationResult(navigation)).cancel).to.be.true;
      expect(window.location.pathname).to.equal(activeUrl);
      expect(routerPopstates).to.deep.equal([secondUrl]);

      // History calls are no longer held
      window.history.replaceState(ownState, '', '/postponed-after-stop');
      expect(window.location.pathname).to.equal('/postponed-after-stop');
    });

    it('should redirect from the target entry after a postponed navigation proceeds', async () => {
      const { container, navigation, targetUrl } = await navigateInHistory(-1);
      await postpone(container);

      container.serverConnected(false, { pathname: '/postponed-redirected', search: '' });
      expect(await navigationResult(navigation)).to.deep.equal({ redirect: '/postponed-redirected' });
      expect(window.location.pathname).to.equal(targetUrl);
    });

    it('should know the positions of entries created after a fragment navigation', async () => {
      const { container, navigation } = await navigateInHistory(-1, false, async () => {
        // The browser creates this entry without the history API
        const hashChanged = new Promise((resolve) => window.addEventListener('hashchange', resolve, { once: true }));
        window.location.hash = 'fragment';
        await hashChanged;
      });

      await postpone(container);
      container.serverConnected(true);
      expect((await navigationResult(navigation)).cancel).to.be.true;
      expect(window.location.pathname).to.equal(activeUrl);
    });

    it('should keep working after a reload while a navigation is postponed', async () => {
      const { container } = await navigateInHistory(-1);
      await postpone(container);
      const activeState = window.history.state;
      expect(activeState).to.include(ownState);

      // A reload starts Flow again on the active entry, which keeps its state
      const reloaded = await startFlow(new Flow());
      expect(window.history.state).to.deep.equal(activeState);

      routerPopstates = [];
      await go(-1);
      const { navigation } = await navigateToCurrentUrl(reloaded);
      await postpone(reloaded);
      reloaded.serverConnected(true);
      expect((await navigationResult(navigation)).cancel).to.be.true;
      expect(routerPopstates).to.deep.equal([secondUrl]);
      await go(-1);
      expect(window.location.pathname).to.equal(secondUrl);
      expect(window.history.state).to.include(ownState);
    });

    it('should stay on the target while postponed when the target entry has no position', async () => {
      const container = await startFlow(new Flow());
      window.history.pushState(null, '', firstUrl);
      // A state that cannot carry a position
      window.history.replaceState('application state', '', firstUrl);
      window.history.pushState(null, '', activeUrl);
      await enterView(container);
      const historyLength = window.history.length;
      await go(-1);
      const { navigation } = await navigateToCurrentUrl(container);

      container.serverPaused();
      await settle();
      expect(window.location.pathname).to.equal(firstUrl);
      expect(window.history.state).to.equal('application state');

      container.serverConnected(true);
      expect((await navigationResult(navigation)).cancel).to.be.true;
      expect(window.history.length).to.equal(historyLength);
      expect(routerPopstates).to.deep.equal([firstUrl]);
    });

    it('should not move the browser when it has left the target entry already', async () => {
      const { container, navigation } = await navigateInHistory(-1);
      await go(1);

      container.serverPaused();
      await settle();
      expect(window.location.pathname).to.equal(activeUrl);
      container.serverConnected(true);
      expect((await navigationResult(navigation)).cancel).to.be.true;
      expect(window.location.pathname).to.equal(activeUrl);
      expect(routerPopstates).to.deep.equal([secondUrl, activeUrl]);
    });

    it('should send the history state without the position to the server', async () => {
      const container = await startFlow(new Flow());
      window.history.pushState(null, '', activeUrl);
      expect(window.history.state.vaadinHistoryPosition).to.be.an('object');
      await navigateToCurrentUrl(container);

      // A copy of the current state carries the position along
      window.history.pushState({ ...window.history.state, added: true }, '');
      expect(Object.keys(window.history.state).sort()).to.deep.equal(['added', 'vaadinHistoryPosition']);
      await navigateToCurrentUrl(container);

      window.history.replaceState(ownState, '');
      expect(window.history.state.vaadinHistoryPosition).to.be.an('object');
      await navigateToCurrentUrl(container);
      expect(navigations).to.deep.equal([null, { added: true }, ownState]);
    });
  });
});

// The meta of an "Internal error" reply, which stops the UI
const internalErrorMeta =
  '{"appError":{"caption":"Internal error","url":null,"message":"Please notify the administrator.","details":null,"querySelector":null}}';

// What the promise resolves to, or 'pending' if it does not settle soon
function settledSoon<T>(promise: Promise<T>): Promise<T | 'pending'> {
  return Promise.race([promise, new Promise<'pending'>((resolve) => setTimeout(() => resolve('pending'), 500))]);
}

function stubServerRemoteFunction(
  id: string,
  cancel: boolean = false,
  routeRegex?: RegExp,
  url?: NavigationParameters
) {
  let container: any;

  flowRoot.timers = [];
  const handlers = {
    connectClient: (route: string) => {
      expect(route).not.to.be.undefined;
      if (routeRegex) {
        expect(route).to.match(routeRegex);
      }

      container = flowRoot.$[id];

      expect(container).not.to.be.undefined;
      expect(container.serverConnected).not.to.be.undefined;

      // When appending elements container should be attached and hidden
      expect(container.isConnected).to.be.true;
      expect('none').to.equal(container.style.display);

      container.appendChild(document.createElement('div'));

      // asynchronously resolve the remote server call
      const timer = setTimeout(() => {
        container.serverConnected(cancel, url);
        // container should be visible when not cancelled or not has redirect server-client
        expect(cancel || url ? 'none' : '').to.equal(container.style.display);
      }, 10);
      flowRoot.timers.push(timer);
    },
    leaveNavigation: () => {
      // asynchronously resolve the promise
      const timer = setTimeout(() => container.serverConnected(cancel, url), 10);
      flowRoot.timers.push(timer);
    }
  };

  flowRoot.timers = [];
  server.addHandler('POST', /^.*\?v-r=uidl.*/, (req) => {
    const payload = JSON.parse(req.body);
    if (payload.rpc && payload.rpc[0].type === 'event') {
      const rpc = payload.rpc[0];
      if (rpc.event === failingEvent) {
        // Like VaadinService.handleExceptionDuringRequest: no client id
        req.respond(
          200,
          { 'content-type': 'application/json' },
          `{"changes":{},"resources":{},"locales":{},"meta":${internalErrorMeta},"syncId":-1}`
        );
        return;
      } else if (rpc.event === 'ui-navigate') {
        handlers.connectClient(rpc.data.route);
      } else if (rpc.event === 'ui-leave-navigation') {
        handlers.leaveNavigation();
      }
    }
    req.respond(
      200,
      { 'content-type': 'application/json' },
      '{"syncId":' + (payload['syncId'] + 1) + ',"clientId":' + (payload['clientId'] + 1) + '}'
    );
  });
}

function mockInitResponse(appId: string, changes = '[]', pushScript?: string, withCharset?: boolean) {
  // Configure a valid server initialization response

  server.addHandler('GET', /^.*\?v-r=init.*/, (req) => {
    req.respond(
      200,
      { 'content-type': 'application/json' + (withCharset ? ';charset=ISO-8859-1' : '') },
      createInitResponse(appId, changes, pushScript)
    );
  });
}
