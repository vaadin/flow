import { inertRegistry } from '../stateTreeTestRegistry';
import { testRegistry } from '../../testRegistry';
import { ConstantPool } from '../../../../../../main/frontend/internal/client/flow/ConstantPool';
import { ExistingElementMap } from '../../../../../../main/frontend/internal/client/ExistingElementMap';
import { expect } from '@open-wc/testing';
import {
  decodeCopyWithTypeInfo,
  decodeStateNode,
  decodeWithTypeInfo,
  decodeWithoutTypeInfo
} from '../../../../../../main/frontend/internal/client/flow/util/ClientJsonCodec';
import { compileSnippetSource } from '../../../../../../main/frontend/internal/client/flow/util/DeclaredJavaScript';
import { StateNode } from '../../../../../../main/frontend/internal/client/flow/StateNode';
import { StateTree } from '../../../../../../main/frontend/internal/client/flow/StateTree';
import type { Registry } from '../../../../../../main/frontend/internal/client/Registry';

interface ReturnMessage {
  nodeId: number;
  channelId: number;
  args: unknown[];
}

// Builds a real StateTree from a minimal registry so the codec is exercised
// through the ported StateTree/StateNode rather than a hand-rolled stand-in.
function makeTree(sent: ReturnMessage[] = []): StateTree {
  // One instance each: the code under test reads these through several calls,
  // so a fresh instance per call would hide anything written by an earlier one.
  const constantPool = new ConstantPool();
  const existingElementMap = new ExistingElementMap();
  // The configuration and the initial-properties handler are the real classes,
  // taken from the shared helper.
  const shared = inertRegistry();
  const registry: Registry = testRegistry({
    InitialPropertiesHandler: shared.getInitialPropertiesHandler(),
    ServerConnector: {
      sendEventMessage: () => {},
      sendNodeSyncMessage: () => {},
      sendTemplateEventMessage: () => {},
      sendExistingElementAttachToServer: () => {},
      sendExistingElementWithIdAttachToServer: () => {},
      sendReturnChannelMessage: (nodeId: number, channelId: number, args: unknown[]) =>
        sent.push({ nodeId, channelId, args })
    },
    ApplicationConfiguration: shared.getApplicationConfiguration(),
    ConstantPool: constantPool,
    ExistingElementMap: existingElementMap
  });
  return new StateTree(registry);
}

