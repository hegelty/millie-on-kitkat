const test = require("node:test");
const assert = require("node:assert/strict");
const installPreview = require("./epub-preview.cjs");

function fixture(measured = true, install = installPreview) {
  const events = {}, nodes = [], observed = new Set(), selection = {isCollapsed: true};
  const style = {
    setProperty(key, value) { this[key] = value; },
    removeProperty(key) { delete this[key]; }
  };
  const viewport = {
    style,
    getBoundingClientRect() { return {left: -1500 + (parseInt(style.left, 10) || 0)}; }
  };
  const contents = {querySelectorAll: () => nodes};
  const item = {load: true, DOM: {contents, html: {offsetLeft: 500, offsetWidth: 2000}}};
  const viewer = {
    DOM: {viewport}, layout: {width: 500, isPageMovable: true, isPageMode: true, divisor: 1},
    epubDocument: {}, isLoad: true, locations: {index: 0, currentPage: 4, totalPage: 10},
    spine: {items: [item]}, scrollLeft: () => 1500,
    epubWindow: {
      innerWidth: 500,
      getComputedStyle: () => ({direction: "ltr"}),
      getSelection: () => selection,
      MutationObserver: class {
        constructor(callback) { this.notify = callback; }
        observe(target) { observed.add(target); events.mutation = this.notify; }
        disconnect() { observed.clear(); delete events.mutation; }
      }
    },
    on(key, listener) { events[key] = listener; }
  };
  install(viewer, () => !viewer.isDestroy && viewer.layout.width === 500, measured);
  function restored() {
    assert.equal(observed.size, 0);
    assert.equal(style.left, undefined);
    assert.equal(style.position, undefined);
    assert.equal(events.mutation, undefined);
  }
  return {viewer, item, style, nodes, selection, events, observed, restored, preview: viewer.kitkatPreview};
}

function boundary(delta = 1) {
  const f = fixture();
  const {item, viewer} = f;
  const nodes = [];
  const other = {load: true, DOM: {contents: {querySelectorAll: () => nodes}, html: {}}};
  viewer.layout.height = 800;
  viewer.spine.items = delta === 1 ? [item, other] : [other, item];
  viewer.locations.index = delta === 1 ? 0 : 1;
  for (const chapter of viewer.spine.items) {
    chapter.isVisible = true;
    chapter.width = chapter === item ? 500 : 1000;
    chapter.DOM.contents.parentNode = chapter.DOM.body = {style: {}};
    Object.assign(chapter.DOM.html, {
      parentNode: viewer.DOM.viewport, classList: {contains: key => key === "visible"},
      offsetLeft: chapter === item ? 1500 : delta === 1 ? 2000 : 500,
      offsetWidth: chapter.width, offsetTop: 0, offsetHeight: 800
    });
  }
  return {...f, other, otherNodes: nodes};
}

test("only adjacent measured chapters can be captured for a confirmed native turn", () => {
  for (const delta of [1, -1]) {
    const {viewer, item, other, observed, preview, restored, style} = boundary(delta);
    const original = {...viewer.locations};
    assert.equal(preview.begin(delta), 2);
    assert.equal(style.left, -500 * delta + "px");
    assert.deepEqual(observed, new Set([item.DOM.contents, other.DOM.contents]));
    assert.equal(preview.finish(), 4);
    assert.deepEqual(viewer.locations, original);
    restored();
  }
});

