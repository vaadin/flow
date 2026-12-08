/*
 * Copyright 2000-2026 Vaadin Ltd.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */

// Atmosphere-wiring helpers migrated from AtmospherePushConnection.java.
//
// FragmentedMessage below is the TS port of the websocket
// message-fragmentation helper from AtmospherePushConnection.java (pure logic).
// The rest of AtmospherePushConnection is the Atmosphere library connection state
// machine (push/connect/disconnect/onMessage), which is library/network-bound.

import type { ConnectionStateHandler } from './ConnectionStateHandler';
import type { Registry } from '../Registry';
import { assert } from '../../assert';
import { stringify } from '../WidgetUtil';
import { parseJson } from './MessageHandler';
import { dispatchMessageEnd } from './VaadinServerMessage';
import type { ResourceLoadEvent, ResourceLoadListener } from '../ResourceRegistry';
import { addGetParameter } from '../../flow/shared/util/SharedUtil';
import type { Command } from '../Command';
import type { PushConnection } from './PushConnection';
import type { PushConnectionFactory } from './PushConnectionFactory';
import { Console } from '../Console';

// com.vaadin.flow.shared.communication.PushConstants
const WEBSOCKET_FRAGMENT_SIZE = 16384 / 4 - 1; // 4095
const MESSAGE_DELIMITER = '|';

// com.vaadin.flow.server.Constants / shared.ApplicationConstants
const PUSH_MAPPING = 'VAADIN/push';
const VAADIN_PUSH_JS = 'VAADIN/static/push/vaadinPush-min.js';
const VAADIN_PUSH_DEBUG_JS = 'VAADIN/static/push/vaadinPush.js';
const REQUEST_TYPE_PARAMETER = 'v-r';
const REQUEST_TYPE_PUSH = 'push';
const UI_ID_PARAMETER = 'v-uiId';
const PUSH_ID_PARAMETER = 'v-pushId';
// Makes the url of each attempt to return to the primary transport unique, as
// atmosphere.js unsubscribes connections by url.
const PUSH_ATTEMPT_PARAMETER = 'v-pushAttempt';

/**
 * Push parameter: how many milliseconds to wait, while on the fallback
 * transport, before trying the primary transport again. Zero or less disables
 * switching back.
 */
export const PRIMARY_TRANSPORT_RETRY_INTERVAL_KEY = 'primaryTransportRetryInterval';

// How long an attempt to return to the primary transport may take to open.
const PRIMARY_TRANSPORT_PROBE_TIMEOUT_MS = 10000;

// How long a push connection has to stay open before its loss no longer counts
// towards Atmosphere's websocket retries, so that a connection that keeps
// failing right after opening still falls back to the fallback transport.
const STABLE_CONNECTION_MS = 5 * 60 * 1000;

/**
 * Splits a message into websocket fragments of at most WEBSOCKET_FRAGMENT_SIZE
 * characters; the first fragment is prefixed with `<length><delimiter>` so the
 * receiver can reassemble it. Mirrors AtmospherePushConnection.FragmentedMessage.
 */
export class FragmentedMessage {
  readonly #message: string;

  #index = 0;

  /**
   * Creates a new instance based on the given message.
   *
   * @param message - the message to wrap
   */
  constructor(message: string) {
    this.#message = message;
  }

  /**
   * Checks if there is another fragment which can be retrieved using
   * {@link FragmentedMessage.getNextFragment} or if all fragments have been
   * retrieved.
   *
   * @returns true if there is another fragment to retrieve, false otherwise
   */
  hasNextFragment(): boolean {
    return this.#index < this.#message.length;
  }

