import { ConnectionIndicator } from './ConnectionIndicator';
import { ConnectionState, type ConnectionStateChangeListener, type ConnectionStateStore } from './ConnectionState';
import { collectBrowserDetails } from './BrowserHelpers';

export interface FlowConfig {
  imports?: () => Promise<any>;
}

class FlowUiInitializationError extends Error {}

interface AppConfig {
  productionMode: boolean;
  appId: string;
  uidl: any;
}

interface AppInitResponse {
  appConfig: AppConfig;
  pushScript?: string;
}

interface Router {
  render: (ctx: NavigationParameters, shouldUpdateHistory: boolean) => Promise<void>;
}

interface HTMLRouterContainer extends HTMLElement {
  onBeforeEnter?: (ctx: NavigationParameters, cmd: PreventAndRedirectCommands, router: Router) => void | Promise<any>;
  onBeforeLeave?: (ctx: NavigationParameters, cmd: PreventCommands, router: Router) => void | Promise<any>;
  serverConnected?: (cancel: boolean, url?: NavigationParameters) => void;
  serverPaused?: () => void;
}

interface FlowRoute {
  action: (params: NavigationParameters) => Promise<HTMLRouterContainer>;
  path: string;
}

interface FlowRoot {
  $: any;
  $server: any;
}

// history.state key holding the position of an entry in the session history,
// so that Flow can tell how many steps a back/forward navigation moved
const HISTORY_INDEX_KEY = 'vaadinHistoryIndex';
// Marks an entry whose own state is null
const NULL_STATE_KEY = 'vaadinNullState';

// A back/forward navigation, from and to the history positions of the entries
interface HistoryTraversal {
  url: string;
  from?: number;
  to?: number;
}

function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && Object.getPrototypeOf(value) === Object.prototype;
}

function getHistoryIndex(state: unknown): number | undefined {
  const index = isPlainObject(state) ? state[HISTORY_INDEX_KEY] : undefined;
  return typeof index === 'number' ? index : undefined;
}

// Only null and plain object states can carry a position
function withHistoryIndex(state: unknown, index: number | undefined): unknown {
  if (index === undefined) {
    return state;
  }
  if (state === null || state === undefined) {
    return { [HISTORY_INDEX_KEY]: index, [NULL_STATE_KEY]: true };
  }
  return isPlainObject(state) ? { ...state, [HISTORY_INDEX_KEY]: index } : state;
}

// The state as the application or the router stored it
function withoutHistoryIndex(state: unknown): unknown {
  if (getHistoryIndex(state) === undefined) {
    return state;
  }
  const own = Object.fromEntries(
    Object.entries(state as Record<string, unknown>).filter(
      ([key]) => key !== HISTORY_INDEX_KEY && key !== NULL_STATE_KEY
    )
  );
  const nullState = (state as Record<string, unknown>)[NULL_STATE_KEY];
  return nullState ? null : own;
}

// Position of the current history entry, undefined if it has none
let historyIndex: number | undefined;

// Give every entry created through the history API its position. The router
// creates the entries, so Flow stamps them as they are created.
function trackHistoryIndex() {
  const { history } = window;
  const pushState = history.pushState.bind(history);
  const replaceState = history.replaceState.bind(history);
  history.pushState = (data: unknown, unused: string, url?: string | URL | null) => {
    const current = getHistoryIndex(history.state);
    pushState(withHistoryIndex(data, current === undefined ? undefined : current + 1), unused, url);
    historyIndex = getHistoryIndex(history.state);
  };
  history.replaceState = (data: unknown, unused: string, url?: string | URL | null) => {
    replaceState(withHistoryIndex(data, getHistoryIndex(history.state)), unused, url);
    historyIndex = getHistoryIndex(history.state);
  };
}

// Entries from before Flow started have no position, except the current one.
// After a reload, the current entry has its position already.
function initHistoryIndex() {
  if (getHistoryIndex(window.history.state) === undefined) {
    window.history.replaceState(withHistoryIndex(window.history.state, 0), '');
  }
  historyIndex = getHistoryIndex(window.history.state);
}

export interface NavigationParameters {
  pathname: string;
  search?: string;
}