test("a changed chapter, a gap, clipping or a mutation invalidates both sides of a capture", () => {
  for (const delta of [1, -1]) {
    for (const change of [
      f => f.item.isVisible = false,
      f => f.other.DOM.body.style.display = "none",
      f => f.other.DOM.contents.parentNode = null,
      f => f.other.DOM.html.offsetLeft++,
      f => f.other.DOM.html.offsetTop++,
      f => f.other.DOM.html.offsetHeight--,
      f => f.other.DOM.html.offsetWidth--,
      f => f.other.DOM.html.classList.contains = () => false,
      f => f.other.DOM.html.parentNode = null,
      f => f.other.load = false
    ]) {
      const f = boundary(delta);
      assert.equal(f.preview.begin(delta), 2);
      change(f);
      assert.equal(f.preview.finish(), 0);
      assert.equal(f.preview.begin(delta), 0);
      f.restored();
    }
    const f = boundary(delta);
    assert.equal(f.preview.begin(delta), 2);
    f.events.mutation();
    assert.equal(f.preview.finish(), 0);
    f.restored();
    assert.equal(f.preview.begin(delta), 2);
    f.item.DOM.html.offsetLeft++;
    assert.equal(f.preview.finish(), 0);
    assert.equal(f.preview.begin(delta), false);
    f.restored();
  }
});

test("an illustrated chapter can finish a slow paint but still has a bounded fallback", t => {
  t.mock.timers.enable({apis: ["setTimeout"]});
  const f = boundary();
  assert.equal(f.preview.begin(1), 2);
  t.mock.timers.tick(420);
  assert.equal(f.preview.finish(), 4);
  f.restored();
  assert.equal(f.preview.begin(1), 2);
  t.mock.timers.tick(651);
  assert.equal(f.preview.finish(), 0);
  f.restored();
});

test("an image may only cross a boundary after load and with native confirmation", () => {
  for (const key of ["nodes", "otherNodes"]) {
    for (const delta of [1, -1]) {
      const f = boundary(delta);
      const x = key === "nodes" ? 0 : delta * 500;
      const image = {nodeName: "IMG", complete: true, naturalWidth: 400, hasAttribute: () => false,
        getBoundingClientRect: () => ({left: x, right: x + 500})};
      f[key].push(image);
      assert.equal(f.preview.begin(delta), 2);
      assert.equal(f.preview.finish(), 4);
      for (const change of [{nodeName: "A"}, {complete: false}, {naturalWidth: 0},
        ...["onclick", "role", "ismap", "usemap"].map(key => ({hasAttribute: name => name === key}))]) {
        f[key][0] = {...image, ...change};
        assert.equal(f.preview.begin(delta), false);
        f.restored();
      }
    }
  }
});

test("only a verified saved row enables a downloaded reader, while the bundled reader still works", () => {
  for (const bundled of [false, true]) {
    const install = require("node:vm").runInNewContext("(" + installPreview.toString() + ")", {
      kkBundled2143: bundled, setTimeout, clearTimeout
    });
    for (const measured of [null, false, true, 1]) {
      const {preview} = fixture(measured, install);
      assert.equal(!!preview, bundled || measured === true);
    }
  }
  assert.equal(fixture(false).preview, undefined);
});

test("a chapter edge preserves the reverse turn without moving or painting past the boundary", () => {
  for (const delta of [1, -1]) {
    const {item, viewer, preview, restored} = fixture();
    const html = item.DOM.html;
    if (delta === 1) html.offsetWidth = 1500;
    else html.offsetLeft = 1500;
    const original = {...viewer.locations};
    assert.equal(preview.begin(delta), 0);
    assert.equal(preview.busy(), false);
    restored();
    assert.equal(preview.begin(-delta), true);
    assert.equal(preview.finish(), 4);
    restored();
    assert.deepEqual(viewer.locations, original);
    html.offsetWidth = 500;
    html.offsetLeft = 1500;
    assert.equal(preview.begin(1), 0);
    assert.equal(preview.begin(-1), 0);
    restored();
  }
});

test("both directions paint a column without committing a scroll or changing the CFI", () => {
  const {viewer, preview, style, restored} = fixture();
  const original = {...viewer.locations};
  for (const delta of [1, -1]) {
    assert.equal(preview.begin(delta), true);
    assert.equal(preview.busy(), true);
    assert.equal(style.left, -500 * delta + "px");
    assert.equal(preview.finish(), 4);
    assert.equal(preview.busy(), false);
    restored();
    assert.equal(preview.finish(), 0);
    assert.deepEqual(viewer.locations, original);
  }
});

