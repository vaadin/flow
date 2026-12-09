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

// Implementations migrated from MessageHandler.java.
//
// The MessageHandler class below is the TS port of the rest of
// MessageHandler.java: it handles incoming UIDL messages in server-sync-id order
// (queueing out-of-order / locked messages), then applies each (constants ->
// ConstantPool, changes -> TreeChangeProcessor, executeJs, dependency loading,
// session-expired/error handling). It composes the ported MessageOrdering
// (PendingMessageQueue), TreeChangeProcessor, Reactive,
// EagerDependencyTracker, and the helpers above; everything else is a
// Registry contract. Beyond the Java version, it tracks the handling of each
// message as a VaadinServerMessage that page scripts can follow through the
// client events.

import type { ConstantPool } from '../flow/ConstantPool';
import type { StateNode } from '../flow/StateNode';
import type { Registry } from '../Registry';
import type { Command } from '../Command';
import type { EventRemover } from '../../EventRemover';
import { getScheduler } from '../TrackingScheduler';
import {
  getRelativeTimeMillis,
  getRelativeTimeString,
  isEnabled,
  logBootstrapTimings,
  logTimings,
  reset as resetProfiler
} from '../Profiler';
import { redirect } from '../WidgetUtil';
import type { Dependency, LoadMode } from '../DependencyLoader';
import type { ValueMap } from '../ValueMap';
import { getServerId, isResynchronize, PendingMessageQueue, UNDEFINED_SYNC_ID } from './MessageOrdering';
import { ResynchronizationState } from './MessageSender';
import {
  endEagerDependencyLoading,
  runWhenEagerDependenciesLoaded,
  startEagerDependencyLoading
} from '../EagerDependencyTracker';
import { loadModulesOf } from '../flow/util/DeclaredJavaScript';
import { JsonConstants } from '../../flow/shared/JsonConstants';
import { Reactive } from '../flow/reactive/Reactive';
import { processChanges as applyTreeChanges } from '../flow/TreeChangeProcessor';
import { UIState } from '../UILifecycle';
import { Console } from '../Console';
import { dispatchResponse, type VaadinRequest } from './VaadinRequest';
import {
  dispatchMessageEnd,
  dispatchParsed,
  dispatchStart,
  VaadinServerMessage,
  type VaadinServerMessageOutcome
} from './VaadinServerMessage';

/** Removes the link and style elements with the given dependency id. */
function removeStylesheetByIdFromDom(dependencyId: string): void {
  const elements = document.querySelectorAll(`link[data-id="${dependencyId}"], style[data-id="${dependencyId}"]`);
  for (const element of Array.from(elements)) {
    element.remove();
  }
}

/** Invokes the element's afterServerUpdate callback if it defines one. */
function callAfterServerUpdates(node: Node): void {
  const target = node as unknown as { afterServerUpdate?: () => void };
  if (node && target.afterServerUpdate) {
    target.afterServerUpdate();
  }
}

/** Milliseconds from the navigation response start to now, or -1 if unknown. */
function calculateBootstrapTime(): number {
  const perf = window.performance as (Performance & { timing?: { responseStart: number } }) | undefined;
  if (perf && perf.timing) {
    return Date.now() - perf.timing.responseStart;
  }
  return -1;
}

function parseJSONResponse(jsonText: string): ValueMap {
  return JSON.parse(jsonText) as ValueMap;
}

/** The navigation fetchStart timestamp, or 0 if unknown. */
function getFetchStartTime(): number {
  const perf = window.performance as (Performance & { timing?: { fetchStart?: number } }) | undefined;
  if (perf && perf.timing && perf.timing.fetchStart) {
    return perf.timing.fetchStart;
  }
  return 0;
}

// com.vaadin.flow.shared.ApplicationConstants / JsonConstants
const CSRF_TOKEN_DEFAULT_VALUE = 'init';
const CLIENT_TO_SERVER_ID = 'clientId';
const UIDL_SECURITY_TOKEN_ID = 'Vaadin-Security-Key';
const UIDL_PUSH_ID = 'Vaadin-Push-ID';
const UIDL_KEY_EXECUTE = 'execute';
const META_SESSION_EXPIRED = 'sessionExpired';
const META_ASYNC = 'async';
const META_VIEW_TRANSITION = 'viewTransition';
const META_APP_ERROR = 'appError';