export interface PreventCommands {
  prevent: () => any;
  continue?: () => any;
}

export interface PreventAndRedirectCommands extends PreventCommands {
  redirect: (route: string) => any;
}

// flow uses body for keeping references
const flowRoot: FlowRoot = window.document.body as any;
const $wnd = window as any as {
  Vaadin: {
    Flow: any;
    TypeScript: any;
    connectionState: ConnectionStateStore;
    listener: any;
  };
} & EventTarget;
const ROOT_NODE_ID = 1; // See StateTree.java

function getClients() {
  return Object.keys($wnd.Vaadin.Flow.clients)
    .filter((key) => key !== 'TypeScript')
    .map((id) => $wnd.Vaadin.Flow.clients[id]);
}

function sendEvent(eventName: string, data: any) {
  getClients().forEach((client) => client.sendEventMessage(ROOT_NODE_ID, eventName, data));
}

// In the future could be replaced with RegExp.escape()
function escapeRegExp(pattern: string) {
  return pattern.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
}
/**
 * Client API for flow UI operations.
 *
 * Creates the server-side UI lazily on the first server route and exposes it
 * to the client router as a vaadin-router style route (`action`,
 * `onBeforeEnter`, `onBeforeLeave`), which `Flow.tsx` adapts to React Router.
 */
export class Flow {
  config: FlowConfig;
  response?: AppInitResponse = undefined;
  pathname = '';

  container!: HTMLRouterContainer;

  // flag used to inform Testbench whether a server route is in progress
  private isActive = false;

  private baseRegex = /^\//;
  private appShellTitle: string;

  private navigation: string = '';

  // Back/forward navigation the browser made, before the server was asked
  // whether the active view can be left
  private traversal?: HistoryTraversal;

  // Resolves when the browser has finished a move that Flow started itself
  private ownTraversalDone?: () => void;

  // popstate handler of the Flow instance created last
  private static popstateHandler?: (event: PopStateEvent, fromIndex: number | undefined) => void;

  // Flow has to see a popstate event before the router does, to keep the
  // moves it makes itself from the router. The event is dispatched at window,
  // where listeners run in the order they were added, whatever their capture
  // flag, so the listener is added when this module loads, before an entry
  // point can create the router.
  static {
    trackHistoryIndex();
    window.addEventListener('popstate', (event) => {
      const fromIndex = historyIndex;
      historyIndex = getHistoryIndex(window.history.state);
      Flow.popstateHandler?.(event, fromIndex);
    });
  }

  constructor(config?: FlowConfig) {
    // Set window.name early so @PreserveOnRefresh can use it to identify the browser tab
    // Only set if not already set to preserve any existing value
    if (!window.name) {
      window.name = `v-${Math.random()}`;
    }

    flowRoot.$ = flowRoot.$ || [];
    this.config = config || {};

    // TB checks for the existence of window.Vaadin.Flow in order
    // to consider that TB needs to wait for `initFlow()`.
    $wnd.Vaadin = $wnd.Vaadin || {};
    $wnd.Vaadin.Flow = $wnd.Vaadin.Flow || {};
    $wnd.Vaadin.Flow.clients = {
      TypeScript: {
        isActive: () => this.isActive
      }
    };

    // Regular expression used to remove the app-context
    const elm = document.head.querySelector('base');
    this.baseRegex = new RegExp(
      `^${
        // IE11 does not support document.baseURI
        escapeRegExp((document.baseURI || (elm && elm.href) || '/').replace(/^https?:\/\/[^/]+/i, ''))
      }`
    );
    this.appShellTitle = document.title;

    initHistoryIndex();
    Flow.popstateHandler = (event, fromIndex) => this.onPopstate(event, fromIndex);

    // Put a vaadin-connection-indicator in the dom
    this.addConnectionIndicator();
  }

  /**
   * Return a `route` object for vaadin-router in an one-element array.
   *
   * The `FlowRoute` object `path` property handles any route,
   * and the `action` returns the flow container without updating the content,
   * delaying the actual Flow server call to the `onBeforeEnter` phase.
   *
   * This is a specific API for its use with `vaadin-router`.
   */
  get serverSideRoutes(): [FlowRoute] {
    return [
      {
        path: '(.*)',
        action: this.action
      }
    ];
  }