test("book boundaries are temporary but an invalid location disables previews", () => {
  const {viewer, preview, restored} = fixture();
  viewer.locations.totalPage = viewer.locations.currentPage;
  assert.equal(preview.begin(1), 0);
  restored();
  assert.equal(preview.begin(-1), true);
  assert.equal(preview.finish(), 4);
  viewer.locations.totalPage--;
  assert.equal(preview.begin(-1), false);
  restored();
});

test("failed or superseded paints keep the reader's own inline styles", () => {
  const {viewer, preview, style, restored} = fixture();
  assert.equal(preview.begin(1), true);
  assert.equal(preview.begin(-1), true);
  assert.equal(style.left, "500px");
  preview.cancel();
  restored();
  viewer.DOM.viewport.getBoundingClientRect = () => ({left: 4});
  assert.equal(preview.begin(1), false);
  restored();
  style.left = "18px";
  assert.equal(preview.begin(1), false);
  assert.equal(style.left, "18px");
});

test("no preview is installed in an inaccessible frame", () => {
  const {viewer} = fixture();
  delete viewer.kitkatPreview;
  viewer.epubWindow.getSelection = () => { throw new Error("unavailable"); };
  installPreview(viewer, () => true, true);
  assert.equal(viewer.kitkatPreview, undefined);
});

test("never use shifted content after input, navigation, resize, detach or mutation", () => {
  for (const key of ["touchstart", "relocate", "resize", "destroy", "mutation"]) {
    const {preview, events, restored} = fixture();
    assert.equal(preview.begin(1), true);
    events[key]();
    restored();
    assert.equal(preview.finish(), 0);
  }
});

test("transient geometry is restored even when native code drops a callback", t => {
  t.mock.timers.enable({apis: ["setTimeout"]});
  const {preview, restored} = fixture();
  assert.equal(preview.begin(-1), true);
  t.mock.timers.tick(351);
  restored();
  assert.equal(preview.finish(), 0);
});

test("a scroll keeps the real column in place until both CFIs have been measured", () => {
  const {preview, events, restored} = fixture();
  assert.equal(preview.begin(1), true);
  events.relocate();
  restored();
  assert.equal(preview.finish(), 0);
  for (const delta of [1, -1]) {
    assert.equal(preview.begin(delta), -1);
    assert.equal(preview.busy(), false);
    restored();
  }
  events.relocated();
  assert.equal(preview.begin(-1), true);
  assert.equal(preview.finish(), 4);
  restored();
});

test("an invalidated row, a changed page or a failed geometry read rejects the result", () => {
  for (const change of [v => v.layout.width++, v => v.locations.currentPage++,
    v => { v.scrollLeft = () => 2000; }]) {
    const {preview, viewer, restored} = fixture();
    assert.equal(preview.begin(1), true);
    change(viewer);
    assert.equal(preview.finish(), 0);
    restored();
  }
  const {preview, viewer, restored} = fixture();
  viewer.DOM.viewport.getBoundingClientRect = () => { throw Error("detached"); };
  assert.equal(preview.begin(1), false);
  restored();
});

test("restrict previews to an unselected, noninteractive page in the same text chapter", () => {
  for (const change of [
    f => f.selection.isCollapsed = false,
    f => f.viewer.isSettingMode = true,
    f => f.viewer.layout.divisor = 2,
    f => f.viewer.layout.isFixed = true,
    f => f.viewer.layout.isPageMovable = false,
    f => f.viewer.layout.isPageMode = false,
    f => f.viewer.isLoad = false,
    f => f.viewer.animations = {turnEffect: "slide"},
    f => f.viewer.locations.freezeCfi = true,
    f => f.item.DOM.html.offsetWidth = 1499,
    f => f.item.DOM.html.offsetLeft = 1501,
    f => f.nodes.push({getBoundingClientRect: () => ({left: 500, right: 600})}),
    f => f.nodes.push({getBoundingClientRect: () => ({left: 400, right: 420})})
  ]) {
    const f = fixture();
    change(f);
    assert.equal(f.preview.begin(1), false);
    f.restored();
  }
});
