import { esbuildPlugin } from '@web/dev-server-esbuild';
import { defaultReporter } from '@web/test-runner';
import { junitReporter } from '@web/test-runner-junit-reporter';
import { readFileSync } from 'fs';
import { fileURLToPath } from 'url';

export default {
  // Test files end in Tests.ts; anything else under src/test/frontend is a
  // shared helper or fixture rather than a suite. Suites are discovered
  // recursively so tests can mirror the ported modules' directory layout (e.g.
  // src/test/frontend/internal/client/flow/reactive/ComputationTests.ts).
  files: ['src/test/frontend/**/*Tests.ts'],
  // Mocha allows a case 2 seconds by default. The route-action case in FlowTests
  // awaits the engine's lazy dynamic import, which esbuild compiles on demand:
  // that measures around one second on an idle machine and has crossed two on a
  // loaded CI runner, failing the case on timing alone. Give every case room
  // instead of letting the runner's load decide.
  testFramework: {
    config: {
      timeout: '10000'
    }
  },
  // The tests import components that pull in Lit, whose development build logs a
  // "Lit is in dev mode" banner when it loads. Pre-mark that warning as issued in
  // an inline script that runs before any module (and thus before Lit) loads, so
  // the banner stays out of the test output.
  testRunnerHtml: (testFramework) => `
    <!DOCTYPE html>
    <html>
      <head>
        <script>
          (globalThis.litIssuedWarnings ??= new Set()).add('dev-mode');
        </script>
      </head>
      <body>
        <script type="module" src="${testFramework}"></script>
      </body>
    </html>`,
  // Engine code logs through Console, which is only silent in production mode,
  // so the cases that drive it print hundreds of lines even when they pass.
  // Keep what a session logged only when it did not pass, where the log is the
  // diagnostic, and set VAADIN_TEST_QUIET_OUTPUT=false to see it all again.
  // This mirrors what QuietTestOutputListener does for the Java tests.
  filterBrowserLogs: (log, session) => session?.passed !== true || process.env.VAADIN_TEST_QUIET_OUTPUT === 'false',
  // A navigation to this path fires a trusted beforeunload but leaves the page
  // in place, as the response has no content.
  middleware: [
    (context, next) => {
      if (context.path === '/no-content') {
        context.status = 204;
        return undefined;
      }
      return next();
    }
  ],
  plugins: [
    {
      // Flow.ts loads the client through the bare `vaadin-flow-client`
      // specifier, which an application's generated Vite config aliases to
      // jar-resources. Point it at the sources so the dynamic import resolves
      // when the tests run in the browser.
      name: 'vaadin-flow-client-resolver',
      resolveImport({ source }) {
        return source === 'vaadin-flow-client' ? '/src/main/frontend/FlowClient.js' : undefined;
      }
    },
    {
      name: 'flow-server-no-routes',
      serve(context) {
        if (context.path === '/flow-server/no-routes.html') {
          const resources = '../flow-server/src/main/resources/com/vaadin/flow/';
          const read = (file) => readFileSync(new URL(resources + file, import.meta.url), 'utf8');
          const index = read('server/frontend/index.html');
          const view = read('router/NoRoutesError_dev.html');
          return {
            body: index.replace(
              '<div id="outlet"></div>',
              `<div id="outlet"><flow-container-test><div>${view}</div></flow-container-test></div>`
            ),
            type: 'html'
          };
        }
      }
    },
    {
      // window.Vaadin.Flow.ready() lives in flow-server, which inlines it into
      // the bootstrap page, so serve it from there for ReadyTests.
      name: 'flow-server-ready-script',
      serve(context) {
        if (context.path === '/flow-server/ready.js') {
          return {
            body: readFileSync(
              new URL('../flow-server/src/main/resources/com/vaadin/flow/server/ready.js', import.meta.url),
              'utf8'
            ),
            type: 'js'
          };
        }
      }
    },
    esbuildPlugin({
      ts: true,
      // esbuild does not read the target from tsconfig and defaults to
      // esnext, which leaves the standard decorators and accessor fields of
      // the ConnectionIndicator Lit element untransformed, and the browser
      // can not parse those. Match the tsconfig target so they are lowered.
      target: 'es2023',
      tsconfig: fileURLToPath(new URL('./tsconfig.json', import.meta.url))
    })
  ],
  reporters: [
    // Keep the human-readable console output.
    defaultReporter(),
    // Emit a JUnit XML report so the frontend test results are picked up by
    // the same reporting as the Java tests. The file is written into a
    // *-reports directory named TEST*.xml so it matches both the CI artifact
    // collection (find ... -name surefire-reports) and the test-results job's
    // junit_files glob (**/target/*-reports/TEST*.xml).
    junitReporter({
      outputPath: './target/surefire-reports/TEST-flow-client-frontend.xml',
      reportLogs: true
    })
  ]
};
