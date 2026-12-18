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

/*
 * Forwards the violations of a report-only Content Security Policy that the
 * browser reports to the server, which logs them. The listener is added when
 * this module loads, before the UI connects, so that the violations from then
 * on are kept and sent once the UI can receive them.
 */

interface ContentSecurityPolicyViolation {
  effectiveDirective: string;
  blockedURI: string;
  sourceFile: string;
  lineNumber: number;
  columnNumber: number;
  sample: string;
}

// A page that keeps violating the policy, e.g. by compiling strings in a
// loop, must not flood the server
const MAX_VIOLATIONS = 100;

const reportedViolations = new Set<string>();
let pendingViolations: ContentSecurityPolicyViolation[] = [];
let sending = false;
let flushScheduled = false;

// Dispatch on document.body so the server-side listener on the UI element,
// which is body, receives the violations
function flushViolations(): void {
  flushScheduled = false;
  if (pendingViolations.length === 0) {
    return;
  }
  const violations = pendingViolations;
  pendingViolations = [];
  document.body.dispatchEvent(new CustomEvent('vaadin-content-security-policy-violations', { detail: violations }));
}

function scheduleFlush(): void {
  // Violations that happen together, e.g. while a view loads, go to the
  // server as one event
  if (sending && !flushScheduled) {
    flushScheduled = true;
    setTimeout(flushViolations);
  }
}

document.addEventListener('securitypolicyviolation', (event) => {
  // What an enforced policy blocks is not something to try out before
  // enforcing it, and it is not necessarily a policy Vaadin sends
  if (event.disposition !== 'report') {
    return;
  }
  const key = [event.effectiveDirective, event.blockedURI, event.sourceFile, event.lineNumber, event.columnNumber].join(
    '\n'
  );
  if (reportedViolations.size >= MAX_VIOLATIONS || reportedViolations.has(key)) {
    return;
  }
  reportedViolations.add(key);
  pendingViolations.push({
    effectiveDirective: event.effectiveDirective,
    blockedURI: event.blockedURI,
    sourceFile: event.sourceFile,
    lineNumber: event.lineNumber,
    columnNumber: event.columnNumber,
    sample: event.sample
  });
  scheduleFlush();
});

/**
 * Starts sending the violations to the server, beginning with the ones that
 * the browser reported before. Called once the UI is connected and listens
 * for them.
 */
export function startSendingContentSecurityPolicyViolations(): void {
  sending = true;
  scheduleFlush();
}