// Counterpart set: there is no JRE `ClientJsonCodecTest` or
// `JreClientJsonCodecTest` under flow-client/src/test/java, and ClientJsonCodec
// lives in com.vaadin.client (not com.vaadin.flow), so there is no flow-server
// test either. The only counterpart is `GwtClientJsonCodecTest` under
// src/test-gwt. All thirteen of its cases are cited below, several of them by a
// case that covers more than one; the four cases with no Java counterpart are
// marked as beyond the Java suite.
describe('ClientJsonCodec', () => {
  // Cases from the GWT-side counterpart GwtClientJsonCodecTest.
  // decodeWithoutTypeInfo mirrors ClientJsonCodec's GWT.isScript() branch — a
  // no-op returning the JSON as-is. The Java cases carry @Test(expected=
  // IllegalArgumentException), but GWTTestCase (JUnit 3) ignores that annotation
  // and runs in compiled-JS mode, so an array/object is returned unchanged rather
  // than rejected; the JRE-only rejection is test scaffolding with no port.
  describe('decodeWithoutTypeInfo', () => {
    it('returns an array unchanged', () => {
      // Ported from testDecodeWithoutTypeInfo_arrayUnsupported: compiled GWT takes the
      // GWT.isScript() branch, which returns the value unchanged.
      const array = ['string', true];
      expect(decodeWithoutTypeInfo(array)).to.equal(array);
    });

    it('returns an object unchanged', () => {
      // Ported from testDecodeWithoutTypeInfo_objectUnsupported, as above.
      const object = { key: 'value' };
      expect(decodeWithoutTypeInfo(object)).to.equal(object);
    });
  });

  describe('decodeStateNode', () => {
    let tree: StateTree;
    let node: StateNode;
    beforeEach(() => {
      tree = makeTree();
      node = new StateNode(5, tree);
      tree.registerNode(node);
    });

    it('resolves an @v-node element reference to its state node', () => {
      // Ported from decodeStateNode_node.
      expect(decodeStateNode(tree, { '@v-node': 5 })).to.equal(node);
      expect(decodeStateNode(tree, { '@v-node': 9 })).to.equal(null);
    });

    it('returns null for non-element values', () => {
      // Ported from decodeStateNode_primitive and decodeStateNode_array.
      expect(decodeStateNode(tree, 'a string')).to.equal(null);
      expect(decodeStateNode(tree, 42)).to.equal(null);
      expect(decodeStateNode(tree, [1, 2])).to.equal(null);
      expect(decodeStateNode(tree, { other: 1 })).to.equal(null);
    });

    it('throws when @v-node is not a number', () => {
      // Beyond the Java suite: elemental.json would have rejected the value before
      // the codec saw it, so Java has no case for a non-numeric @v-node.
      expect(() => decodeStateNode(tree, { '@v-node': 'x' })).to.throw('@v-node value must be a number');
    });
  });

  describe('decodeWithTypeInfo', () => {
    const sent: ReturnMessage[] = [];
    let tree: StateTree;
    let domNode: Node;
    beforeEach(() => {
      sent.length = 0;
      tree = makeTree(sent);
      domNode = document.createElement('div');
      const node = new StateNode(5, tree);
      node.setDomNode(domNode);
      tree.registerNode(node);
    });

    it('passes primitives through unchanged', () => {
      // Ported from decodeWithTypeInfo_primitives, and from decodeWithoutTypeInfo
      // and encodeWithoutTypeInfo, which drive the same primitive set.
      expect(decodeWithTypeInfo(tree, 'hi')).to.equal('hi');
      expect(decodeWithTypeInfo(tree, 42)).to.equal(42);
    });

    it('resolves an @v-node element reference to its DOM node', () => {
      // Ported from decodeWithTypeInfo_element.
      expect(decodeWithTypeInfo(tree, { '@v-node': 5 })).to.equal(domNode);
    });

    it('decodes nested objects and arrays recursively', () => {
      // Ported from decodeWithTypeInfo_array and
      // decodeWithTypeInfo_deeplyNestedRecursiveDecoding.
      expect(decodeWithTypeInfo(tree, { a: 1, b: { '@v-node': 5 } })).to.deep.equal({ a: 1, b: domNode });
      expect(decodeWithTypeInfo(tree, [1, { '@v-node': 5 }])).to.deep.equal([1, domNode]);
    });

    it('removes one @ from keys that start with two', () => {
      const json = {
        '@@x': 3,
        '@@@v-node': 5,
        '@@': 1,
        a: { '@@v-node': 5 },
        b: { c: [{ d: { '@@v-node': 6 } }] }
      };

      const decoded = decodeWithTypeInfo(tree, json);

      expect(decoded).to.deep.equal({
        '@x': 3,
        '@@v-node': 5,
        '@': 1,
        a: { '@v-node': 5 },
        b: { c: [{ d: { '@v-node': 6 } }] }
      });
      // Decoding the same JSON again, as a deferred invocation does, gives the same result
      expect(decodeWithTypeInfo(tree, json)).to.deep.equal(decoded);
    });

    it('keeps a __proto__ key as a property', () => {
      const decoded = decodeWithTypeInfo(tree, JSON.parse('{"__proto__": {"polluted": true}}')) as Record<
        string,
        unknown
      >;

      expect(Object.getPrototypeOf(decoded)).to.equal(Object.prototype);
      expect(Object.keys(decoded)).to.deep.equal(['__proto__']);
    });

    it('decodes escaped wrapper keys as data, leaving the given JSON as it was', () => {
      const json = {
        fn: { '@@v-fn': { body: 'return 1' } },
        channel: { '@@v-return': [1, 2] },
        other: { '@@v-bogus': 1 }
      };
      const original = JSON.stringify(json);

      expect(decodeWithTypeInfo(tree, json)).to.deep.equal({
        fn: { '@v-fn': { body: 'return 1' } },
        channel: { '@v-return': [1, 2] },
        other: { '@v-bogus': 1 }
      });
      expect(sent).to.be.empty;
      expect(JSON.stringify(json)).to.equal(original);
    });

    it('removes one @ when decoding a copy', () => {
      expect(decodeCopyWithTypeInfo(tree, { '@@v-node': 9, a: { '@v-node': 5 } })).to.deep.equal({
        '@v-node': 9,
        a: domNode
      });
    });

    it('does not resolve an escaped @v-node as a state node', () => {
      expect(decodeStateNode(tree, { '@@v-node': 5 })).to.be.null;
    });

    it('decodes a copy, with a reference to a removed node as null', () => {
      const json = {
        a: { '@v-node': 5 },
        removed: { '@v-node': 9 },
        list: [{ '@v-node': 9 }, { b: { '@v-node': 9 } }]
      };
      const original = JSON.stringify(json);

      expect(decodeCopyWithTypeInfo(tree, json)).to.deep.equal({
        a: domNode,
        removed: null,
        list: [null, { b: null }]
      });
      // The given value is not changed, so it can be decoded again
      expect(JSON.stringify(json)).to.equal(original);
    });

    it('builds a return-channel callback that messages the server', () => {
      // Beyond the Java suite: the @v-return channel is covered by
      // GwtExecuteJavaScriptElementUtilsTest.testReturnChannel_passedToExecJavaScript_messageSentToServer,
      // ported in ExecuteJavaScriptProcessorTests, not by the codec's own suite.
      const callback = decodeWithTypeInfo(tree, { '@v-return': [5, 2] }) as (...args: unknown[]) => void;
      callback('x', 7);
      expect(sent).to.deep.equal([{ nodeId: 5, channelId: 2, args: ['x', 7] }]);
    });

    it('manifests an @v-fn function binding its captures before runtime args', () => {
      // Beyond the Java suite: @v-fn has no case in GwtClientJsonCodecTest.
      const fn = decodeWithTypeInfo(tree, {
        '@v-fn': { body: 'return $0 + a;', captures: [10], args: ['a'] }
      }) as (...args: unknown[]) => unknown;
      expect(fn(5)).to.equal(15);
    });

    describe('a function declared by a JavaScript definition', () => {
      type Snippet = (...captures: unknown[]) => unknown;
      const flow = (): { jsSnippets?: Record<string, Snippet>; jsDefinitionNames?: Record<string, string> } => {
        const global = window as unknown as { Vaadin?: { Flow?: Record<string, unknown> } };
        global.Vaadin = global.Vaadin ?? {};
        global.Vaadin.Flow = global.Vaadin.Flow ?? {};
        return global.Vaadin.Flow;
      };

      afterEach(() => {
        delete flow().jsSnippets?.['fn-id'];
      });

      it('evaluates the function from the bundle with the decoded captures', () => {
        // Beyond the Java suite: the id form of @v-fn is new in the port.
        // Registered as the generated bundle registers a snippet called with `a`
        flow().jsSnippets = {
          ...flow().jsSnippets,
          'fn-id': function ($0: unknown, $1: unknown) {
            return function (this: unknown, a: unknown) {
              return [$0, $1, a, this];
            };
          }
        };
        const json = { '@v-fn': { id: 'fn-id', captures: [10, { '@v-node': 5 }] } };

        const fn = decodeWithTypeInfo(tree, json) as (this: unknown, ...args: unknown[]) => unknown;

        expect(fn.call('caller', 5)).to.deep.equal([10, domNode, 5, 'caller']);
        expect(decodeWithTypeInfo(tree, json)).to.not.equal(fn, 'every decode evaluates the snippet again');
      });

      it('does not resolve an id to what the registry inherits', () => {
        // Beyond the Java suite: the id form of @v-fn is new in the port.
        flow().jsSnippets = flow().jsSnippets ?? {};

        const fn = decodeWithTypeInfo(tree, { '@v-fn': { id: 'constructor', captures: [] } }) as () => unknown;

        expect(fn).to.throw('No JavaScript in the bundle for constructor');
      });

      it('answers a snippet whose module is not loaded with one that throws its error when called', () => {
        // As the bundle generates a snippet that imports a module no chunk
        // registered: the lookup throws while the snippet is evaluated
        const error = new Error('./format.js is not loaded');
        flow().jsSnippets = {
          ...flow().jsSnippets,
          'fn-id': () => {
            throw error;
          }
        };

        const errors: string[] = [];
        const originalError = console.error;
        console.error = (message: unknown) => errors.push(String(message));
        let fn: () => unknown;
        try {
          fn = decodeWithTypeInfo(tree, { '@v-fn': { id: 'fn-id', captures: [] } }) as () => unknown;
        } finally {
          console.error = originalError;
        }

        expect(errors).to.deep.equal(['Error: ./format.js is not loaded'], 'reported when decoded');
        expect(fn).to.throw(error);
      });

      it('compiles the function from the source the server sends when the bundle lacks it', () => {
        // Beyond the Java suite: the source form of @v-fn is new in the port.
        // The source is what the bundle would register, for a snippet
        // called with `a`
        const source = 'function ($0, ...$1) {\n  return function (a) {\nreturn [$0, $1, a, this];\n  };\n}';
        const json = { '@v-fn': { src: source, captures: [10, { '@v-node': 5 }, 'x'] } };

        const fn = decodeWithTypeInfo(tree, json) as (this: unknown, ...args: unknown[]) => unknown;

        expect(fn.call('caller', 5)).to.deep.equal([10, [domNode, 'x'], 5, 'caller']);
      });

      it('compiles the same source once', () => {
        const source = 'function () {\n  return function () {\nreturn 1;\n  };\n}';

        expect(compileSnippetSource(source)).to.equal(compileSnippetSource(source));
      });

      it('answers a source that does not compile with a function that throws when called', () => {
        // Fails where the snippet runs, so the rest of the message still decodes
        const fn = decodeWithTypeInfo(tree, { '@v-fn': { src: 'function ( {', captures: [] } }) as () => unknown;

        expect(fn).to.throw('Could not compile the JavaScript of a snippet');
      });

      it('answers a function missing from the bundle with one that throws when called', () => {
        // Beyond the Java suite: the id form of @v-fn is new in the port.
        const fn = decodeWithTypeInfo(tree, { '@v-fn': { id: 'fn-id', captures: [] } }) as () => unknown;

        expect(fn).to.throw('No JavaScript in the bundle for fn-id');
      });
    });

    it('throws on an unknown @v- type', () => {
      // Ported from decodeWithTypeInfo_unknownVType_throwsException and
      // decodeStateNode_unknownVType_throwsException.
      expect(() => decodeWithTypeInfo(tree, { '@v-bogus': 1 })).to.throw("Unsupported @v type '@v-bogus'");
    });
  });
});