  /**
   * Gets the following fragment and increments the internal fragment counter so the
   * following call to this method will return the following fragment. This method
   * should not be called if all fragments have been received ({@link FragmentedMessage.hasNextFragment}
   * returns false).
   *
   * @returns the next fragment
   */
  getNextFragment(): string {
    assert(this.hasNextFragment(), 'No fragments left');
    let result: string;
    if (this.#index === 0) {
      const header = `${this.#message.length}${MESSAGE_DELIMITER}`;
      const fragmentLength = WEBSOCKET_FRAGMENT_SIZE - header.length;
      result = header + this.#getFragment(0, fragmentLength);
      this.#index += fragmentLength;
    } else {
      result = this.#getFragment(this.#index, this.#index + WEBSOCKET_FRAGMENT_SIZE);
      this.#index += WEBSOCKET_FRAGMENT_SIZE;
    }
    return result;
  }

  #getFragment(begin: number, end: number): string {
    return this.#message.substring(begin, Math.min(this.#message.length, end));
  }
}

interface Atmosphere {
  subscribe: (config: unknown) => unknown;
  unsubscribeUrl: (url: string) => void;
}

// The Atmosphere connection callbacks, supplied from the Java side already
// wrapped in $entry (so uncaught exceptions reach GWT's handler). The
// getLastSeenServerSyncId value supplier is deliberately not $entry-wrapped, to
// mirror the original JSNI.
interface AtmosphereCallbacks {
  onOpen: (response: unknown) => void;
  onReopen: (response: unknown) => void;
  onMessage: (response: unknown) => void;
  onError: (response: unknown) => void;
  onTransportFailure: (reason: unknown, request: unknown) => void;
  onClose: (response: unknown) => void;
  onReconnect: (request: unknown, response: unknown) => void;
  onClientTimeout: (request: unknown) => void;
  getLastSeenServerSyncId: () => unknown;
}

function atmosphere(): Atmosphere | undefined {
  return (window as unknown as { vaadinPush?: { atmosphere?: Atmosphere } }).vaadinPush?.atmosphere;
}

/** Whether the Atmosphere push library is loaded. */
function isAtmosphereLoaded(): boolean {
  return !!atmosphere();
}

/** Pushes a message over the given Atmosphere socket. */
function doPush(socket: unknown, message: string): void {
  (socket as { push: (message: string) => void }).push(message);
}

/**
 * Resets the websocket error retry counter of the given Atmosphere socket.
 * atmosphere.js only resets it when the request is closed, so errors from
 * separate outages would otherwise add up until it permanently downgrades to
 * the fallback transport.
 */
function resetWebsocketErrorRetries(socket: unknown): void {
  const request = (socket as { request?: { curWebsocketErrorRetries?: number } } | null)?.request;
  if (request) {
    request.curWebsocketErrorRetries = 0;
  }
}

/** Sets properties of the live atmosphere.js request of the given socket. */
function updateRequest(socket: unknown, values: Record<string, unknown>): void {
  const request = (socket as { request?: Record<string, unknown> } | null)?.request;
  if (request) {
    Object.assign(request, values);
  }
}

/**
 * Closes the Atmosphere connection for the given url without telling the
 * server. Connections of one page share the Atmosphere tracking id, so the
 * close request of one would close whichever connection the server currently
 * holds under that id.
 */
function closeQuietly(socket: unknown, url: string): void {
  updateRequest(socket, { disableDisconnect: true });
  doDisconnect(url);
}

/** Unsubscribes the Atmosphere connection for the given url. */
function doDisconnect(url: string): void {
  // Java dereferences $wnd.vaadinPush.atmosphere unconditionally here: the
  // connection only reaches a disconnect after the library has loaded.
  atmosphere()!.unsubscribeUrl(url);
}

/**
 * Wires the connection url and callbacks onto the Atmosphere config and
 * subscribes, returning the resulting socket. The header value supplier is
 * read on every request, so it is wrapped in a function rather than assigned
 * once.
 */
