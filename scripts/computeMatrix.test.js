// Run with: node --test scripts/computeMatrix.test.js
const test = require('node:test');
const assert = require('node:assert');
const { splitArray } = require('./computeMatrix');

test('splitArray leaves the modules without a position out of slices that have fixed positions', () => {
  const weights = {
    'pinned-heavy': { pos: 1, weight: 10 },
    'pinned-light': { pos: 2, weight: 1 },
    'free-a': { weight: 3 },
    'free-b': { weight: 2 }
  };
  const parts = splitArray(['pinned-heavy', 'pinned-light', 'free-a', 'free-b', 'free-c', 'free-d'], 4, weights);
  assert.deepStrictEqual(parts[0], ['pinned-heavy']);
  assert.deepStrictEqual(parts[1], ['pinned-light']);
  assert.deepStrictEqual([...parts[2], ...parts[3]].sort(), ['free-a', 'free-b', 'free-c', 'free-d']);
});