  loadingStarted() {
    // Make Testbench know that server request is in progress
    this.isActive = true;
    $wnd.Vaadin.connectionState.loadingStarted();
  }

  loadingFinished() {
    // Make Testbench know that server request has finished
    this.isActive = false;
    $wnd.Vaadin.connectionState.loadingFinished();

    if ($wnd.Vaadin.listener) {
      // Listeners registered, do not register again.
      return;
    }
    $wnd.Vaadin.listener = {};
    // Listen for click on router-links -> 'link' navigation trigger
    // and on <a> nodes -> 'client' navigation trigger.
    // Use capture phase to detect prevented / stopped events.
    document.addEventListener(
      'click',
      (_e) => {
        if (_e.target) {
          if (_e.composedPath().some((node) => node instanceof HTMLElement && node.hasAttribute('router-link'))) {
            this.navigation = 'link';
          } else if (_e.composedPath().some((node) => (node as Element).nodeName === 'A')) {
            this.navigation = 'client';
          }
        }
      },
      {
        capture: true
      }
    );
  }

  private get action(): (params: NavigationParameters) => Promise<HTMLRouterContainer> {
    // Return a function which is bound to the flow instance, thus we can use
    // the syntax `...serverSideRoutes` in vaadin-router.
    return async (params: NavigationParameters) => {
      // Store last action pathname so as we can check it in events
      this.pathname = params.pathname;

      if ($wnd.Vaadin.connectionState.online) {
        try {
          await this.flowInit();
        } catch (error) {
          if (error instanceof FlowUiInitializationError) {
            // error initializing Flow: assume connection lost. Report the
            // cause first: the message carries the HTTP status and response
            // body of the failed init request, and the offline stub returned
            // below replaces the view without a trace of why, so swallowing
            // this leaves nothing to diagnose but a missing UI.
            console.error(
              'Failed to initialize the Flow UI, assuming the connection was lost and showing the offline stub.',
              error
            );
            $wnd.Vaadin.connectionState.state = ConnectionState.CONNECTION_LOST;
            return this.offlineStubAction();
          } else {
            throw error;
          }
        }
      } else {
        // insert an offline stub
        return this.offlineStubAction();
      }

      // When an action happens, navigation will be resolved `onBeforeEnter`
      this.container.onBeforeEnter = (ctx, cmd) => this.flowNavigate(ctx, cmd);
      // For covering the 'server -> client' use case
      this.container.onBeforeLeave = (ctx, cmd) => this.flowLeave(ctx, cmd);
      return this.container;
    };
  }

  // Send a remote call to `UI.leaveNavigation` on the server to check
  // whether navigation has to be cancelled.
  private async flowLeave(ctx: NavigationParameters, cmd?: PreventCommands): Promise<any> {
    // server -> server, viewing offline stub, or browser is offline
    const { connectionState } = $wnd.Vaadin;
    if (this.pathname === ctx.pathname || !this.isFlowClientLoaded() || connectionState.offline) {
      return Promise.resolve({});
    }
    this.traversal = undefined;
    // 'server -> client'
    return new Promise((resolve) => {
      this.loadingStarted();
      // The callback to run from server side to cancel navigation
      this.container.serverConnected = (cancel) => {
        resolve(cmd && cancel ? cmd.prevent() : cmd?.continue?.());
        this.loadingFinished();
      };

      // Call server side to check whether we can leave the view
      sendEvent('ui-leave-navigation', { route: this.getFlowRoutePath(ctx), query: this.getFlowRouteQuery(ctx) });
    });
  }