function doConnect(uri: string, config: Record<string, unknown>, callbacks: AtmosphereCallbacks): unknown {
  config.url = uri;
  config.onOpen = callbacks.onOpen;
  config.onReopen = callbacks.onReopen;
  config.onMessage = callbacks.onMessage;
  config.onError = callbacks.onError;
  config.onTransportFailure = callbacks.onTransportFailure;
  config.onClose = callbacks.onClose;
  config.onReconnect = callbacks.onReconnect;
  config.onClientTimeout = callbacks.onClientTimeout;
  config.headers = {
    'X-Vaadin-LastSeenServerSyncId': (): unknown => callbacks.getLastSeenServerSyncId()
  };
  return atmosphere()!.subscribe(config);
}

// Connection states; mirrors AtmospherePushConnection.State.
const State = {
  CONNECT_PENDING: 'CONNECT_PENDING',
  CONNECTED: 'CONNECTED',
  DISCONNECT_PENDING: 'DISCONNECT_PENDING',
  DISCONNECTED: 'DISCONNECTED'
} as const;
type State = (typeof State)[keyof typeof State];

/** The atmosphere configuration/response key holding the transport name. */
export const TRANSPORT_KEY = 'transport';

/** An Atmosphere response object (the subset used here). atmosphere.js exposes
 * these as plain properties, not the getX() overlay methods GWT's JSNI wrapped
 * them in. */
interface AtmosphereResponse {
  [TRANSPORT_KEY]: string;
  responseBody: string;
}

/**
 * The default {@link PushConnection} implementation that uses Atmosphere for
 * handling the communication channel.
 *
 * Composes the Atmosphere-wiring helpers above and the FragmentedMessage
 * splitter.
 */
export class AtmospherePushConnection implements PushConnection {
  readonly #registry: Registry;

  #state: State = State.CONNECT_PENDING;

  readonly #config: Record<string, unknown>;

  #socket: unknown = null;

  #pushUri: string | null = null;

  #transport: string | null = null;

  #url = '';

  #pendingDisconnectCommand: Command | null = null;

  #connectedAt: number | null = null;

  // Identifies the connection in #socket; callbacks of replaced connections are
  // ignored.
  #token: object = {};

  // A connection over the primary transport opened while on the fallback one;
  // it replaces #socket once it opens.
  #probe: { token: object; uri: string; socket: unknown } | null = null;

  #primaryRetryTimer: ReturnType<typeof setTimeout> | null = null;

  #pushAttempt = 0;

  constructor(registry: Registry) {
    this.#registry = registry;
    registry.getUILifecycle().addHandler((event) => {
      if (event.getUiLifecycle().isTerminated()) {
        if (this.#state === State.DISCONNECT_PENDING || this.#state === State.DISCONNECTED) {
          return;
        }
        this.disconnect(() => {});
      }
    });

    this.#config = this.createConfig();
    // Always debug for now.
    this.#config.logLevel = 'debug';

    this.#registry
      .getPushConfiguration()
      .getParameters()
      .forEach((value, key) => {
        if (value.toLowerCase() === 'true' || value.toLowerCase() === 'false') {
          this.#config[key] = value.toLowerCase() === 'true';
        } else {
          this.#config[key] = value;
        }
      });

    this.#url = this.#computePushUrl();

    this.#runWhenAtmosphereLoaded(() => setTimeout(() => this.#connect(), 0));
  }

