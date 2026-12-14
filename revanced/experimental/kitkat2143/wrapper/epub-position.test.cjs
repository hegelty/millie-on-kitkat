const assert = require("node:assert/strict");
const test = require("node:test");
const position = require("./epub-position.cjs");

function fixture() {
  let left = 3 * 536;
  const events = {};
  const calls = [];
  const items = [472, 1018].map(end => ({
    load: true, width: 1072,
    DOM: {
      html: {offsetWidth: 1072, getBoundingClientRect() { return {left: this.offsetLeft - left}; }},
      body: {scrollWidth: 1018}, contents: {firstChild: {}, end}
    },
    _getTextWidth() { return this.DOM.body.scrollWidth; },
    setWidth(w) { this.width = w; calls.push("shrink"); }
  }));
  items[0].DOM.html.offsetLeft = 0;
  Object.defineProperty(items[1].DOM.html, "offsetLeft", {get() { return items[0].width; }});
  const viewer = {
    options: {href: "saved"}, DOM: {viewport: {}}, spine: {items},
    layout: {width: 536, divisor: 1, isPageMode: true},
    epubDocument: {
      defaultView: {getComputedStyle: () => ({direction: "ltr"})},
      createRange() { return {
        selectNodeContents(node) { this.node = node; },
        getBoundingClientRect() { return {right: 0, width: 0, height: 0}; },
        getClientRects() {
          const t = items.find(item => item.DOM.contents === this.node);
          return [{right: this.node.end + t.DOM.html.offsetLeft - left, width: this.node.end, height: 600}];
        }
      }; }
    },
    epubCfi: {isCfiStr: s => s === "saved", parse: () => ({chapterIndex: 1})},
    getPage: () => 2, locations: {_relocated: () => calls.push("relocated")},
    scrollLeft: () => left, scrollTo(x) { left = x; }, forceUpdate() { calls.push("update"); },
    on(k, fn) { events[k] = fn; }, off(k) { delete events[k]; }
  };
  const settle = position(viewer, {resizeRow() { calls.push("resize"); }});
  return {items, viewer, settle, events, calls};
}

test("measure all boxes before writes and resolve the opening CFI against the new widths", () => {
  const {items, viewer, settle, calls} = fixture();
  settle(true);
  assert.deepEqual(calls, ["shrink", "resize", "update", "relocated"]);
  assert.deepEqual(items.map(t => t.width), [536, 1072]);
  assert.equal(viewer.scrollLeft(), 536);
  assert.equal(viewer.kitkatRequestedLocation, undefined);
});

test("a touch or a mismatched range keeps the current content in view", () => {
  for (const change of [f => f.events.touchstart(), f => f.viewer.getPage = () => 1,
    f => f.viewer.getPage = () => { throw Error(); }, f => f.viewer.kitkatRequestedLocation(3)]) {
    const f = fixture();
    change(f);
    f.settle(true);
    assert.equal(f.viewer.scrollLeft(), 1072);
  }
});

test("keep partial pages, empty chapters, failed loads, fixed layouts and spreads intact", () => {
  for (const change of [f => f.items[0].DOM.contents.end = 537, f => f.items[0].DOM.contents.end = 0,
    f => f.viewer.layout.isFixed = true, f => f.viewer.layout.divisor = 2, f => f.items[1].load = false,
    f => f.viewer.layout.isPageMode = false, f => f.items[0].DOM.contents.firstChild = null]) {
    const f = fixture();
    change(f);
    f.settle(true);
    assert.deepEqual(f.items.map(t => t.width), [1072, 1072]);
  }
  const f = fixture();
  f.settle(false);
  assert.deepEqual(f.calls, []);
});

test("late width checks retain a correction but never hide newly laid-out content", () => {
  const {viewer, items, settle} = fixture();
  const first = items[0];
  first._getTextWidth = () => 1018;
  settle(true);
  first.DOM.html.offsetWidth = first.width;
  assert.equal(first._getTextWidth(viewer.layout), 536);
  assert.equal(first._getTextWidth({...viewer.layout, divisor: 2}), 1018);
  first.DOM.contents.end = 560;
  assert.equal(first._getTextWidth(viewer.layout), 1018);
});

test("a later native request replaces the initial target until the user turns a page", () => {
  const {viewer, settle, events} = fixture();
  events.touchstart();
  viewer.kitkatRequestedLocation("saved");
  settle(true);
  assert.equal(viewer.scrollLeft(), 536);
  assert.equal(events.touchstart, undefined);
});

test("recompute stale widths, even when a short chapter was already cached as one page", () => {
  const {viewer, items, settle, events} = fixture();
  events.touchstart();
  items[0].width = 536;
  items[0].DOM.html.offsetWidth = 536;
  items[0]._getTextWidth = () => 1018;
  items[1]._getTextWidth = () => 1554;
  items[1].DOM.body.scrollWidth = 1554;
  items[1].DOM.contents.end = 1500;
  settle(true);
  assert.deepEqual(items.map(i => i.width), [536, 1608]);
  assert.equal(items[0]._getTextWidth(viewer.layout), 536);
});

test("a late font reflow can change the opening column until a new touch or native request", () => {
  const vm = require("node:vm");
  for (const cancel of ["touch", "request", "resize", "destroy", "move", "none"]) {
    const timers = new Map();
    const install = vm.runInNewContext("(" + position.toString() + ")", {
      window: {},
      setTimeout(f) { timers.set(1, f); return 1; },
      clearTimeout(id) { timers.delete(id); }
    });
    const {viewer, events} = fixture();
    install(viewer, {})(true);
    assert.equal(viewer.scrollLeft(), 536);
    viewer.getPage = () => 3;
    if (cancel === "touch") events.touchstart();
    if (cancel === "request") viewer.kitkatRequestedLocation(2);
    if (cancel === "resize") viewer.layout.width = 320;
    if (cancel === "destroy") viewer.isDestroy = true;
    if (cancel === "move") viewer.scrollTo(0);
    for (let i = 0; i < 3; i++) timers.get(1)?.();
    assert.equal(viewer.scrollLeft(), cancel === "move" ? 0 : cancel === "none" ? 1072 : 536);
    assert.equal(timers.size, 0);
    assert.equal(events.touchstart, undefined);
    assert.equal(viewer.kitkatRequestedLocation, undefined);
  }
});


test("empty trailing text at viewport zero is not content in an offscreen chapter", () => {
  const {viewer, items, settle} = fixture();
  items[0].DOM.contents.lastChild = {nodeType: 3};
  settle(true);
  assert.equal(items[0].width, 536);
  assert.equal(items[0]._getTextWidth(viewer.layout), 536);
});
