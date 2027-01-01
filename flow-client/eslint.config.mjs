import typescript from 'eslint-config-vaadin/typescript';
import globals from 'globals';
import tsdoc from 'eslint-plugin-tsdoc';

export default [
  {
    ignores: ['target/**/*', '**/*.js', '*.mjs']
  },
  ...typescript,
  {
    // Validate the TSDoc/JSDoc syntax of doc comments in the migrated modules so
    // ported Javadoc tags stay well-formed (e.g. @param/@returns/@typeParam and
    // {@link} references) as the series grows. Scoped to the ported engine
    // modules under internal/; the pre-existing files above this directory still
    // carry Java-style @code Javadoc and are out of scope for this migration.
    files: ['src/main/frontend/internal/**/*.ts'],
    plugins: { tsdoc },
    rules: {
      'tsdoc/syntax': 'error'
    }
  },
  {
    languageOptions: {
      parserOptions: {
        projectService: {
          // The ported suites belong to src/test/frontend/tsconfig.json, which
          // the project service finds by walking up from each file. Only the
          // root-level suites that predate the port need the default project:
          // they are not type-clean, so that project leaves them out.
          allowDefaultProject: [
            'src/test/frontend/BrowserHelpersTests.ts',
            'src/test/frontend/DownloadTests.ts',
            'src/test/frontend/FlowTests.ts',
            'src/test/frontend/FullscreenTests.ts'
          ]
        }
      }
    },
    rules: {
      '@typescript-eslint/ban-ts-comment': 'off',
      '@typescript-eslint/class-methods-use-this': 'off',
      '@typescript-eslint/explicit-module-boundary-types': 'off',
      '@typescript-eslint/method-signature-style': 'off',
      '@typescript-eslint/no-invalid-void-type': 'off',
      '@typescript-eslint/no-shadow': 'off',
      '@typescript-eslint/no-unused-expressions': 'off',
      '@typescript-eslint/no-unused-vars': 'off',
      '@typescript-eslint/no-use-before-define': 'off',

      // Style rules that the code does not follow. The engine modules keep the
      // shape of the Java code they were ported from.
      'func-names': 'off',
      'func-style': 'off',
      'logical-assignment-operators': 'off',
      'max-depth': 'off',
      'no-plusplus': 'off',
      'prefer-arrow-callback': 'off',
      'prefer-destructuring': 'off',
      'prefer-rest-params': 'off',
      'prefer-spread': 'off',
      'prefer-template': 'off',
      'require-await': 'off',
      'require-unicode-regexp': 'off',

      // `void` marks a promise that is deliberately not awaited
      'no-void': 'off',
      // Covered by @typescript-eslint/no-implied-eval below
      'no-new-func': 'off'
    }
  },
  {
    // Engine code must log through internal/Console, which suppresses browser
    // logging in production mode (unless the vaadin.browserLog localStorage flag
    // is set). Calling `console` directly bypasses that, so it is an error here;
    // the few deliberately ungated sites carry an inline disable comment.
    files: ['src/main/frontend/internal/**/*.ts'],
    ignores: ['src/main/frontend/internal/client/Console.ts'],
    rules: {
      // The empty options are needed: a bare 'error' keeps the options of
      // eslint-config-vaadin, which allow console.warn and console.error
      'no-console': ['error', {}]
    }
  },
  {
    // The one place that is meant to call every console method
    files: ['src/main/frontend/internal/client/Console.ts'],
    rules: {
      'no-console': 'off'
    }
  },
  {
    // Engine code must not compile JavaScript from a string, because a
    // Content Security Policy without unsafe-eval blocks it. The sites that
    // keep the deprecated string APIs working carry an inline disable comment
    // and go away with those APIs. no-implied-eval also covers new Function.
    files: ['src/main/frontend/**/*.ts'],
    rules: {
      'no-eval': 'error',
      '@typescript-eslint/no-implied-eval': 'error'
    }
  },
  {
    files: ['src/**/frontend/**/*'],
    languageOptions: {
      globals: {
        ...globals.browser
      }
    }
  },
  {
    files: ['src/test/frontend/**/*.ts'],
    languageOptions: {
      globals: {
        ...globals.mocha
      }
    },
    rules: {
      // Tests exercise the full public surface of each ported module, including
      // members that are @deprecated to mirror their Java originals (e.g. the
      // BrowserInfo browser-family probes). Calling them from tests is expected.
      '@typescript-eslint/no-deprecated': 'off',

      // Patterns that are fine in tests: stubbing browser globals, reading
      // private members, constructing for the side effect, and waiting in loops
      'accessor-pairs': 'off',
      'arrow-body-style': 'off',
      'dot-notation': 'off',
      'func-name-matching': 'off',
      'no-await-in-loop': 'off',
      'no-eval': 'off',
      'no-multi-assign': 'off',
      'no-new': 'off',
      'no-promise-executor-return': 'off',
      'no-return-assign': 'off',
      'no-template-curly-in-string': 'off'
    }
  }
];