  // Send the remote call to `UI` to render the flow
  // route specified by the context
  private async flowNavigate(ctx: NavigationParameters, cmd?: PreventAndRedirectCommands): Promise<HTMLElement> {
    if (this.response) {
      const targetUrl = ctx.pathname + (ctx.search ?? '');
      const traversal = this.traversal?.url === targetUrl ? this.traversal : undefined;
      this.traversal = undefined;
      // Resolves when the browser is back on the entry of the active view
      let returned: Promise<void> | undefined;
      let stepsBack = 0;
      return new Promise((resolve) => {
        this.loadingStarted();
        // The callback to run from server side once the view is ready
        this.container.serverConnected = (cancel, redirectContext?: NavigationParameters) => {
          if (returned) {
            // Move on to the target entry on proceed, so that the history
            // ends up as the back/forward navigation left it
            const moved = cancel ? returned : returned.then(() => this.traverse(-stepsBack));
            moved.then(() => this.completeNavigation(resolve, cancel, cmd, redirectContext));
          } else {
            this.completeNavigation(resolve, cancel, cmd, redirectContext);
          }
        };

        // The callback to run from server side when the navigation is postponed
        this.container.serverPaused = () => {
          stepsBack = traversal ? this.stepsBack(traversal, targetUrl) : 0;
          if (stepsBack !== 0) {
            returned = this.traverse(stepsBack);
          }
          this.loadingFinished();
        };

        // Call server side to navigate to the given route
        sendEvent('ui-navigate', {
          route: this.getFlowRoutePath(ctx),
          query: this.getFlowRouteQuery(ctx),
          appShellTitle: this.appShellTitle,
          historyState: withoutHistoryIndex(history.state),
          trigger: this.navigation
        });
        // Default to history navigation trigger.
        // Link and client cases are handled by click listener in loadingFinished().
        this.navigation = 'history';
      });
    } else {
      // No server response => offline or erroneous connection
      return Promise.resolve(this.container);
    }
  }

  private completeNavigation(
    resolve: (value: any) => void,
    cancel: boolean,
    cmd?: PreventAndRedirectCommands,
    redirectContext?: NavigationParameters
  ) {
    if (cmd && cancel) {
      resolve(cmd.prevent());
    } else if (cmd && cmd.redirect && redirectContext) {
      resolve(cmd.redirect(redirectContext.pathname));
    } else {
      cmd?.continue?.();
      this.container.style.display = '';
      resolve(this.container);
    }
    this.loadingFinished();
  }

  private onPopstate(event: PopStateEvent, fromIndex: number | undefined) {
    if (event.state === 'vaadin-router-ignore') {
      return;
    }
    if (this.ownTraversalDone) {
      // Not a navigation: Flow moved the browser between the entries itself
      event.stopImmediatePropagation();
      const done = this.ownTraversalDone;
      this.ownTraversalDone = undefined;
      done();
      return;
    }
    this.traversal = {
      url: window.location.pathname + window.location.search,
      from: fromIndex,
      to: historyIndex
    };
  }

  // The browser changes the URL on back/forward navigation before Flow can
  // ask the server, and it cannot be cancelled. While the navigation is
  // postponed, the browser goes back to the entry of the active view, unless
  // the router did that already, as React Router does, or the positions of
  // the entries are not known. Returns how many steps the browser has to
  // move for that, or 0 if it stays.
  private stepsBack({ from, to }: HistoryTraversal, targetUrl: string): number {
    if (
      from === undefined ||
      to === undefined ||
      historyIndex !== to ||
      window.location.pathname + window.location.search !== targetUrl
    ) {
      return 0;
    }
    return from - to;
  }

  private async traverse(delta: number): Promise<void> {
    return new Promise((resolve) => {
      this.ownTraversalDone = resolve;
      window.history.go(delta);
    });
  }

  private getFlowRoutePath(context: NavigationParameters | Location): string {
    // Don't decode the pathname here - let the server handle decoding
    // individual path segments. This preserves the distinction between
    // literal slashes (path separators) and encoded slashes (%2F, data).
    return context.pathname.replace(this.baseRegex, '');
  }
  private getFlowRouteQuery(context: NavigationParameters | Location): string {
    return (context.search && context.search.substring(1)) || '';
  }

