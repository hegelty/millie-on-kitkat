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

function chapter(inPlace = false) {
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
      const input = inPlace ? nodes : nodes.slice();
      return (reverse ? input.reverse() : input).find(n => {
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

test("a split or empty column keeps its candidate without restarting at the last paragraph", () => {
  const window = {innerWidth: 536};
  const BT = {layout: {isPageMode: true, width: 536}};
  function last(t) {
    var e = t.getBoundingClientRect(), n = e.left, r = e.top, i = e.height;
    return BT.layout.isPageMode ? n < window.innerWidth : i + r < window.innerHeight;
  }
  // Recreate the anonymous compiled predicate in a context with a reader window.
  const context = {BT, window, Array};
  const vm = require("node:vm");
  const predicate = vm.runInNewContext("(" + last.toString().replace("function last", "function") + ")", context);
  const install = vm.runInNewContext("(" + accelerateTurns.toString() + ")", context);
  const root = {};
  const list = Array.from({length: 256}, (_, i) => ({
    nodeType: 1, parentNode: root, left: i < 9 ? 0 : 536, height: i === 128 ? 0 : 10,
    getBoundingClientRect() { return {height: this.height, width: 32, left: this.left}; }
  }));
  const doc = {defaultView: window, createRange: () => ({
    selectNode(node) { this.node = node; },
    getBoundingClientRect() { return this.node.getBoundingClientRect(); }
  })};
  let length;
  const locations = {index: 0, _getElementInViewport(xs, test, reverse) {
    length = xs.length;
    const range = doc.createRange();
    return (reverse ? xs.slice().reverse() : xs).find(node => { range.selectNode(node); return test(range); });
  }};
  const reader = {layout: BT.layout, locations, epubWindow: window, spine: {items: [{DOM: {contents: root}}]}};
  install(reader, doc, () => true);
  const search = () => locations._getElementInViewport(list, predicate, true);
  assert.equal(search(), list[8]);
  assert.equal(length, 129);
  list[205].left = 12;
  assert.equal(search(), list[205]);
  assert.equal(length, 206);
  window.innerWidth++;
  assert.equal(search(), list[255]);
  assert.equal(length, 256);
});

test("a reader that reverses the narrowed array in place cannot mutate the caller's list", () => {
  for (const whitespace of [false, true]) {
    const {blocks, last} = chapter(true);
    const target = blocks[51];
    if (whitespace) blocks.splice(27, 0, {nodeType: 3, nodeValue: "\n"});
    const original = blocks.slice();
    assert.equal(last(), target);
    assert.deepEqual(blocks, original);
  }
});

// Match _getLastCfi's private snapshot, anonymous predicate and in-place
// reverse. Count DOM reads separately from the reader's recursive search.
function observedChapter(count = 96) {
  const stats = {text: 0, boxes: 0, ranges: 0, parents: 0, snapshots: 0};
  let observer;
  const window = {
    innerWidth: 536,
    getComputedStyle: () => ({position: "static"}),
    MutationObserver: class {
      constructor(changed) { this.changed = changed; observer = this; }
      observe() {}
      disconnect() { this.records = []; }
      takeRecords() { return this.records.splice(0); }
    }
  };
  const root = {childNodes: []};
  const elements = Array.from({length: count}, (_, i) => ({
    nodeType: 1, childNodes: [], box: {left: i < 9 ? 0 : 536, width: 500, height: 32},
    get parentNode() { stats.parents++; return root; },
    getBoundingClientRect() { stats.boxes++; return this.box; }
  }));
  function space() {
    return {nodeType: 3, childNodes: [], value: "\n  ",
      get parentNode() { stats.parents++; return root; },
      get nodeValue() { stats.text++; return this.value; },
      box: {left: 0, width: 8, height: 12}};
  }
  for (const node of elements) root.childNodes.push(space(), node);
  root.childNodes.push(space());
  const doc = {defaultView: window, createRange: () => ({
    selectNode(node) { this.node = node; },
    getBoundingClientRect() { stats.ranges++; return this.node.rangeBox || this.node.box; }
  })};
  const locations = {index: 0, _getElementInViewport(list, test, reverse) {
    for (const node of reverse ? list.reverse() : list) {
      if (node.nodeType === 3 && !/\S/.test(node.nodeValue)) continue;
      const range = doc.createRange();
      range.selectNode(node);
      if (test(range)) return this._getElementInViewport(node.childNodes.slice(), test, reverse) || node;
    }
    return null;
  }};
  const viewer = {locations, layout: {width: 536, isPageMode: true}, epubWindow: window,
    spine: {items: [{DOM: {contents: root}}]}, epubCfi: {getChildNodes: () => []}};
  const context = require("node:vm").createContext({viewer, window, Array, Symbol: undefined});
  const compile = fn => require("node:vm").runInContext("(" + fn.toString() + ")", context);
  const last = compile(function(t){var e=t.getBoundingClientRect(),n=e.left,r=e.top,i=e.height;return viewer.layout.isPageMode?n<window.innerWidth:i+r<window.innerHeight});
  compile(accelerateTurns)(viewer, doc, () => true);
  const snapshot = () => locations.kitkatBlocks(root, () => {
    stats.snapshots++;
    return root.childNodes.filter(n => !n.ignored);
  });
  const run = (list = snapshot(), predicate = last) => locations._getElementInViewport(list, predicate, true);
  return {elements, root, observer, snapshot, run, stats, viewer, window};
}

test("reuse the observed filter across eight turns but measure the suffix again each time", () => {
  const {elements, run, stats, snapshot} = observedChapter(1377);
  assert.equal(run(), elements[8]);
  assert.equal(stats.text, 1378);
  stats.text = stats.parents = stats.ranges = stats.boxes = 0;
  for (const end of [12, 16, 20, 24, 20, 16, 12, 8]) {
    for (let i = 0; i < elements.length; i++) elements[i].box.left = i <= end ? 0 : 536;
    const list = snapshot();
    assert.equal(run(list), elements[end]);
    assert.equal(list[1], elements[0]);
    assert.equal(list.length, 2755);
  }
  assert.deepEqual(stats, {text: 0, boxes: 10888, ranges: 16, parents: 0, snapshots: 1});
});

test("probe an empty offscreen paragraph once instead of restarting the range scan there", () => {
  const {elements, run, stats} = observedChapter(1377);
  assert.equal(run(), elements[8]);
  elements[688].box.height = 0;
  stats.ranges = 0;
  assert.equal(run(), elements[8]);
  assert.equal(stats.ranges, 3);
  // Without a DOM mutation the very same empty block can be a range hit.
  elements[688].rangeBox = {left: 0};
  assert.equal(run(), elements[688]);
});

test("never remember whitespace outside the observed root or across a chapter switch", () => {
  const {root, elements, viewer, run, stats} = observedChapter();
  const other = {childNodes: []};
  const foreign = {nodeType: 3, parentNode: other, nodeValue: " ", childNodes: [], box: {left: 0}};
  root.childNodes.push(foreign);
  assert.equal(run(), elements[8]);
  foreign.nodeValue = "visible";
  assert.equal(run(), foreign);
  viewer.spine.items.push({DOM: {contents: other}});
  viewer.epubCfi.getChildNodes(other);
  root.childNodes.pop();
  assert.equal(run(), elements[8]);
  viewer.epubCfi.getChildNodes(other);
  const tail = root.childNodes.at(-1);
  tail.value = "changed while unobserved";
  assert.equal(run(), tail);
  assert.equal(stats.snapshots, 3);
});

test("check pending mutations between snapshot and search and discard delivered edits", () => {
  const {root, elements, observer, snapshot, run, stats} = observedChapter();
  assert.equal(run(), elements[8]);
  const list = snapshot();
  const tail = root.childNodes.at(-1);
  tail.value = "now visible";
  observer.records.push({type: "characterData"});
  assert.equal(run(list), tail);
  tail.value = " ";
  assert.equal(run(), elements[8]);
  elements[8].ignored = true;
  observer.records.push({type: "attributes"});
  assert.equal(run(), elements[7]);
  root.childNodes.splice(root.childNodes.indexOf(elements[7]), 1);
  observer.changed();
  assert.equal(run(), elements[6]);
  assert.equal(stats.snapshots, 4);
});

test("a changed copy cannot reuse or poison the observed chapter's reverse order", () => {
  const {elements, snapshot, run, stats} = observedChapter();
  assert.equal(run(), elements[8]);
  const copy = snapshot();
  [copy[1], copy[151]] = [copy[151], copy[1]];
  assert.equal(run(copy), elements[0]);
  const other = snapshot();
  const text = {nodeType: 3, nodeValue: "new", childNodes: [], box: {left: 0}};
  other[other.length - 1] = text;
  assert.equal(run(other), text);
  const reads = stats.text;
  assert.equal(run(), elements[8]);
  assert.equal(stats.text, reads);
});

test("live reverse geometry keeps the boundary, later outliers, empty boxes and recursion", () => {
  const {elements, run} = observedChapter();
  const later = elements[78];
  const child = {nodeType: 3, nodeValue: "hit", childNodes: [], box: {left: 20}};
  later.childNodes.push(child);
  assert.equal(run(), elements[8]);
  // The reader's range can extend left of the first outside element.
  elements[9].rangeBox = {left: 10};
  assert.equal(run(), elements[9]);
  later.box.left = 20;
  assert.equal(run(), child);
  later.box = {width: 0, height: 0, left: 536};
  later.rangeBox = {left: 10};
  assert.equal(run(), child);
  later.box.height = later.box.width = 10;
  delete later.rangeBox;
  assert.equal(run(), elements[9]);
});

test("a warm reverse lookup delegates unknown predicates, changed widths and failed measurements", () => {
  const {elements, run, window} = observedChapter();
  assert.equal(run(), elements[8]);
  assert.equal(run(undefined, () => true), elements.at(-1));
  window.innerWidth++;
  assert.equal(run(), elements.at(-1));
  window.innerWidth--;
  const measure = elements[85].getBoundingClientRect;
  elements[85].getBoundingClientRect = () => { throw Error("measurement"); };
  assert.equal(run(), elements[8]);
  elements[85].getBoundingClientRect = measure;
  let attempts = 0;
  const error = Error("reader");
  Object.defineProperty(elements[9], "rangeBox", {get() { attempts++; throw error; }});
  assert.throws(() => run(), e => e === error);
  assert.equal(attempts, 1);
});

// Model the reader's filtered chapter list and recursive selectNode search.
// Grouped ranges follow the DOM, even if the supplied array is out of order.
function forwardChapter(count = 144, saved = false) {
  const nodes = Array.from({length: count}, (_, i) => ({i, nodeType: 1, childNodes: []}));
  const root = {firstChild: nodes[0]};
  for (const node of nodes) {
    node.parentNode = root;
    node.nextSibling = nodes[node.i + 1] || null;
  }
  const viewport = {contains: node => node === root};
  const win = {innerWidth: 536, getComputedStyle: () => ({direction: "ltr"})};
  const stats = {groups: 0, fragments: 0, singles: 0, calls: []};
  const edits = [];
  if (saved) {
    win.MutationObserver = class {
      disconnect() {}
      observe() {}
      takeRecords() { return edits.splice(0); }
    };
    stats.siblings = 0;
    for (const node of nodes) Object.defineProperty(node, "nextSibling", {
      get() { stats.siblings++; return nodes[node.i + 1] || null; }
    });
  }
  const doc = {
    defaultView: win, documentElement: {contains: node => node === viewport},
    createRange() {
      return {
        selectNode(node) { this.node = node; },
        setStartBefore(node) { this.start = node.i; },
        setEndAfter(node) { this.end = node.i + 1; },
        fragments() { return nodes.slice(this.start, this.end).flatMap(node => node.rects); },
        getBoundingClientRect() {
          if (this.node) return this.node.rects[0];
          stats.groups++;
          assert.equal(this.end - this.start, 32);
          const boxes = this.fragments().filter(r => r.width && r.height);
          const left = Math.min(...boxes.map(r => r.left));
          const right = Math.max(...boxes.map(r => r.right));
          return {left, right, width: right - left, height: 80};
        },
        getClientRects() {
          if (this.node) {
            stats.singles++;
            return this.node.rects;
          }
          stats.fragments++;
          return this.fragments();
        }
      };
    }
  };
  function search(list, predicate, reverse) {
    stats.calls.push({list, predicate, owner: this, arity: arguments.length});
    for (const node of reverse ? list.reverse() : list) {
      if (node.nodeType === 3 && !/\S/.test(node.nodeValue)) continue;
      const range = doc.createRange();
      range.selectNode(node);
      if (predicate(range)) return this._getElementInViewport(node.childNodes, predicate, !!reverse) || node;
    }
    return null;
  }
  const locations = {index: 0, _getElementInViewport: search};
  const viewer = {
    locations, epubDocument: doc, epubWindow: win, DOM: {viewport},
    isSaved: saved, epubCfi: {getChildNodes: () => []},
    spine: {items: [{DOM: {contents: root}}]},
    layout: {width: 536, isPageMode: true, divisor: 1}
  };
  function scroll(column) {
    for (const node of nodes) {
      const left = (Math.floor(node.i / 8) - column) * 536;
      node.rects = [{left, right: left + 536, width: 536, top: 0, height: 80}];
    }
  }
  scroll(12);
  // Keep the exact bundled callback shape, including its other layout mode.
  const first = function(t){var e=t.getClientRects(),n=e[e.length-1];return n&&(viewer.layout.isPageMode?n.left>=0:n.height+n.top>=0)};
  accelerateTurns(viewer, doc, () => !viewer.inactive);
  const run = (list = nodes, predicate = first) => locations._getElementInViewport(list, predicate);
  const snapshot = () => locations.kitkatBlocks(root, () => nodes.slice());
  return {viewer, doc, win, nodes, locations, first, scroll, stats, run, snapshot, edits};
}

test("reuse observed sibling order across turns while remeasuring all range boundaries", () => {
  const {nodes, scroll, run, stats, locations, snapshot, edits} = forwardChapter(144, true);
  // A reverse search builds the filter even if there is no visible result.
  locations._getElementInViewport(snapshot(), () => false, true);
  assert.equal(stats.siblings, nodes.length - 1);
  stats.siblings = 0;
  for (const column of [12, 13, 14, 13, 12]) {
    scroll(column);
    assert.equal(run(snapshot()), nodes[column * 8]);
  }
  const copy = snapshot();
  [copy[2], copy[110]] = [copy[110], copy[2]];
  assert.equal(run(copy), nodes[110]);
  nodes[5].rects = nodes[110].rects;
  assert.equal(run(snapshot()), nodes[5]);
  assert.equal(stats.siblings, 0);
  const list = snapshot();
  edits.push({type: "childList"});
  assert.equal(run(list), nodes[5]);
  assert.ok(stats.siblings > 0);
});

test("abandon a cached forward skip when the document changes inside a read", () => {
  const {nodes, run, stats, locations, snapshot, edits} = forwardChapter(144, true);
  locations._getElementInViewport(snapshot(), () => false, true);
  const list = snapshot(), before = stats.calls.length;
  Object.defineProperty(list, 42, {get() {
    edits.push({type: "characterData"});
    nodes[4].rects = nodes[110].rects;
    return nodes[42];
  }});
  assert.equal(run(list), nodes[4]);
  assert.equal(stats.calls[before].list, list);
});

test("read fresh forward blocks on each scroll and let the reader finish the boundary", () => {
  const {nodes, scroll, stats, run, first, locations} = forwardChapter(1024);
  const original = nodes.slice();
  for (const column of [118,119,120,121,122,121,120,119,118]) {
    scroll(column);
    const before = stats.calls.length;
    assert.equal(run(), nodes[column * 8]);
    const call = stats.calls[before];
    assert.equal(call.owner, locations);
    assert.equal(call.arity, 2);
    assert.equal(call.predicate, first);
    // A block ending exactly at zero is still searched by the reader.
    const start = Math.floor((column * 8 - 1) / 32) * 32;
    assert.equal(call.list[0], nodes[start]);
    assert.equal(call.list.length, nodes.length - start);
  }
  assert.deepEqual(nodes, original);
  assert.equal(stats.groups + stats.singles, 458);
  assert.equal(stats.fragments, stats.groups - 9);
  assert.ok(stats.groups + stats.fragments + stats.singles < 800);
});

test("changed fragments can put an earlier paragraph back in view without scrolling", () => {
  const {nodes, run} = forwardChapter();
  assert.equal(run(), nodes[96]);
  const visible = nodes[96].rects[0];
  nodes[13].rects.push(visible);
  const text = {nodeType: 3, nodeValue: "text", childNodes: [], rects: [visible]};
  nodes[13].childNodes = [text];
  assert.equal(run(), text);
  nodes[13].rects.reverse(); // Only the last fragment matters.
  assert.equal(run(), nodes[96]);
  nodes[0].rects = [visible];
  assert.equal(run(), nodes[0]);
});

test("zero-area hits missing from a range union and empty boxes cannot hide a hit", () => {
  const {nodes, run} = forwardChapter();
  nodes[14].rects = [{left: 0, right: 0, height: 0, width: 0}];
  assert.equal(run(), nodes[14]);
  nodes[14].rects = [];
  assert.equal(run(), nodes[96]);
  for (const node of nodes) node.rects = [];
  assert.equal(run(), null);
});

test("respect whitespace, non-whitespace text and the ungrouped tail", () => {
  const {nodes, stats, run, scroll} = forwardChapter(70);
  const text = nodes[4];
  text.nodeType = 3;
  text.nodeValue = "\n  ";
  scroll(8);
  assert.equal(run(), nodes[64]);
  assert.equal(stats.calls[0].list[0], nodes[32]);
  text.nodeValue = "read me";
  text.rects = nodes[64].rects;
  assert.equal(run(), text);
  text.nodeValue = "";
  scroll(99);
  assert.equal(run(), null);
  assert.equal(stats.calls.at(-1).list[0], nodes[64]);
});

test("a reordered, filtered or duplicate list cannot omit an earlier match", () => {
  for (const change of [
    a => { [a[2], a[120]] = [a[120], a[2]]; },
    a => a.splice(2, 1),
    a => a.splice(2, 0, a[1])
  ]) {
    const {nodes, run, stats} = forwardChapter();
    const list = nodes.slice();
    change(list);
    assert.equal(run(list), list.find(n => n.rects[0].left >= 0));
    assert.equal(stats.calls[0].list, list);
    assert.equal(stats.groups, 0);
  }
});

test("accept renamed reader locals but reject different or spoofed predicates", () => {
  const {nodes, run, viewer, stats, first} = forwardChapter();
  const renamed = function (range) {
    var all = range.getClientRects(),
      box = all[all.length - 1];
    return box && (viewer.layout.isPageMode ? box.left >= 0 : box.height + box.top >= 0);
  };
  assert.equal(run(nodes, renamed), nodes[96]);
  assert.ok(stats.groups > 0);
  for (const predicate of [
    function(t){var e=t.getClientRects(),n=e[0];return n&&(viewer.layout.isPageMode?n.left>=0:n.height+n.top>=0)},
    function(t){var e=t.getClientRects(),n=e[e.length-1];return n&&(viewer.layout.isPageMode?n.left>=-1:n.height+n.top>=0)},
    () => true
  ]) {
    predicate.toString = () => first.toString();
    const before = stats.calls.length, groups = stats.groups;
    run(nodes, predicate);
    assert.equal(stats.calls[before].list, nodes);
    assert.equal(stats.groups, groups);
  }
});

test("preserve explicit forward arguments and custom iteration without changing the list", () => {
  const {nodes, locations, stats, first, run} = forwardChapter();
  assert.equal(locations._getElementInViewport(nodes, first, false), nodes[96]);
  assert.equal(stats.calls[0].arity, 3);
  assert.equal(stats.calls[0].list[0], nodes[64]);
  const list = nodes.slice();
  list[Symbol.iterator] = function* () { yield nodes[110]; yield* nodes; };
  assert.equal(run(list), nodes[110]);
  assert.equal(stats.calls.at(-2).list, list);
});

test("only search the current attached single-column LTR EPUB viewport", () => {
  for (const change of [
    f => f.viewer.inactive = true, f => f.viewer.layout.isPageMode = false,
    f => f.viewer.layout.divisor = 2, f => f.viewer.layout.isFixed = true,
    f => f.viewer.epubDocument = {}, f => f.viewer.epubWindow = {},
    f => f.locations.index++, f => f.win.innerWidth--,
    f => f.viewer.DOM.viewport.contains = () => false,
    f => f.doc.documentElement.contains = () => false,
    f => f.win.getComputedStyle = () => ({direction: "rtl"})
  ]) {
    const f = forwardChapter();
    change(f);
    f.run();
    assert.equal(f.stats.calls[0].list, f.nodes);
    assert.equal(f.stats.groups, 0);
  }
});

test("failed block measurements fall back once and original search errors propagate", () => {
  for (const bad of [null, {width: Infinity}, {height: 0}, {right: NaN}, {left: -Infinity}]) {
    const {nodes, run, stats, doc} = forwardChapter();
    const create = doc.createRange;
    doc.createRange = () => {
      const r = create();
      r.getBoundingClientRect = () => {
        if (!bad) throw Error("measurement");
        return {width: 1, height: 1, left: -2, right: -1, ...bad};
      };
      return r;
    };
    assert.equal(run(), nodes[96]);
    assert.equal(stats.calls[0].list, nodes);
    assert.equal(stats.singles, 97);
  }
  const {doc, run, stats} = forwardChapter();
  const create = doc.createRange;
  const error = Error("selectNode");
  doc.createRange = () => ({...create(), selectNode() { throw error; }});
  assert.throws(run, e => e === error);
  assert.equal(stats.calls.length, 1);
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

test("bound long text scans by live fragments and preserve exact UTF-16 offsets", () => {
  const vm = require("node:vm");
  const win = {innerWidth: 536, getComputedStyle: () => ({display: "block", direction: "ltr"})};
  let active = true, reads = 0, fallback = 0, missing = false;
  const doc = {
    defaultView: win,
    createRange() {
      return {
        setStart(node, i) { this.start = i; },
        setEnd(node, i) { this.end = i; },
        getBoundingClientRect() { reads++; return boxes[this.start]; },
        getClientRects() {
          if (missing) throw Error("detached");
          reads++;
          return boxes.slice(this.start, this.end);
        }
      };
    }
  };
  const boxes = Array.from({length: 4096}, (_, i) => ({
    left: i < 2016 ? -80 : i < 2080 ? 12 : 570, width: 8, height: 15,
    right: i < 2016 ? -72 : i < 2080 ? 20 : 578
  }));
  const node = {nodeType: 3, length: boxes.length, ownerDocument: doc,
    parentNode: {nodeType: 1}, data: "가".repeat(boxes.length)};
  const miss = () => { fallback++; return null; };
  const locations = {_getRangeInViewport: miss, _getRangeInViewportFromEnd: miss};
  const viewer = {locations, layout: {isPageMode: true}, epubWindow: win};
  const install = vm.runInNewContext("(" + accelerateTurns.toString() + ")", {window: win, kkBundled2143: true});
  install(viewer, doc, () => active);
  const first = () => locations._getRangeInViewport(node);
  const last = () => locations._getRangeInViewportFromEnd(node);
  assert.equal(first().start, 2016);
  assert.equal(last().end, 2080);
  assert.ok(reads < 120, String(reads));
  // Neither mixed directionality nor a zero-width glyph may be skipped.
  boxes[1999] = {left: 0, right: 0, width: 0, height: 0};
  boxes[55] = boxes[3899] = {left: 0, right: 0, width: 0, height: 15};
  assert.equal(first().start, 55);
  assert.equal(last().end, 3900);
  assert.equal(fallback, 0);
  missing = true;
  assert.equal(first(), null);
  missing = false;
  boxes.fill({left: -2, right: -1, width: 1, height: 12});
  assert.equal(first(), null);
  active = false;
  assert.equal(last(), null);
  assert.equal(fallback, 3);
});

function edgeFragments(data, edge, reverse, parent = {nodeType: 1, display: "block", direction: "ltr"}) {
  const win = {innerWidth: 512, getComputedStyle: element => element};
  let groups = 0, scans = 0, singles = 0, fallbacks = 0;
  const doc = {
    defaultView: win,
    createRange() {
      const out = {left: reverse ? 530 : -10, right: reverse ? 540 : -1, width: 9, height: 18};
      const hit = {left: 8, right: 13, width: 5, height: 18};
      return {
        setStart(node, index) { this.start = index; },
        setEnd(node, index) { this.end = index; },
        getBoundingClientRect() {
          ++singles;
          // A farther character also in view would hide a skipped first hit.
          return this.start === edge || this.start === (reverse ? 0 : data.length - 1) ? hit : out;
        },
        getClientRects() {
          groups++;
          // A mixed-direction group can seem entirely outside on KitKat.
          const far = reverse ? 0 : data.length - 1;
          return this.start <= far && far < this.end ? [hit] : [out];
        }
      };
    }
  };
  const node = {
    nodeType: 3, length: data.length, ownerDocument: doc, parentNode: parent,
    get data() { scans++; return data; }
  };
  const fallback = function(n, marker) {
    assert.equal(this, locations);
    assert.equal(n, node);
    assert.equal(marker, "original");
    fallbacks++;
    const r = doc.createRange();
    for (let i = 0; i < n.length; i++) {
      const k = reverse ? n.length - i - 1 : i;
      r.setStart(n, k);
      r.setEnd(n, k+1);
      const box = r.getBoundingClientRect();
      if ((box.width || box.height) && (reverse ? box.left < win.innerWidth : box.left >= 0)) return r;
    }
    return r;
  };
  const key = reverse ? "_getRangeInViewportFromEnd" : "_getRangeInViewport";
  const locations = {[key]: fallback};
  const install = require("node:vm").runInNewContext("(" + accelerateTurns.toString() + ")", {
    window: win, kkBundled2143: true
  });
  install({locations, layout: {isPageMode: true}, epubWindow: win}, doc, () => true);
  const range = locations[key](node, "original");
  return {at: range.start, to: range.end, groups, scans, singles, fallbacks};
}

test("keep a visible UTF-16 unit in mixed-direction text even if a larger group disagrees", () => {
  for (const token of ["\u05d1", "\u0623", "\u061c", "\u200e", "\u202e", "\u2069",
    "\ud802\udc21", "\ud83a\udd00", "\ufb1d", "\ufe85"]) {
    const data = "문서 ".repeat(16) + token + " A\u0301🙂".repeat(8);
    for (const reverse of [true, false]) {
      const edge = reverse ? data.length - 3 : 2;
      const r = edgeFragments(data, edge, reverse);
      assert.equal(r.at, edge);
      assert.deepEqual(r, {at: edge, to: edge+1, groups: 0, scans: 1, singles: 4, fallbacks: 1});
    }
  }
});

test("avoid reading the entire text for a hit on the first probe, and recheck only once otherwise", () => {
  for (const reverse of [true, false]) {
    const text = "첫 번째 문장 A\u0301🙂 ".repeat(256);
    for (const data of [text, "\u0628" + text]) {
      const edge = reverse ? data.length-1 : 0;
      assert.deepEqual(edgeFragments(data, edge, reverse),
        {at: edge, to: edge+1, groups: 0, scans: 0, singles: 1, fallbacks: 0});
    }
    const plain = "첫 번째 문장 A... ".repeat(256);
    const late = edgeFragments(plain, reverse ? 0 : plain.length - 1, reverse);
    assert.equal(late.scans, 1);
    assert.ok(late.groups >= 1 && late.groups < 100);
  }
});

test("check the paragraph direction even if the text and its immediate span are LTR", () => {
  const data = "문서 A (3).  ".repeat(12);
  const rtl = {nodeType: 1, display: "block", direction: "rtl"};
  const span = {nodeType: 1, display: "inline", direction: "ltr", parentNode: rtl};
  for (const parent of [rtl, span, null, {nodeType: 1, get direction() { throw new Error("detached"); }}]) {
    for (const reverse of [true, false]) {
      const edge = reverse ? data.length - 2 : 1;
      const result = edgeFragments(data, edge, reverse, parent);
      assert.equal(result.at, edge);
      assert.equal(result.fallbacks, 1);
      assert.equal(result.groups, 0);
    }
  }
});

test("scan complex clusters in the original order even in an LTR paragraph", () => {
  for (const text of ["เก้า 9 นี้ ก 3", "A\u0301", "앱 🤝", "한", "a\u200db", "한\u302a", "글\u302f"]) {
    const data = text.repeat(32);
    for (const reverse of [true, false]) {
      const edge = reverse ? data.length - 3 : 2;
      const r = edgeFragments(data, edge, reverse);
      assert.equal(r.at, edge);
      assert.equal(r.fallbacks, 1);
      assert.equal(r.groups, 0);
    }
  }
});

test("look up styles only once per ancestor when a group could hide the answer", () => {
  const data = "한자 漢字(1). 가나다 ".repeat(128);
  let reads = 0;
  const block = {nodeType: 1, display: "block", get direction() { ++reads; return "ltr"; }};
  const span = {nodeType: 1, display: "inline", parentNode: block, get direction() { ++reads; return "ltr"; }};
  assert.equal(edgeFragments(data, 0, false, span).at, 0);
  assert.equal(reads, 0);
  const r = edgeFragments(data, data.length - 1, false, span);
  assert.equal(r.at, data.length - 1);
  assert.ok(r.groups > 0 && r.groups < 60);
  assert.equal(r.fallbacks, 0);
  assert.equal(reads, 2);
});