  #getConnectionStateHandler(): ConnectionStateHandler {
    return this.#registry.getConnectionStateHandler();
  }

  #buildPushUri(): string {
    let pushUrl = this.#registry.getURIResolver().resolveVaadinUri(this.#url) ?? this.#url;
    pushUrl = addGetParameter(pushUrl, REQUEST_TYPE_PARAMETER, REQUEST_TYPE_PUSH);
    pushUrl = addGetParameter(pushUrl, UI_ID_PARAMETER, this.#registry.getApplicationConfiguration().getUIId());

    const pushId = this.#registry.getMessageHandler().getPushId();
    if (pushId !== null) {
      pushUrl = addGetParameter(pushUrl, PUSH_ID_PARAMETER, pushId);
    }

    return pushUrl;
  }

  #connect(): void {
    Console.debug('Establishing push connection');
    this.#pushUri = this.#buildPushUri();
    this.#socket = doConnect(this.#pushUri, this.#config, this.#createCallbacks(this.#token));
  }

  /**
   * Creates the Atmosphere callbacks of one connection: the current one, or an
   * attempt to return to the primary transport.
   */
  #createCallbacks(token: object): AtmosphereCallbacks {
    const isCurrent = (): boolean => this.#token === token;
    const isProbe = (): boolean => this.#probe?.token === token;
    const probeFailed = (): void => {
      if (isProbe()) {
        this.#abortProbe();
      }
    };
    return {
      onOpen: (response) => {
        if (isProbe()) {
          this.#switchToProbe(response as AtmosphereResponse);
        } else if (isCurrent()) {
          this.onOpen(response as AtmosphereResponse);
        }
      },
      onReopen: (response) => {
        if (isCurrent()) {
          this.onReopen(response as AtmosphereResponse);
        }
      },
      onMessage: (response) => {
        if (isCurrent() || isProbe()) {
          this.onMessage(response as AtmosphereResponse);
        }
      },
      onError: (response) => {
        if (isCurrent()) {
          this.onError(response as AtmosphereResponse);
        } else {
          probeFailed();
        }
      },
      onTransportFailure: () => {
        if (isCurrent()) {
          this.onTransportFailure();
        } else {
          probeFailed();
        }
      },
      onClose: (response) => {
        if (isCurrent()) {
          this.onClose(response as AtmosphereResponse);
        } else {
          probeFailed();
        }
      },
      onReconnect: (request, response) => {
        if (isCurrent()) {
          this.onReconnect(request, response as AtmosphereResponse);
        }
      },
      onClientTimeout: (response) => {
        if (isCurrent()) {
          this.onClientTimeout(response as AtmosphereResponse);
        } else {
          probeFailed();
        }
      },
      getLastSeenServerSyncId: () => this.#registry.getMessageHandler().getLastSeenServerSyncId()
    };
  }

  /**
   * While connected over the fallback transport, schedules an attempt to
   * return to the primary transport.
   */
  #schedulePrimaryRetry(): void {
    const interval = Number(this.#config[PRIMARY_TRANSPORT_RETRY_INTERVAL_KEY]);
    if (
      this.#primaryRetryTimer !== null ||
      this.#probe !== null ||
      !(interval > 0) ||
      this.#transport === this.#config.transport
    ) {
      return;
    }
    this.#primaryRetryTimer = setTimeout(() => {
      this.#primaryRetryTimer = null;
      this.#probePrimaryTransport();
    }, interval);
  }

  /**
   * Opens a second connection over the primary transport next to the fallback
   * one. It neither reconnects nor falls back, so it either opens and replaces
   * the fallback connection or fails and is dropped.
   */
  #probePrimaryTransport(): void {
    if (this.#state !== State.CONNECTED || this.#transport === this.#config.transport) {
      return;
    }
    Console.debug(`Trying to switch the push connection back to ${String(this.#config.transport)}`);
    const token = {};
    this.#pushAttempt += 1;
    const uri = addGetParameter(this.#buildPushUri(), PUSH_ATTEMPT_PARAMETER, String(this.#pushAttempt));
    this.#probe = { token, uri, socket: null };
    const config = {
      ...this.#config,
      fallbackTransport: 'none',
      reconnect: false,
      maxWebsocketErrorRetries: 0,
      connectTimeout: PRIMARY_TRANSPORT_PROBE_TIMEOUT_MS,
      disableDisconnect: true
    };
    const socket = doConnect(uri, config, this.#createCallbacks(token));
    if (this.#probe?.token === token) {
      this.#probe.socket = socket;
    } else if (this.#token !== token) {
      // Failed while subscribing, before atmosphere.js registered it.
      closeQuietly(socket, uri);
    }
  }

  /**
   * Makes the opened primary transport connection the current one. The server
   * has already replaced the fallback connection with it.
   */
  #switchToProbe(response: AtmosphereResponse): void {
    const probe = this.#probe!;
    if (this.#state === State.DISCONNECTED) {
      this.#abortProbe();
      return;
    }
    this.#probe = null;
    const oldSocket = this.#socket;
    const oldUri = this.#pushUri!;
    this.#token = probe.token;
    this.#socket = probe.socket;
    this.#pushUri = probe.uri;
    // From now on it reconnects and falls back like the first connection.
    updateRequest(probe.socket, {
      fallbackTransport: this.#config.fallbackTransport,
      reconnect: this.#config.reconnect ?? true,
      maxWebsocketErrorRetries: this.#config.maxWebsocketErrorRetries,
      connectTimeout: this.#config.connectTimeout ?? -1,
      disableDisconnect: this.#config.disableDisconnect ?? false
    });
    closeQuietly(oldSocket, oldUri);
    this.#connectedAt = null;
    this.onOpen(response);
  }

  /** Drops a failed attempt to return to the primary transport and plans the next one. */
  #abortProbe(): void {
    this.#stopPrimaryRetry();
    this.#schedulePrimaryRetry();
  }

  /** Cancels a planned or running attempt to return to the primary transport. */
  #stopPrimaryRetry(): void {
    if (this.#primaryRetryTimer !== null) {
      clearTimeout(this.#primaryRetryTimer);
      this.#primaryRetryTimer = null;
    }
    const probe = this.#probe;
    if (probe !== null) {
      this.#probe = null;
      closeQuietly(probe.socket, probe.uri);
    }
  }

  #computePushUrl(): string {
    const pushConfiguration = this.#registry.getPushConfiguration();
    const applicationConfiguration = this.#registry.getApplicationConfiguration();
    const pushServletMapping = pushConfiguration.getPushServletMapping();

    if (pushServletMapping === null || pushServletMapping.trim() === '' || pushServletMapping === '/') {
      // Handle null, empty and "/" mapping using just default push mapping and
      // serviceUrl.
      let url = PUSH_MAPPING;
      // If a specific serviceUrl is defined, prepend pushUrl with it.
      let serviceUrl = applicationConfiguration.getServiceUrl();
      if (serviceUrl !== '.') {
        if (!serviceUrl.endsWith('/')) {
          serviceUrl += '/';
        }
        url = serviceUrl + url;
      }
      return url;
    }

    // Append the specific mapping directly to the context root URL.
    let mapping = pushServletMapping;
    const contextRootUrl = applicationConfiguration.getContextRootUrl();
    if (contextRootUrl.endsWith('/') && mapping.startsWith('/')) {
      mapping = mapping.substring(1);
    }
    return contextRootUrl + mapping + PUSH_MAPPING;
  }

  isActive(): boolean {
    return this.#state === State.CONNECT_PENDING || this.#state === State.CONNECTED;
  }

  isBidirectional(): boolean {
    if (this.#transport === null || this.#transport !== 'websocket') {
      // Not using websockets -> send XHRs.
      return false;
    }
    if (this.#registry.getPushConfiguration().isAlwaysXhrToServer()) {
      // The user has forced XHR.
      return false;
    }
    // CONNECT_PENDING still reports bidirectional: the message is delayed until
    // the connection is established, when bidirectionality is re-checked.
    return true;
  }

  push(message: Record<string, unknown>): void {
    if (!this.isBidirectional()) {
      throw new Error('This server to client push connection should not be used to send client to server messages');
    }
    if (this.#state === State.CONNECTED) {
      const messageJson = stringify(message);
      Console.debug(`Sending push (${this.#transport}) message to server: ${messageJson}`);
      if (this.#transport === 'websocket') {
        const fragmented = new FragmentedMessage(messageJson);
        while (fragmented.hasNextFragment()) {
          doPush(this.#socket, fragmented.getNextFragment());
        }
      } else {
        doPush(this.#socket, messageJson);
      }
      return;
    }
    if (this.#state === State.CONNECT_PENDING) {
      this.#getConnectionStateHandler().pushNotConnected(message);
      return;
    }
    throw new Error('Can not push after disconnecting');
  }

  protected getConfig(): Record<string, unknown> {
    return this.#config;
  }

  protected onReopen(response: AtmosphereResponse): void {
    Console.debug(`Push connection re-established using ${response.transport}`);
    this.onConnect(response);
  }

  protected onOpen(response: AtmosphereResponse): void {
    Console.debug(`Push connection established using ${response.transport}`);
    this.onConnect(response);
  }

  /**
   * Called whenever a server push connection is established (or re-established).
   *
   * @param response - the response
   */
  protected onConnect(response: AtmosphereResponse): void {
    this.#transport = response.transport;
    this.#connectedAt ??= Date.now();
    switch (this.#state) {
      case State.CONNECT_PENDING:
        this.#state = State.CONNECTED;
        this.#getConnectionStateHandler().pushOk(this);
        break;
      case State.DISCONNECT_PENDING:
        // Connected so the pending disconnect can actually close the connection.
        this.#state = State.CONNECTED;
        assert(this.#pendingDisconnectCommand !== null, 'No pending disconnect command');
        this.disconnect(this.#pendingDisconnectCommand!);
        break;
      case State.CONNECTED:
        // Some browsers open the same connection multiple times; ignore.
        break;
      default:
        throw new Error(`Got onOpen event when connection state is ${this.#state}. This should never happen.`);
    }
    this.#schedulePrimaryRetry();
  }

  disconnect(command: Command): void {
    // Java asserts command != null; the parameter is non-nullable here, so the
    // check is unreachable and dropped.
    this.#stopPrimaryRetry();
    switch (this.#state) {
      case State.CONNECT_PENDING:
        // Let the connection callback initiate the disconnect once connected.
        this.#state = State.DISCONNECT_PENDING;
        this.#pendingDisconnectCommand = command;
        break;
      case State.CONNECTED:
        // Normal disconnect
        Console.debug('Closing push connection');
        doDisconnect(this.#pushUri!);
        this.#state = State.DISCONNECTED;
        command();
        break;
      default:
        throw new Error('Can not disconnect more than once');
    }
  }

  /**
   * Called whenever a message is received by Atmosphere.
   *
   * @param response - the Atmosphere response object, which contains the message
   */
  protected onMessage(response: AtmosphereResponse): void {
    const message = response.responseBody;
    const serverMessage = this.#registry.getMessageHandler().announceMessage();
    const json = parseJson(message);
    if (json === null) {
      // Invalid JSON string
      dispatchMessageEnd(serverMessage, 'discarded');
      this.#getConnectionStateHandler().pushInvalidContent(this, message);
    } else {
      Console.debug(`Received push (${this.getTransportType()}) message: ${message}`);
      this.#registry.getMessageHandler().handleMessage(json, serverMessage);
    }
  }

  protected onTransportFailure(): void {
    Console.warn('Push connection using the primary method failed. Trying the fallback transport.');
  }

  /**
   * Called if the push connection fails.
   *
   * Atmosphere will automatically retry the connection until successful.
   *
   * @param response - the Atmosphere response for the failed connection
   */
  protected onError(response: AtmosphereResponse): void {
    this.#stopPrimaryRetry();
    this.#state = State.DISCONNECTED;
    this.#getConnectionStateHandler().pushError(this, response);
  }

  /**
   * Called when the push connection has been closed.
   *
   * This does not necessarily indicate an error and Atmosphere might try to
   * reconnect or downgrade to the fallback transport automatically.
   *
   * @param response - the Atmosphere response which was closed
   */
  protected onClose(response: AtmosphereResponse): void {
    // Atmosphere counts the websocket error of this close only after the
    // callback, so a connection that has been stable starts a fresh count.
    if (this.#connectedAt !== null && Date.now() - this.#connectedAt >= STABLE_CONNECTION_MS) {
      resetWebsocketErrorRetries(this.#socket);
    }
    this.#connectedAt = null;
    this.#state = State.CONNECT_PENDING;
    this.#getConnectionStateHandler().pushClosed(this, response);
  }

  /**
   * Called when the Atmosphere client side timeout occurs.
   *
   * The connection will be closed at this point and reconnect will not happen
   * automatically.
   *
   * @param response - the Atmosphere response which was used when the timeout
   *          occurred
   */
  protected onClientTimeout(response: AtmosphereResponse): void {
    this.#stopPrimaryRetry();
    this.#state = State.DISCONNECTED;
    this.#getConnectionStateHandler().pushClientTimeout(this, response);
  }

  /**
   * Called when the push connection has lost the connection to the server and
   * will proceed to try to re-establish the connection.
   *
   * @param _request - the Atmosphere request
   * @param _response - the Atmosphere response
   */
  protected onReconnect(_request: unknown, _response: AtmosphereResponse): void {
    if (this.#state === State.CONNECTED) {
      this.#state = State.CONNECT_PENDING;
    }
    this.#getConnectionStateHandler().pushReconnectPending(this);
  }

  /**
   * Creates the default Atmosphere configuration object.
   *
   * @returns the Atmosphere configuration object
   */
  protected createConfig(): Record<string, unknown> {
    return {
      transport: 'websocket',
      maxStreamingLength: 1000000,
      fallbackTransport: 'long-polling',
      contentType: 'application/json; charset=UTF-8',
      reconnectInterval: 5000,
      withCredentials: true,
      maxWebsocketErrorRetries: 12,
      timeout: -1,
      maxReconnectOnClose: 10000000,
      trackMessageLength: true,
      enableProtocol: true,
      handleOnlineOffline: false,
      executeCallbackBeforeReconnect: true,
      [PRIMARY_TRANSPORT_RETRY_INTERVAL_KEY]: 30000,
      messageDelimiter: String.fromCharCode(MESSAGE_DELIMITER.charCodeAt(0))
    };
  }

  #runWhenAtmosphereLoaded(command: Command): void {
    if (isAtmosphereLoaded()) {
      command();
      return;
    }
    const pushJs = this.#registry.getApplicationConfiguration().isProductionMode()
      ? VAADIN_PUSH_JS
      : VAADIN_PUSH_DEBUG_JS;
    const pushScriptUrl = this.#registry.getApplicationConfiguration().getServiceUrl() + pushJs;
    Console.debug(`Loading ${pushJs}`);
    const listener: ResourceLoadListener = {
      onLoad: (event: ResourceLoadEvent) => {
        if (isAtmosphereLoaded()) {
          Console.debug(`${pushJs} loaded`);
          command();
        } else {
          // ResourceLoader assumes bootstrap's vaadinPush.js load succeeded even
          // if it failed (#11673).
          listener.onError(event);
        }
      },
      onError: (event: ResourceLoadEvent) => {
        this.#getConnectionStateHandler().pushScriptLoadError(event.getResourceData());
      }
    };
    this.#registry.getResourceLoader().loadScript(pushScriptUrl, listener);
  }

  getTransportType(): string | null {
    return this.#transport;
  }
}

/** The default {@link PushConnectionFactory}: creates an AtmospherePushConnection. */
export const atmospherePushConnectionFactory: PushConnectionFactory = (registry: unknown): PushConnection =>
  new AtmospherePushConnection(registry as Registry);
