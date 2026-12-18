import { expect } from '@open-wc/testing';

import { startSendingContentSecurityPolicyViolations } from '../../main/frontend/ContentSecurityPolicyViolations';

function reportViolation(
  blockedURI: string,
  sample: string,
  disposition: SecurityPolicyViolationEventDisposition = 'report'
): void {
  document.dispatchEvent(
    new SecurityPolicyViolationEvent('securitypolicyviolation', {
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
    })
  );
}

function waitForFlush(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, 10));
}

describe('ContentSecurityPolicyViolations', () => {
  it('sends the violations from before and after the start once each, in batches', async () => {
    const received: any[][] = [];
    const listener = (event: Event) => received.push((event as CustomEvent).detail);
    document.body.addEventListener('vaadin-content-security-policy-violations', listener);
    try {
      reportViolation('eval', "eval('1')");
      reportViolation('inline', '');
      await waitForFlush();
      expect(received).to.be.empty;

      startSendingContentSecurityPolicyViolations();
      // The same violation again, as the browser reports it for each use
      reportViolation('eval', "eval('2')");
      await waitForFlush();
      expect(received).to.have.length(1);
      expect(received[0]).to.deep.equal([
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
      ]);

      // Blocked by an enforced policy, which is not one to try out
      reportViolation('https://other.example.org/lib.js', '', 'enforce');
      reportViolation('https://cdn.example.org/lib.js', '');
      await waitForFlush();
      expect(received).to.have.length(2);
      expect(received[1].map((violation: any) => violation.blockedURI)).to.deep.equal([
        'https://cdn.example.org/lib.js'
      ]);
    } finally {
      document.body.removeEventListener('vaadin-content-security-policy-violations', listener);
    }
  });

  it('sends at most 100 different violations from a page', async () => {
    const received: any[] = [];
    const listener = (event: Event) => received.push(...(event as CustomEvent).detail);
    document.body.addEventListener('vaadin-content-security-policy-violations', listener);
    try {
      startSendingContentSecurityPolicyViolations();
      for (let i = 0; i < 120; i++) {
        reportViolation(`https://cdn.example.org/${i}.js`, '');
      }
      await waitForFlush();
      // The case above has sent 3 of them
      expect(received).to.have.length(97);
    } finally {
      document.body.removeEventListener('vaadin-content-security-policy-violations', listener);
    }
  });
});
