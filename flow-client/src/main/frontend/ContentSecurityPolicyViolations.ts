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

// Every URL of an origin is allowed by the same source, so that many images
// from one origin do not use up the limit. Inline code at the same place, such
// as event handlers that Flow's client code adds, differs by the code
function getViolationTarget(event: SecurityPolicyViolationEvent): string {
  const blocked = event.blockedURI;
  if (blocked === 'inline') {
    return `${blocked}\n${event.sample}`;
  }
  if (/^(https?|wss?):\/\//i.test(blocked)) {
    try {
      return new URL(blocked).origin;
    } catch {
      return blocked;
    }
  }
  return blocked;
}

/**
 * Collects the violations of a report-only policy and sends them to the
 * server-side listener on the UI element once sending has started.
 */
export class ContentSecurityPolicyViolationSender {
  private readonly reportedViolations = new Set<string>();
  private pendingViolations: ContentSecurityPolicyViolation[] = [];
  private sending = false;
  private flushScheduled = false;

  /**
   * Keeps a violation to send, unless it is a duplicate, comes from an
   * enforced policy or the page has already reported the maximum.
   */
  collectViolation(event: SecurityPolicyViolationEvent): void {
    // What an enforced policy blocks is not something to try out before
    // enforcing it, and it is not necessarily a policy Vaadin sends
    if (event.disposition !== 'report') {
      return;
    }
    const key = [
      event.effectiveDirective,
      getViolationTarget(event),
      event.sourceFile,
      event.lineNumber,
      event.columnNumber
    ].join('\n');
    if (this.reportedViolations.size >= MAX_VIOLATIONS || this.reportedViolations.has(key)) {
      return;
    }
    this.reportedViolations.add(key);
    this.pendingViolations.push({
      effectiveDirective: event.effectiveDirective,
      blockedURI: event.blockedURI,
      sourceFile: event.sourceFile,
      lineNumber: event.lineNumber,
      columnNumber: event.columnNumber,
      sample: event.sample
    });
    this.scheduleFlush();
  }

  /**
   * Starts sending the violations to the server, beginning with the ones
   * collected before. Called once the UI is connected and listens for them.
   */
  startSending(): void {
    this.sending = true;
    this.scheduleFlush();
  }

  private scheduleFlush(): void {
    // Violations that happen together, e.g. while a view loads, go to the
    // server as one event
    if (this.sending && !this.flushScheduled) {
      this.flushScheduled = true;
      setTimeout(() => this.flushViolations());
    }
  }

  // Dispatch on document.body so the server-side listener on the UI element,
  // which is body, receives the violations
  private flushViolations(): void {
    this.flushScheduled = false;
    if (this.pendingViolations.length === 0) {
      return;
    }
    const violations = this.pendingViolations;
    this.pendingViolations = [];
    document.body.dispatchEvent(new CustomEvent('vaadin-content-security-policy-violations', { detail: violations }));
  }
}

/** The sender of the page, which Flow starts once the UI is connected. */
export const contentSecurityPolicyViolationSender = new ContentSecurityPolicyViolationSender();

document.addEventListener('securitypolicyviolation', (event) =>
  contentSecurityPolicyViolationSender.collectViolation(event)
);
