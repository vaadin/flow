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

// TypeScript port of com.vaadin.client.TrackingScheduler, built alongside the
// Java version. It defers commands and reports whether any deferred work is
// queued or in progress (used e.g. by TestBench to know when the client is
// idle). The GWT SchedulerImpl.scheduleDeferred maps to setTimeout(fn, 0); the
// tracking decrement is scheduled right after the command so it runs once the
// command has executed (FIFO timer order).

import { notifyActivityChanged } from './ActivityNotifier';
import type { Command } from './Command';

/**
 * Scheduler implementation which tracks and reports whether there is any work
 * queued or currently being executed.
 */
export class TrackingScheduler {
  // 0 == no deferred commands in progress, > 0 otherwise.
  #deferredCommandTrackers = 0;

  /** Schedules a command to run deferred, tracking it as pending until it has run. */
  scheduleDeferred(command: Command): void {
    this.#deferredCommandTrackers++;
    setTimeout(command, 0);
    setTimeout(() => {
      this.#deferredCommandTrackers--;
      if (this.#deferredCommandTrackers === 0) {
        notifyActivityChanged();
      }
    }, 0);
  }

  /**
   * Tracks work that runs outside the scheduler, such as a browser callback,
   * as queued until the returned function is called. Calling the returned
   * function more than once has no further effect.
   *
   * @returns a function to call when the work has run
   */
  trackWork(): () => void {
    this.#deferredCommandTrackers++;
    let done = false;
    return () => {
      if (!done) {
        done = true;
        this.#deferredCommandTrackers--;
        if (this.#deferredCommandTrackers === 0) {
          notifyActivityChanged();
        }
      }
    };
  }

  /**
   * Checks if there is work queued or currently being executed.
   *
   * @returns true if there is work queued or if work is currently being
   *          executed, false otherwise
   */
  hasWorkQueued(): boolean {
    return this.#deferredCommandTrackers !== 0;
  }
}

// The shared instance, mirroring GWT's global Scheduler.get() (which Flow
// replaces with a TrackingScheduler). Deferred work scheduling (e.g.
// ServerRpcQueue.flush) and the idle check (ApplicationConnection.isActive) must
// use this SAME instance, so a pending deferred send keeps isActive true and
// TestBench's waitForVaadin waits for the round-trip instead of asserting early.
let sharedScheduler: TrackingScheduler | null = null;

/** The shared TrackingScheduler; mirrors GWT's Scheduler.get(). */
export function getScheduler(): TrackingScheduler {
  if (sharedScheduler === null) {
    sharedScheduler = new TrackingScheduler();
  }
  return sharedScheduler;
}