const SESSION_EXPIRED_HANDLING_DELAY = 250;

/**
 * A MessageHandler is responsible for handling all incoming messages (JSON)
 * from the server (state changes, RPCs and other updates) and ensuring that the
 * connectors are updated accordingly.
 */
export class MessageHandler {
  readonly #registry: Registry;

  // Locks; while non-empty, response handling is suspended.
  readonly #responseHandlingLocks = new Set<object>();

  // The server-sync-id ordering state + the queue of pending messages.
  readonly #ordering = new PendingMessageQueue();

  #csrfToken = CSRF_TOKEN_DEFAULT_VALUE;

  #pushId: string | null = null;

  #bootstrapTime = 0;

  // Profiling timings (ms), exposed via getProfilingData / client.getProfilingData.
  protected lastProcessingTime = 0;

  protected totalProcessingTime = 0;

  #serverTimingInfo: number[] | null = null;

  #initialMessageHandled = false;

  #forceHandleMessage: ReturnType<typeof setTimeout> | null = null;

  #nextResponseSessionExpiredHandler: Command | null = null;

  // The tracking of each message announced through announceMessage, by the
  // parsed message.
  readonly #messages = new WeakMap<ValueMap, VaadinServerMessage>();

  #uiLifecycleRegistration: EventRemover | null = null;

