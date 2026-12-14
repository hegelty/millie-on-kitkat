const test = require("node:test");
const assert = require("node:assert/strict");
const accelerateTurns = require("./epub-turn.cjs");

test("reuse only the current chapter's CFI nodes and invalidate before the observer runs", () => {
  let observer, reads = 0;
  class Observer {
    constructor(cb) { this.changed = cb; observer = this; }
    observe(node, options) { this.root = node; this.options = options; }
    takeRecords() { return this.records.splice(0); }
    disconnect() { this.records = []; }
  }
  const one = {}, two = {};
  const viewer = {
    spine: {items: [one, two].map(contents => ({DOM: {contents}}))},
    epubCfi: {getChildNodes(node) { reads++; return [node]; }}, locations: {}
  };
  let active = true;
  accelerateTurns(viewer, {defaultView: {MutationObserver: Observer}}, () => active);
  const read = node => viewer.epubCfi.getChildNodes(node);
  read(one).pop();
  assert.deepEqual(read(one), [one]);
  assert.equal(reads, 1);
  assert.equal(observer.options.characterData, true);
  assert.equal(observer.options.childList, true);
  assert.deepEqual(observer.options.attributeFilter, ["class"]);
  observer.records.push({});
  read(one);
  observer.changed();
  read(one);
  assert.equal(reads, 3);
  read(two);
  assert.equal(observer.root, two);
  read(one);
  active = false;
  read(one);
  assert.equal(reads, 6);
});

function chapter() {
  const doc = {
    defaultView: {getComputedStyle: node => ({position: node.position || "static"})},
    createRange: () => ({
      selectNode(n) { this.node = n; },
      getBoundingClientRect() { return this.node.getBoundingClientRect(); }
    })
  };
  const blocks = Array.from({length: 256}, (_, i) => ({
    nodeType: 1, parentNode: doc, left: (Math.floor(i / 4) - 12) * 536,
    getBoundingClientRect() { return {width: 500, height: 32, left: this.left}; }
  }));
  const locations = {
    _getElementInViewport(nodes, test, reverse) {
      const range = doc.createRange();
      return (reverse ? nodes.slice().reverse() : nodes).find(n => {
        if (n.nodeType !== 1) return false;
        range.selectNode(n);
        return test(range);
      });
    }
  };
  const viewer = {locations, layout: {width: 536, isPageMode: true}};
  accelerateTurns(viewer, doc, () => true);
  let calls = 0;
  const last = () => locations._getElementInViewport(blocks, r => {
    calls++;
    return r.getBoundingClientRect().left < 536;
  }, true);
  return {blocks, last, calls: () => calls};
}

test("use the original predicate at the last in-view paragraph and skip trailing whitespace", () => {
  const {blocks, last, calls} = chapter();
  blocks.push({nodeType: 3, nodeValue: "  "});
  assert.equal(last(), blocks[51]);
  assert.ok(calls() < 16);
});

test("do a full search when the boundary is out of flow", () => {
  const {blocks, last, calls} = chapter();
  blocks[51].position = "absolute";
  blocks[230].left = 0;
  assert.equal(last(), blocks[230]);
  assert.ok(calls() > 16);
});

test("later elements returning to the viewport cannot be discarded by binary search", () => {
  const {blocks, last} = chapter();
  blocks[230].left = 10;
  assert.equal(last(), blocks[230]);
});

test("a second turn sees the committed scroll offset before delivery of the scroll event", () => {
  const steps = [];
  let x = 536;
  const viewer = {
    layout: {width: 536, isPageMovable: true},
    scrollLeft: () => x,
    locations: {
      totalPage: 20, currentPage: 2,
      _relocate() { this.currentPage = x / 536 + 1; }
    },
    goToNextPage() { steps.push(this.locations.currentPage + 1); x = (steps.at(-1) - 1) * 536; },
    goToPrevPage() { steps.push(this.locations.currentPage - 1); x = (steps.at(-1) - 1) * 536; }
  };
  accelerateTurns(viewer, {defaultView: {}}, () => true);
  viewer.goToNextPage();
  viewer.goToNextPage();
  viewer.goToPrevPage();
  viewer.goToPrevPage();
  assert.deepEqual(steps, [3, 4, 3, 2]);
  x = 536 * 1.5;
  viewer.goToNextPage();
  assert.equal(viewer.locations.currentPage, 3);
  x = 536;
  viewer.animations = {turnEffect: "slide"};
  viewer.goToNextPage();
  assert.equal(viewer.locations.currentPage, 3);
});