  // import flow client modules and initialize UI in server side.
  private async flowInit(): Promise<AppInitResponse> {
    // Do not start flow twice
    if (!this.isFlowClientLoaded()) {
      $wnd.Vaadin.Flow.nonce = this.findNonce();

      // show flow progress indicator
      this.loadingStarted();

      // Initialize server side UI
      this.response = await this.flowInitUi();

      const { pushScript, appConfig } = this.response;

      if (typeof pushScript === 'string') {
        await this.loadScript(pushScript);
      }
      const { appId } = appConfig;

      // we use a custom tag for the flow app container
      // This must be created before bootstrapMod.init is called as that call
      // can handle a UIDL from the server, which relies on the container being available
      const tag = `flow-container-${appId.toLowerCase()}`;
      const serverCreatedContainer = document.querySelector(tag);
      if (serverCreatedContainer) {
        this.container = serverCreatedContainer as HTMLElement;
      } else {
        this.container = document.createElement(tag);
        this.container.id = appId;
      }
      flowRoot.$[appId] = this.container;

      // Load bootstrap script with server side parameters
      const bootstrapMod = await import('./FlowBootstrap');
      bootstrapMod.init(this.response);

      // Load custom modules defined by user
      if (typeof this.config.imports === 'function') {
        this.injectAppIdScript(appId);
        await this.config.imports();
      }

      // Load flow-client module. The bare specifier is intentional: the
      // generated Vite config aliases it to FlowClient.js in jar-resources and
      // lists it in optimizeDeps, and Vite only redirects bare specifiers to a
      // pre-bundled dependency. Importing './FlowClient' relatively would make
      // the dev server serve the ~90 modules of the client engine one by one.
      const clientMod = await import('vaadin-flow-client');
      await this.flowInitClient(clientMod);

      // hide flow progress indicator
      this.loadingFinished();
    }

    // It might be that components created from server expect that their content has been rendered.
    // Appending eagerly the container we avoid these kind of errors.
    // Note that the client router will move this container to the outlet if the navigation succeed
    if (this.container && !this.container.isConnected) {
      this.container.style.display = 'none';
      document.body.appendChild(this.container);
    }
    return this.response!;
  }

  private async loadScript(url: string): Promise<void> {
    return new Promise((resolve, reject) => {
      const script = document.createElement('script');
      script.onload = () => resolve();
      script.onerror = reject;
      script.src = url;
      const { nonce } = $wnd.Vaadin.Flow;
      if (nonce !== undefined) {
        script.setAttribute('nonce', nonce);
      }
      document.body.appendChild(script);
    });
  }

  private findNonce(): string | undefined {
    let nonce;
    const scriptTags = document.head.getElementsByTagName('script');
    for (const scriptTag of scriptTags) {
      if (scriptTag.nonce) {
        nonce = scriptTag.nonce;
        break;
      }
    }
    return nonce;
  }

  private injectAppIdScript(appId: string) {
    const appIdWithoutHashCode = appId.substring(0, appId.lastIndexOf('-'));
    const scriptAppId = document.createElement('script');
    scriptAppId.type = 'module';
    scriptAppId.setAttribute('data-app-id', appIdWithoutHashCode);
    const { nonce } = $wnd.Vaadin.Flow;
    if (nonce !== undefined) {
      scriptAppId.setAttribute('nonce', nonce);
    }
    document.body.append(scriptAppId);
  }

  // After the flow-client javascript module has been loaded, this initializes flow UI
  // in the browser.
  private async flowInitClient(clientMod: any): Promise<void> {
    clientMod.init();
    // client init is async, we need to loop until initialized
    return new Promise((resolve) => {
      const intervalId = setInterval(() => {
        // client `isActive() == true` while initializing or processing
        const initializing = getClients().reduce((prev, client) => prev || client.isActive(), false);
        if (!initializing) {
          clearInterval(intervalId);
          resolve();
        }
      }, 5);
    });
  }