  /**
   * Creates a new instance connected to the given registry.
   *
   * @param registry - the global registry
   */
  constructor(registry: Registry) {
    this.#registry = registry;
    this.#listenToUILifecycle();
    // A reset replaces the UI lifecycle, e.g. after an exported web component
    // resynchronizes its session.
    registry.addResetListener(() => this.#listenToUILifecycle());
  }

  #listenToUILifecycle(): void {
    this.#uiLifecycleRegistration?.remove();
    this.#uiLifecycleRegistration = this.#registry.getUILifecycle().addHandler((event) => {
      if (event.getUiLifecycle().isTerminated()) {
        // Nothing waiting for its turn is handled after the application stops.
        this.#ordering.clear().forEach((json) => this.#endMessage(json, 'discarded'));
      }
    });
  }

  /**
   * Announces a message whose raw data has just arrived from the server, before
   * it is parsed. The caller passes it on to {@link MessageHandler.handleMessage}
   * once parsed, or ends it as discarded if parsing fails.
   *
   * @returns the message, announced on the client events
   */
  announceMessage(): VaadinServerMessage {
    const message = new VaadinServerMessage();
    this.#registry.getClientEvents().dispatchEvent(new CustomEvent('vaadin-server-message', { detail: message }));
    return message;
  }

  #resetForceHandleTimer(): void {
    if (this.#forceHandleMessage !== null) {
      clearTimeout(this.#forceHandleMessage);
      this.#forceHandleMessage = null;
    }
  }

  /**
   * Handles a received UIDL JSON text, parsing it, and passing it on to the
   * appropriate handlers, while logging timing information.
   *
   * @param json - The JSON to handle
   * @param message - the message announced for the JSON through
   *          {@link MessageHandler.announceMessage}, or `null` for JSON that was
   *          not announced, such as the initial UIDL embedded in the page
   * @param payload - the payload whose XHR the JSON replies to, or `null` if the
   *          JSON arrived over push or was not received at all
   */
  handleMessage(
    json: ValueMap,
    message: VaadinServerMessage | null = null,
    payload: Record<string, unknown> | null = null
  ): void {
    if (message !== null) {
      this.#messages.set(json, message);
      this.#identifyMessage(json, message, payload);
    }

    if (getServerId(json) === -1) {
      const meta = json.meta as ValueMap | undefined;
      // Log the error only if session didn't expire.
      if (!meta || !(META_SESSION_EXPIRED in meta)) {
        Console.error(
          "Response didn't contain a server id. " +
            'Please verify that the server is up-to-date and that the response data has not been modified in transmission.'
        );
      }
    }

    let state = this.#registry.getUILifecycle().getState();
    if (state === UIState.INITIALIZING) {
      // Application is starting up for the first time
      state = UIState.RUNNING;
      this.#registry.getUILifecycle().setState(state);
    }
    if (state === UIState.RUNNING) {
      this.handleJSON(json);
    } else {
      Console.warn('Ignored received message because application has already been stopped');
      this.#endMessage(json, 'discarded');
      // The request it replies to still has to end, or the client stays
      // active for good.
      this.#endRequestIfResponse(json);
    }
  }

  // Tells the message which request it replies to, and the request that it
  // has been replied to.
  #identifyMessage(json: ValueMap, message: VaadinServerMessage, payload: Record<string, unknown> | null): void {
    let request: VaadinRequest | undefined;
    if (this.#isResponse(json)) {
      const messageSender = this.#registry.getMessageSender();
      request =
        payload !== null
          ? messageSender.getRequest(payload)
          : messageSender.findRequest(json[CLIENT_TO_SERVER_ID] as number | undefined);
    }
    dispatchParsed(message, request);
    if (request) {
      // A reply with an application error is what the server sends when it
      // refuses the request, e.g. for a bad security key or a message id out
      // of sync, or fails to process it.
      const meta = json.meta as ValueMap | undefined;
      const refused = meta && (META_SESSION_EXPIRED in meta || META_APP_ERROR in meta);
      dispatchResponse(request, refused ? 'rejected' : 'acknowledged');
    }
  }

  #startMessage(json: ValueMap): void {
    const message = this.#messages.get(json);
    if (message) {
      dispatchStart(message);
    }
  }

  #endMessage(json: ValueMap, outcome: VaadinServerMessageOutcome): void {
    const message = this.#messages.get(json);
    if (message) {
      dispatchMessageEnd(message, outcome);
    }
  }

  protected handleJSON(valueMap: ValueMap): void {
    try {
      this.#handleJSON(valueMap);
    } catch (e) {
      // Ends the message unless it already ended, for example as failed by
      // #processMessage.
      this.#endMessage(valueMap, 'failed');
      throw e;
    }
  }

  #handleJSON(valueMap: ValueMap): void {
    const serverId = getServerId(valueMap);
    const hasResynchronize = isResynchronize(valueMap);

    // Before anything decides what to do with the message, since what an
    // invocation of it runs is a constant of it, and that decides whether a
    // forced reload is what arrived. A message read more than once - queued
    // and handled later, or re-sent by the server - carries the constants it
    // carried before, which the pool takes as the values it already holds.
    if ('constants' in valueMap) {
      this.#registry.getConstantPool().importFromJson(valueMap.constants as Record<string, unknown>);
    }

    if (
      !hasResynchronize &&
      this.#registry.getMessageSender().getResynchronizationState() === ResynchronizationState.WAITING_FOR_RESPONSE
    ) {
      if (UIDL_KEY_EXECUTE in valueMap) {
        const commands = valueMap[UIDL_KEY_EXECUTE] as unknown[][];
        for (const command of commands) {
          if (resolveWhatRuns(command, this.#registry.getConstantPool()) === 'window.location.reload();') {
            Console.warn('Executing forced page reload while a resync request is ongoing.');
            // The reload is how the message is handled, so it starts here
            // like any other applied message.
            this.#startMessage(valueMap);
            window.location.reload();
            this.#endMessage(valueMap, 'applied');
            return;
          }
        }
      }
      // A resync is in progress (WAITING_FOR_RESPONSE state). The incoming
      // message could have been generated by a background thread during the
      // server-side resync process and pushed to the client, so it's a
      // potentially valid message that should be processed after
      // resynchronization completes. We queue this message now and will handle it
      // later.
      // Note: If its id is older than the resync request, it will be discarded
      // during subsequent processing.
      Console.warn('Queueing message from the server as a resync request is ongoing.');
      this.#ordering.push(valueMap);
      return;
    }

    this.#registry.getMessageSender().clearResynchronizationState();

    if (hasResynchronize && !this.#ordering.isNextExpectedMessage(serverId)) {
      // Resynchronize request. We must remove any old pending messages and
      // ensure this is handled next. Otherwise we would keep waiting for an
      // older message forever (if this is triggered by forceMessageHandling).
      Console.debug(
        `Received resync message with id ${serverId} while waiting for ${this.#ordering.getExpectedServerId()}`
      );
      this.#ordering.setLastSeenServerSyncId(serverId - 1);
      this.#ordering.removeOld().forEach((json) => this.#endMessage(json, 'discarded'));
    }

    const locked = this.#responseHandlingLocks.size > 0;
    // Cannot or should not handle this message right now, either because of
    // locks or because it's an out-of-order message.
    if (locked || !this.#ordering.isNextExpectedMessage(serverId)) {
      if (locked) {
        // Some component is doing something that can't be interrupted (e.g. an
        // animation that should be smooth).
        Console.debug('Postponing UIDL handling due to lock...');
      } else {
        // Unexpected server id
        if (this.#ordering.isAlreadySeen(serverId)) {
          // Why is the server re-sending an old package? Ignore it
          Console.warn(`Received message with server id ${serverId} but have already seen a newer one. Ignoring it`);
          this.#endMessage(valueMap, 'discarded');
          this.#endRequestIfResponse(valueMap);
          return;
        }
        // We are waiting for an earlier message...
        Console.debug(
          `Received message with server id ${serverId} but expected ${this.#ordering.getExpectedServerId()}. ` +
            'Postponing handling until the missing message(s) have been received'
        );
      }
      // Enqueue the UIDL message for later processing.
      this.#ordering.push(valueMap);
      if (this.#forceHandleMessage === null) {
        const timeout = this.#registry.getApplicationConfiguration().getMaxMessageSuspendTimeout();
        this.#forceHandleMessage = setTimeout(() => this.#forceMessageHandling(), timeout);
      }
      return;
    }

    if (hasResynchronize) {
      // Unregister all nodes and rebuild the state tree.
      this.#registry.getStateTree().prepareForResync();
    }

    const lock = {};
    this.suspendReponseHandling(lock);

    Console.debug('Handling message from server');
    this.#startMessage(valueMap);
    // Client id must be updated before server id (a server-id update can trigger
    // a resync that must use the updated client id).
    if (CLIENT_TO_SERVER_ID in valueMap) {
      this.#registry
        .getMessageSender()
        .setClientToServerMessageId(valueMap[CLIENT_TO_SERVER_ID] as number, hasResynchronize);
    }
    if (serverId !== -1) {
      this.#ordering.setLastSeenServerSyncId(serverId);
    }

    if ('redirect' in valueMap) {
      const url = (valueMap.redirect as ValueMap).url as string;
      Console.debug(`redirecting to ${url}`);
      redirect(url);
      this.#endMessage(valueMap, 'applied');
      return;
    }
    if (UIDL_SECURITY_TOKEN_ID in valueMap) {
      this.#csrfToken = valueMap[UIDL_SECURITY_TOKEN_ID] as string;
    }
    if (UIDL_PUSH_ID in valueMap) {
      this.#pushId = valueMap[UIDL_PUSH_ID] as string;
    }

    // Before the dependencies, and not with the rest of the message: a round
    // trip that removes a stylesheet and adds the same URL back carries both,
    // and the resource loader dedupes by URL, so the add would be dropped as a
    // duplicate of the sheet this message removes and the page would end up
    // with neither.
    if ('stylesheetRemovals' in valueMap) {
      this.#processStylesheetRemovals(valueMap.stylesheetRemovals as string[] | null);
    }

    this.#handleDependencies(valueMap);
    this.#loadDeclaredModules(valueMap);

    runWhenEagerDependenciesLoaded(() => this.#processMessage(valueMap, lock));
  }

  #handleDependencies(inputJson: ValueMap): void {
    Console.debug('Handling dependencies');
    const dependencies = new Map<LoadMode, Dependency[]>();
    for (const loadMode of ['INLINE', 'EAGER', 'LAZY'] as LoadMode[]) {
      if (loadMode in inputJson) {
        dependencies.set(loadMode, inputJson[loadMode] as Dependency[]);
      }
    }
    if (dependencies.size > 0) {
      this.#registry.getDependencyLoader().loadDependencies(dependencies);
    }
  }

  /**
   * Starts loading the modules that the declared JavaScript the message calls
   * imports and that are not loaded yet. The message is handled once they have
   * loaded, as it is once its eager dependencies have, so a call takes its
   * modules without waiting and runs in the order of the calls.
   *
   * @param valueMap - the message payload
   */
  #loadDeclaredModules(valueMap: ValueMap): void {
    if (!(UIDL_KEY_EXECUTE in valueMap)) {
      return;
    }
    for (const invocation of valueMap[UIDL_KEY_EXECUTE] as unknown[][]) {
      const whatRuns = resolveWhatRuns(invocation, this.#registry.getConstantPool());
      if (whatRuns === null || typeof whatRuns !== 'object') {
        continue;
      }
      const functionId = (whatRuns as Record<string, unknown>)[JsonConstants.UIDL_KEY_JS_FUNCTION];
      if (typeof functionId !== 'string') {
        continue;
      }
      for (const loading of loadModulesOf(functionId)) {
        startEagerDependencyLoading();
        void loading.finally(endEagerDependencyLoading);
      }
    }
  }

  /**
   * Performs the actual processing of a server message when all dependencies
   * have been loaded.
   *
   * @param valueMap - the message payload
   * @param lock - the lock object for this response
   */
  #processMessage(valueMap: ValueMap, lock: object): void {
    // Java asserts this, and its assertions are stripped from production. Here it
    // stays a warning: processing is deferred until the message's eager
    // dependencies load, and forceMessageHandling can clear the response locks
    // and handle a newer message meanwhile, which advances the last seen id. Java
    // then continues out of order and recovers, so throwing would be worse than
    // the behaviour being ported.
    const serverId = getServerId(valueMap);
    if (serverId !== UNDEFINED_SYNC_ID && serverId !== this.getLastSeenServerSyncId()) {
      Console.warn(`Processing message ${serverId} after the last seen id moved to ${this.getLastSeenServerSyncId()}`);
    }

    const start = performance.now();
    if ('timings' in valueMap) {
      this.#serverTimingInfo = valueMap.timings as number[];
    }
    // Tracked as scheduled work until applied. This keeps the client active
    // (e.g. for TestBench's waitForVaadin) while a view transition waits to
    // run the update. A pushed message has no request that would do it.
    const workDone = getScheduler().trackWork();
    let applied = false;
    const apply = () => {
      // Runs once, also if the view transition fallback runs it after the
      // browser has already queued it as the update callback
      if (applied) {
        return;
      }
      applied = true;
      try {
        this.#applyChanges(valueMap, lock, start);
      } finally {
        workDone();
      }
    };
    const meta = valueMap.meta as ValueMap | undefined;
    if (meta?.[META_VIEW_TRANSITION] && typeof document.startViewTransition === 'function') {
      this.#runInViewTransition(apply);
    } else {
      apply();
    }
  }

  /**
   * Runs the update inside a view transition.
   *
   * The browser runs the update callback asynchronously, after taking a
   * snapshot of the current DOM. The update applies the tree changes, not only
   * the flush, because some of them (e.g. visibility) update the DOM right
   * away. Ending the request waits for it too, so the response lock stays held
   * until the DOM is updated.
   *
   * @param update - the update to run, which finishes processing the message
   *          itself, also when it throws, and does nothing when run again
   */
  #runInViewTransition(update: () => void): void {
    try {
      const transition = document.startViewTransition(update);
      // ready rejects when the browser skips the animation (e.g. hidden tab,
      // or another transition starting); the changes are still applied, so
      // that is not an error. finished only rejects when the update failed:
      // the browser swallows what the update callback throws, so report it
      // like an error thrown without a transition would be.
      transition.ready.catch(() => {});
      transition.updateCallbackDone.catch(() => {});
      transition.finished.catch((e: unknown) => Console.reportStacktrace(e));
    } catch (e) {
      // Apply the changes without a transition rather than lose them
      Console.reportStacktrace(e);
      update();
    }
  }

  /**
   * Applies the tree changes of a message, propagates them to the DOM and
   * handles its metadata.
   *
   * @param valueMap - the message payload
   * @param lock - the lock object for this response
   * @param start - the time processing of the message started
   */
  #applyChanges(valueMap: ValueMap, lock: object, start: number): void {
    let applied = false;
    try {
      const processUidlStart = performance.now();
      if ('changes' in valueMap) {
        this.#processChanges(valueMap);
      }
      if (UIDL_KEY_EXECUTE in valueMap) {
        // Invoke JS only after all tree changes and post-flush listeners added
        // during message processing (hence the doubly-nested post-flush).
        Reactive.addPostFlushListener(() =>
          Reactive.addPostFlushListener(() =>
            this.#registry.getExecuteJavaScriptProcessor().execute(valueMap[UIDL_KEY_EXECUTE] as unknown[][])
          )
        );
      }

      Console.debug(`handleUIDLMessage: ${Math.round(performance.now() - processUidlStart)} ms`);

      Reactive.flush();

      const meta = valueMap.meta as ValueMap | undefined;
      if (meta) {
        if (META_SESSION_EXPIRED in meta) {
          if (this.#nextResponseSessionExpiredHandler !== null) {
            this.#nextResponseSessionExpiredHandler();
          } else if (this.#registry.getUILifecycle().getState() !== UIState.TERMINATED) {
            this.#registry.getUILifecycle().setState(UIState.TERMINATED);
            // Delay so a pending redirect/reload is not cancelled.
            setTimeout(
              () => this.#registry.getSystemErrorHandler().handleSessionExpiredError(null),
              SESSION_EXPIRED_HANDLING_DELAY
            );
          }
        } else if (META_APP_ERROR in meta && this.#registry.getUILifecycle().getState() !== UIState.TERMINATED) {
          const error = meta[META_APP_ERROR] as ValueMap;
          this.#registry
            .getSystemErrorHandler()
            .handleUnrecoverableError(
              error.caption as string,
              error.message as string,
              error.details as string,
              error.url as string,
              error.querySelector as string | null
            );
          this.#registry.getUILifecycle().setState(UIState.TERMINATED);
        }
      }
      this.#nextResponseSessionExpiredHandler = null;
      applied = true;
    } finally {
      this.#finishProcessing(valueMap, lock, start, applied);
    }
  }

  /**
   * Completes the processing of a message: records timings, ends the request
   * and releases the response lock.
   *
   * @param valueMap - the message payload
   * @param lock - the lock object for this response
   * @param start - the time processing of the message started
   * @param applied - whether the changes of the message were applied
   */
  #finishProcessing(valueMap: ValueMap, lock: object, start: number, applied: boolean): void {
    // Mark the initial UIDL handled and end the request unconditionally so the UI
    // settles (ApplicationConnection.isActive returns false) even if applying
    // the message threw. In GWT the equivalent work ran inside $entry, so an
    // uncaught error never left the client perpetually "active"; here we
    // guarantee the same by not gating these on successful processing.
    this.lastProcessingTime = Math.round(performance.now() - start);
    this.totalProcessingTime += this.lastProcessingTime;
    if (!this.#initialMessageHandled) {
      this.#initialMessageHandled = true;

      const fetchStart = getFetchStartTime();
      if (fetchStart !== 0) {
        const time = Math.round(Date.now() - fetchStart);
        Console.debug(`First response processed ${time} ms after fetchStart`);
      }

      this.#bootstrapTime = calculateBootstrapTime();
      if (isEnabled() && this.#bootstrapTime !== -1) {
        logBootstrapTimings();
      }
    }

    Console.debug(` Processing time was ${this.lastProcessingTime}ms`);

    this.#endMessage(valueMap, applied ? 'applied' : 'failed');
    this.#endRequestIfResponse(valueMap);
    this.resumeResponseHandling(lock);

    if (isEnabled()) {
      getScheduler().scheduleDeferred(() => {
        logTimings();
        resetProfiler();
      });
    }
  }

  #processStylesheetRemovals(removals: string[] | null): void {
    if (removals === null || removals.length === 0) {
      return;
    }

    Console.debug(`Processing ${removals.length} stylesheet removals`);

    for (const dependencyId of removals) {
      this.#removeStylesheetById(dependencyId);
    }
  }

  #removeStylesheetById(dependencyId: string): void {
    removeStylesheetByIdFromDom(dependencyId);
    this.#registry.getResourceLoader().clearLoadedResourceById(dependencyId);
  }

  #processChanges(json: ValueMap): void {
    const tree = this.#registry.getStateTree();
    // Error/meta responses (e.g. an unrecoverable error) carry "changes":{} — an
    // empty object, not an array. GWT's JsonArray.length() treated that as zero
    // changes; here a non-array would make `for...of` throw and abort before the
    // meta.appError handling runs, so coerce it to an empty list.
    const changes = Array.isArray(json.changes) ? (json.changes as Array<Record<string, unknown>>) : [];
    // The StateTree satisfies TreeChangeProcessor's contract.
    const updatedNodes = applyTreeChanges(tree, changes);

    if (!this.#registry.getApplicationConfiguration().isProductionMode()) {
      try {
        Console.debug('StateTree after applying changes:');
        Console.debug(tree.getRootNode().getDebugJson());
      } catch (e) {
        Console.error('Failed to log state tree');
        Console.error(e);
      }
    }

    Reactive.addPostFlushListener(() =>
      // Through the tracking scheduler, as Scheduler.get().scheduleDeferred is,
      // so the pending callbacks keep the application active.
      getScheduler().scheduleDeferred(() => updatedNodes.forEach((node) => this.#afterServerUpdates(node)))
    );
  }

  #afterServerUpdates(node: StateNode): void {
    if (!node.isUnregistered()) {
      const domNode = node.getDomNode();
      if (domNode) {
        callAfterServerUpdates(domNode);
      }
    }
  }

  #endRequestIfResponse(json: ValueMap): void {
    // End the request if the received message was a response, not sent
    // asynchronously.
    if (this.#isResponse(json)) {
      const requestResponseTracker = this.#registry.getRequestResponseTracker();
      if (requestResponseTracker.hasActiveRequest()) {
        requestResponseTracker.endRequest();
      } else {
        // No request to end, e.g. a duplicate of a response that already ended
        // it. endRequest would throw for that.
        Console.debug('Received a response while no request is active, ignoring it');
      }
      this.#registry.getLoadingIndicatorStateHandler().stopLoading();
    }
  }

  #isResponse(json: ValueMap): boolean {
    const meta = json.meta as ValueMap | undefined;
    return !meta || !(META_ASYNC in meta);
  }

  #forceMessageHandling(): void {
    this.#forceHandleMessage = null;
    if (this.#responseHandlingLocks.size > 0) {
      // Lock which was never released -> bug in the locker, or things just too
      // slow
      Console.warn('WARNING: response handling was never resumed, forcibly removing locks...');
      this.#responseHandlingLocks.clear();
    } else {
      // Waited for an out-of-order message which never arrived. Do one final
      // check and resynchronize if the message is not there; the final check is
      // only a precaution, as this timer should have been cancelled if the
      // message had arrived.
      Console.warn(`Gave up waiting for message ${this.#ordering.getExpectedServerId()} from the server`);
    }
    if (!this.#handlePendingMessages() && !this.#ordering.isEmpty()) {
      // There are messages but the next id was not found, likely it has been
      // lost. Drop pending messages and resynchronize.
      this.#ordering.clear().forEach((json) => this.#endMessage(json, 'discarded'));
      // Inform the message sender that resynchronize is desired already, since
      // endRequest may already send out a next request.
      this.#registry.getMessageSender().requestResynchronize();
      // Clear the previous request if it exists.
      if (this.#registry.getRequestResponseTracker().hasActiveRequest()) {
        this.#registry.getRequestResponseTracker().endRequest();
      }
      // Call resynchronize to make sure a resynchronize request is sent in case
      // endRequest did not already do this.
      this.#registry.getMessageSender().resynchronize();
    }
  }

  /**
   * This method can be used to postpone rendering of a response for a short
   * period of time (e.g. to avoid the rendering process during animation).
   *
   * The Java method name is misspelled; it is kept verbatim to preserve public
   * API parity.
   *
   * @param lock - the lock
   */
  suspendReponseHandling(lock: object): void {
    this.#responseHandlingLocks.add(lock);
  }

  /**
   * Resumes the rendering process once all locks have been removed.
   *
   * @param lock - the lock
   */
  resumeResponseHandling(lock: object): void {
    this.#responseHandlingLocks.delete(lock);
    if (this.#responseHandlingLocks.size === 0) {
      // Cancel the timer that breaks the lock
      this.#resetForceHandleTimer();
      if (!this.#ordering.isEmpty()) {
        Console.debug('No more response handling locks, handling pending requests.');
        this.#handlePendingMessages();
      }
    }
  }

  /**
   * Finds the next pending UIDL message and handles it (next pending is decided
   * based on the server id).
   *
   * @returns true if a message was handled, false otherwise
   */
  #handlePendingMessages(): boolean {
    const index = this.#ordering.findNextHandlable();
    if (index !== -1) {
      const message = this.#ordering.remove(index);
      this.handleJSON(message);
      return true;
    }
    return false;
  }

  /**
   * Profiling data for the last response: last and total processing time, the
   * optional server timing info, and the bootstrap time. Mirrors the
   * getProfilingData JSNI in ApplicationConnection.java.
   */
  getProfilingData(): number[] {
    const data = [this.lastProcessingTime, this.totalProcessingTime];
    if (this.#serverTimingInfo !== null) {
      data.push(...this.#serverTimingInfo);
    } else {
      data.push(-1, -1);
    }
    data.push(this.#bootstrapTime);
    return data;
  }

  /**
   * Gets the server id included in the last received response.
   *
   * This id can be used by connectors to determine whether new data has been
   * received from the server to avoid doing the same calculations multiple times.
   *
   * No guarantees are made for the structure of the id other than that there will
   * be a new unique value every time a new response with data from the server is
   * received.
   *
   * The initial id when no request has yet been processed is -1.
   *
   * @returns an id identifying the response
   */
  getLastSeenServerSyncId(): number {
    return this.#ordering.getLastSeenServerSyncId();
  }

  /**
   * Gets the token (synchronizer token pattern) that the server uses to protect against
   * CSRF (Cross Site Request Forgery) attacks.
   *
   * @returns the CSRF token string
   */
  getCsrfToken(): string {
    return this.#csrfToken;
  }

  /**
   * Gets the push connection identifier for this session. Used when establishing a push
   * connection with the client.
   *
   * @returns the push connection identifier string
   */
  getPushId(): string | null {
    return this.#pushId;
  }

  /**
   * Checks if the first UIDL has been handled.
   *
   * @returns true if the initial UIDL has already been processed, false * otherwise
   */
  isInitialUidlHandled(): boolean {
    return this.#bootstrapTime !== 0;
  }

  /**
   * Sets a temporary handler for session expiration. This handler will be triggered if
   * and only if the next server message tells that the session has expired.
   *
   * @param handler - the handler to use or null to remove a previously set handler
   */
  setNextResponseSessionExpiredHandler(handler: (() => void) | null): void {
    this.#nextResponseSessionExpiredHandler = handler;
  }
}

// Java declares parseJson between isInitialUidlHandled and
// setNextResponseSessionExpiredHandler; a module function cannot live inside the
// class body, so it follows it here.
/**
 * Parse the given wrapped JSON, received from the server, to a {@link ValueMap}.
 *
 * @param jsonText - The JSON to parse
 * @returns A ValueMap created from the JSON
 */
/**
 * Resolves what an invocation runs, which the invocation names rather than
 * carries.
 *
 * @param invocation - the invocation, whose last element is the name
 * @param constantPool - the constants the client has been sent
 * @returns what to run, or `null` when nothing is named
 */
export function resolveWhatRuns(invocation: unknown[], constantPool: ConstantPool): unknown {
  const name = invocation[invocation.length - 1];
  if (typeof name !== 'string') {
    return null;
  }
  return constantPool.get<unknown>(name);
}

export function parseJson(jsonText: string | null): ValueMap | null {
  if (jsonText === null) {
    return null;
  }
  const start = getRelativeTimeMillis();
  try {
    const json = parseJSONResponse(jsonText);
    Console.debug(`JSON parsing took ${getRelativeTimeString(start)}ms`);
    return json;
  } catch {
    Console.error(`Unable to parse JSON: ${jsonText}`);
    return null;
  }
}
