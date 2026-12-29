import { expect } from '@open-wc/testing';

import sinon from 'sinon';

import {
  ContentSecurityPolicyViolationSender,
  contentSecurityPolicyViolationSender
} from '../../main/frontend/ContentSecurityPolicyViolations';

function createViolation(
  blockedURI: string,
  sample: string,
  disposition: SecurityPolicyViolationEventDisposition = 'report'
): SecurityPolicyViolationEvent {
  return new SecurityPolicyViolationEvent('securitypolicyviolation', {
    blockedURI,
    columnNumber: 7,
    disposition,
    documentURI: 'https://example.com/',
    effectiveDirective: 'script-src',
    lineNumber: 12,
    originalPolicy: "script-src 'nonce-abc'",
    sample,
    sourceFile: 'https://example.com/app.js',
    statusCode: 200,
    violatedDirective: 'script-src'
  });
}

function waitForFlush(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, 10));
}

describe('ContentSecurityPolicyViolationSender', () => {
  let received: any[][];
  const listener = (event: Event) => received.push((event as CustomEvent).detail);

  beforeEach(() => {
    received = [];
    document.body.addEventListener('vaadin-content-security-policy-violations', listener);
  });

  afterEach(() => {
    document.body.removeEventListener('vaadin-content-security-policy-violations', listener);
    sinon.restore();
  });

  it('collects the violations that the page reports with the sender of the page', () => {
    const collectViolation = sinon.stub(contentSecurityPolicyViolationSender, 'collectViolation');
    const violation = createViolation('eval', '');

    document.dispatchEvent(violation);

    sinon.assert.calledOnceWithExactly(collectViolation, violation);
  });

  it('sends the violations from before and after the start once each, in batches', async () => {
    const sender = new ContentSecurityPolicyViolationSender();
    sender.collectViolation(createViolation('eval', "eval('1')"));
    sender.collectViolation(createViolation('inline', ''));
    await waitForFlush();
    expect(received).to.be.empty;

    sender.startSending();
    // The same violation again, as the browser reports it for each use
    sender.collectViolation(createViolation('eval', "eval('2')"));
    await waitForFlush();
    expect(received).to.deep.equal([
      [
        {
          effectiveDirective: 'script-src',
          blockedURI: 'eval',
          sourceFile: 'https://example.com/app.js',
          lineNumber: 12,
          columnNumber: 7,
          sample: "eval('1')"
        },
        {
          effectiveDirective: 'script-src',
          blockedURI: 'inline',
          sourceFile: 'https://example.com/app.js',
          lineNumber: 12,
          columnNumber: 7,
          sample: ''
        }
      ]
    ]);

    // Blocked by an enforced policy, which is not one to try out
    sender.collectViolation(createViolation('https://other.example.org/lib.js', '', 'enforce'));
    sender.collectViolation(createViolation('https://cdn.example.org/lib.js', ''));
    await waitForFlush();
    expect(received).to.have.length(2);
    expect(received[1].map((violation: any) => violation.blockedURI)).to.deep.equal(['https://cdn.example.org/lib.js']);
  });

  it('sends one violation per origin of a URL, and per code of inline code', async () => {
    const sender = new ContentSecurityPolicyViolationSender();
    sender.startSending();
    for (let i = 0; i < 150; i++) {
      sender.collectViolation(createViolation(`https://cdn.example.org/${i}.png`, ''));
    }
    sender.collectViolation(createViolation('inline', 'a()'));
    sender.collectViolation(createViolation('inline', 'b()'));
    sender.collectViolation(createViolation('inline', 'a()'));
    sender.collectViolation(createViolation('eval', "eval('1')"));
    await waitForFlush();
    expect(received.flat().map((violation: any) => `${violation.blockedURI} ${violation.sample}`)).to.deep.equal([
      'https://cdn.example.org/0.png ',
      'inline a()',
      'inline b()',
      "eval eval('1')"
    ]);
  });

  it('sends at most 100 different violations from a page', async () => {
    const sender = new ContentSecurityPolicyViolationSender();
    sender.startSending();
    for (let i = 0; i < 120; i++) {
      sender.collectViolation(createViolation(`https://cdn${i}.example.org/lib.js`, ''));
    }
    await waitForFlush();
    expect(received.flat()).to.have.length(100);
  });
});