  // Returns the `appConfig` object
  private async flowInitUi(): Promise<AppInitResponse> {
    // appConfig was sent in the index.html request
    const initial = $wnd.Vaadin && $wnd.Vaadin.TypeScript && $wnd.Vaadin.TypeScript.initial;
    if (initial) {
      $wnd.Vaadin.TypeScript.initial = undefined;
      return Promise.resolve(initial);
    }

    const browserDetails = await collectBrowserDetails();

    // send a request to the `JavaScriptBootstrapHandler`
    return new Promise((resolve, reject) => {
      const xhr = new XMLHttpRequest();
      const httpRequest = xhr as any;

      // Browser details are appended as individual query parameters rather
      // than as a single JSON-encoded value. A JSON payload in the URL
      // produces many percent-encoded escape sequences (%7B, %22, %3A, ...)
      // that some firewalls/WAFs (e.g. Sophos) flag and block, which would
      // fail the bootstrap on the very first page load. Plain key=value pairs
      // avoid that pattern entirely.
      const browserDetailsParams = browserDetails
        ? Object.entries(browserDetails)
            .map(([key, value]) => `&${key}=${encodeURIComponent(value)}`)
            .join('')
        : '';

      const requestPath = `?v-r=init&location=${encodeURIComponent(
        this.getFlowRoutePath(location)
      )}&query=${encodeURIComponent(this.getFlowRouteQuery(location))}${browserDetailsParams}`;

      httpRequest.open('GET', requestPath);

      httpRequest.onerror = () =>
        reject(
          new FlowUiInitializationError(
            `Invalid server response when initializing Flow UI.
        ${httpRequest.status}
        ${httpRequest.responseText}`
          )
        );

      httpRequest.onload = () => {
        // A failing init request can still have a JSON body, e.g. Spring
        // Boot's default error response, which is no AppInitResponse
        const succeeded = httpRequest.status >= 200 && httpRequest.status < 300;
        const contentType = httpRequest.getResponseHeader('content-type');
        if (succeeded && contentType && contentType.indexOf('application/json') !== -1) {
          resolve(JSON.parse(httpRequest.responseText));
        } else {
          httpRequest.onerror();
        }
      };
      httpRequest.send();
    });
  }

  // Create shared connection state store and connection indicator
  private addConnectionIndicator() {
    // add connection indicator to DOM
    ConnectionIndicator.create();

    // Listen to browser online/offline events and update the loading indicator accordingly.
    // Note: if flow-client is loaded, it instead handles the state transitions.
    $wnd.addEventListener('online', () => {
      if (!this.isFlowClientLoaded()) {
        // Send an HTTP HEAD request for sw.js to verify server reachability.
        // We do not expect sw.js to be cached, so the request goes to the
        // server rather than being served from local cache.
        // Require network-level failure to revert the state to CONNECTION_LOST
        // (HTTP error code is ok since it still verifies server's presence).
        $wnd.Vaadin.connectionState.state = ConnectionState.RECONNECTING;
        const http = new XMLHttpRequest();
        http.open('HEAD', 'sw.js');
        http.onload = () => {
          $wnd.Vaadin.connectionState.state = ConnectionState.CONNECTED;
        };
        http.onerror = () => {
          $wnd.Vaadin.connectionState.state = ConnectionState.CONNECTION_LOST;
        };
        // Postpone request to reduce potential net::ERR_INTERNET_DISCONNECTED
        // errors that sometimes occurs even if browser says it is online
        setTimeout(() => http.send(), 50);
      }
    });
    $wnd.addEventListener('offline', () => {
      if (!this.isFlowClientLoaded()) {
        $wnd.Vaadin.connectionState.state = ConnectionState.CONNECTION_LOST;
      }
    });
  }

  private async offlineStubAction() {
    const offlineStub = document.createElement('iframe') as HTMLRouterContainer;
    const offlineStubPath = './offline-stub.html';
    offlineStub.setAttribute('src', offlineStubPath);
    offlineStub.setAttribute('style', 'width: 100%; height: 100%; border: 0');
    this.response = undefined;

    let onlineListener: ConnectionStateChangeListener | undefined;
    const removeOfflineStubAndOnlineListener = () => {
      if (onlineListener !== undefined) {
        $wnd.Vaadin.connectionState.removeStateChangeListener(onlineListener);
        onlineListener = undefined;
      }
    };

    offlineStub.onBeforeEnter = (ctx, _cmds, router) => {
      onlineListener = () => {
        if ($wnd.Vaadin.connectionState.online) {
          removeOfflineStubAndOnlineListener();
          router.render(ctx, false);
        }
      };
      $wnd.Vaadin.connectionState.addStateChangeListener(onlineListener);
    };
    offlineStub.onBeforeLeave = (_ctx, _cmds, _router) => {
      removeOfflineStubAndOnlineListener();
    };
    return offlineStub;
  }

  private isFlowClientLoaded(): boolean {
    return this.response !== undefined;
  }
}
