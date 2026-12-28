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
        assert.equal(f.preview.begin(delta), 0);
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

// Page 4 of 10, with a live offset and one clock for timers and Date.
function moving(t) {
  let now = 10000;
  t.mock.timers.enable({apis: ["setTimeout"]});
  t.mock.method(Date, "now", () => now);
  const f = fixture();
  f.left = 1500;
  f.viewer.scrollLeft = () => f.left;
  f.advance = ms => { while (ms-- > 0) { now++; t.mock.timers.tick(1); } };
  f.block = ms => { now += ms; };
  f.arrive = left => {
    f.left = left;
    f.events.relocate();
    f.advance(191);
    return f.preview.opened();
  };
  return f;
}

test("a turn is confirmed once at its live column, after it has settled", t => {
  const f = moving(t);
  const original = {...f.viewer.locations};
  f.preview.expect(1, 5);
  f.advance(300);
  assert.equal(f.preview.opened(), 0); // The command returned without a move.
  f.left = 2000;
  f.events.relocate();
  f.advance(1);
  assert.equal(f.preview.opened(), -190);
  f.advance(189);
  assert.equal(f.preview.opened(), -1);
  f.advance(1);
  assert.equal(f.preview.opened(), 5);
  assert.equal(f.preview.opened(), 0);
  assert.deepEqual(f.viewer.locations, original);
  f.restored();
});

test("the late move of an unannounced turn does not confirm the turn after it", t => {
  const f = moving(t);
  // The turn to page 5 was shown from a kept frame and has yet to move.
  f.preview.expect(1, 6);
  f.advance(300);
  assert.equal(f.arrive(2000), 0);
  assert.equal(f.arrive(2500), 6);
  // Without the counted destination, page 5 passes for page 6.
  f.left = 1500;
  f.preview.expect(1, 0);
  f.advance(300);
  assert.equal(f.arrive(2000), 5);
});

test("a counted destination the reader already stands on does not confirm a reversal", t => {
  const f = moving(t);
  // The turn to page 5 was dropped or is late. This one is counted back to 4.
  f.preview.expect(-1, 4);
  f.advance(300);
  assert.equal(f.preview.opened(), 0);
  // Dropped: the reader ends on page 3, not on the counted page.
  assert.equal(f.arrive(1000), 0);
  // Late: it passes page 5 and returns. The next turn is confirmed again.
  assert.equal(f.arrive(2000), 0);
  assert.equal(f.arrive(1500), 0);
  f.preview.expect(1, 5);
  assert.equal(f.arrive(2000), 5);
});

test("overlapping turns from an unknown column stay unconfirmed for a bounded time", t => {
  const f = moving(t);
  f.preview.expect(1, 0);
  f.advance(120);
  f.preview.expect(1, 0);
  assert.equal(f.arrive(2000), 0);
  assert.equal(f.arrive(2500), 0);
  f.advance(4500);
  f.preview.expect(1, 0);
  assert.equal(f.arrive(3000), 7);
});

test("a command the reader dropped does not end the previews for good", t => {
  const f = moving(t);
  f.preview.expect(1, 6); // The turn to page 5 was dropped, not late.
  assert.equal(f.arrive(2000), 0);
  f.advance(4500);
  f.preview.expect(1, 7);
  assert.equal(f.arrive(2500), 6);
});

test("a turn past either end stays on its column and does not affect the next one", t => {
  const f = moving(t);
  f.left = 4500;
  f.preview.expect(1, 11);
  f.advance(20);
  f.preview.expect(-1, 10); // Counted from page 11, which does not exist.
  assert.equal(f.arrive(4000), 9);
  f.left = 0;
  f.preview.expect(-1, 0);
  f.advance(191);
  assert.equal(f.preview.opened(), 1);
  f.preview.expect(1, 2);
  assert.equal(f.arrive(500), 2);
});

test("time in which the renderer was blocked after the move does not count as settled", t => {
  const f = moving(t);
  f.preview.expect(1, 5);
  f.left = 2000;
  f.advance(1);
  f.block(400);
  assert.equal(f.preview.opened(), -190);
  f.advance(190);
  assert.equal(f.preview.opened(), 5);
});

test("a changed layout or a failed read never confirms and never throws into the command", t => {
  const f = moving(t);
  f.preview.expect(1, 5);
  f.left = 2000;
  f.advance(191);
  f.viewer.layout.width++;
  assert.equal(f.preview.opened(), 0);
  f.viewer.layout.width--;
  f.viewer.scrollLeft = () => { throw new Error("detached"); };
  assert.equal(f.preview.opened(), 0);
  assert.doesNotThrow(() => f.preview.expect(1, 6));
  assert.equal(f.preview.opened(), 0);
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
    f => f.item.DOM.html.offsetLeft = 1501
  ]) {
    const f = fixture();
    change(f);
    assert.equal(f.preview.begin(1), false);
    f.restored();
  }
});

test("resume previewing after interactive content leaves the current and target pages", () => {
  for (const delta of [1, -1]) {
    for (const x of [40, 400, delta * 500]) {
      const f = fixture();
      let left = x;
      for (const nodeName of ["A", "MARK", "BUTTON", "IMG"]) {
        f.nodes[0] = {nodeName, complete: true, naturalWidth: 40, hasAttribute: () => false,
          getBoundingClientRect: () => ({left, right: left + 40})};
        assert.equal(f.preview.begin(delta), 0);
        assert.equal(f.preview.finish(), 0);
        f.restored();
      }
      left = delta === 1 ? -80 : 520;
      assert.equal(f.preview.begin(delta), true);
      assert.equal(f.preview.finish(), 4);
      f.restored();
    }
  }
});

test("an oversized node list skips its pages without reading their rectangles", () => {
  const f = fixture();
  const node = {getBoundingClientRect() { throw new Error("too many rectangles"); }};
  f.nodes.push(...Array(129).fill(node));
  assert.equal(f.preview.begin(-1), 0);
  f.restored();
  f.nodes.length = 0;
  assert.equal(f.preview.begin(-1), true);
  assert.equal(f.preview.finish(), 4);
  f.restored();
});

test("passing the last column on the way out does not confirm a queued return", t => {
  const f = moving(t);
  for (const kept of [false, true]) {
    f.left = 1500;
    if (!kept) f.preview.expect(1, 5);
    f.advance(130);
    f.preview.expect(-1, 4);
    f.advance(130);
    f.preview.expect(1, 5);
    f.advance(575);
    assert.equal(f.preview.opened(), 0);
    assert.equal(f.arrive(2000), 0); // First arrival at 5.
    assert.equal(f.arrive(2000), 0); // Repeated events are not a return.
    assert.equal(f.arrive(1500), 0);
    assert.equal(f.arrive(2000), 5);
    assert.equal(f.preview.opened(), 0);
  }
});

test("a missed intermediate move leaves the frame unknown until a fresh command", t => {
  const f = moving(t);
  f.preview.expect(-1, 3);
  f.preview.expect(1, 4);
  f.preview.expect(-1, 3);
  assert.equal(f.arrive(1000), 0);
  f.advance(4500);
  f.preview.expect(-1, 2);
  assert.equal(f.arrive(500), 2);
});

test("a long run of turns, always one move behind, never confirms a passing column", t => {
  const f = moving(t);
  f.viewer.locations.totalPage = 40;
  for (const notified of [true, false]) {
    f.left = 1500;
    f.preview.expect(1, 5);
    for (let page = 6; page <= 16; page++) {
      f.advance(250);
      f.preview.expect(1, page); // The move to the page before is still due.
      f.advance(250);
      f.left = (page - 2) * 500;
      if (notified) f.events.relocate();
    }
    f.advance(191);
    assert.equal(f.preview.opened(), 0); // On page 15, with 16 still due.
    assert.equal(f.arrive(7500), 16);
  }
});

test("a slow move restarts the time allowed for the moves queued behind it", t => {
  const f = moving(t);
  f.preview.expect(1, 6); // The turn to page 5 is unannounced and very late.
  f.advance(4000);
  assert.equal(f.arrive(2000), 0);
  f.advance(1000);
  f.preview.expect(1, 7);
  assert.equal(f.arrive(2500), 0);
  assert.equal(f.arrive(3000), 7);
});

test("an arrived but unconfirmed turn does not hide a later unannounced turn", t => {
  const f = moving(t);
  for (const delta of [1, -1]) {
    f.left = 1500;
    f.preview.expect(delta, 4 + delta);
    f.left += delta * 500;
    f.events.relocate();
    f.advance(20); // Arrived, but not settled or confirmed.
    // The next turn is shown from a kept frame and has yet to move.
    f.preview.expect(delta, 4 + 3 * delta);
    assert.equal(f.arrive(1500 + delta * 1000), 0);
    assert.equal(f.arrive(1500 + delta * 1500), 4 + 3 * delta);
  }
});

test("an unannounced turn is still noticed after a command past the last page", t => {
  const f = moving(t);
  f.left = 4500;
  f.preview.expect(1, 11);
  f.advance(20);
  // A kept frame showed page 9. The count from page 11 is one too high.
  f.preview.expect(-1, 9);
  assert.equal(f.arrive(4000), 0);
  assert.equal(f.arrive(3500), 8);
});

test("overlapping commands past the last page do not lose the way back", t => {
  const f = moving(t);
  f.left = 4000;
  for (const [delta, page] of [[1, 10], [1, 11], [1, 12], [-1, 11], [-1, 10]]) {
    f.preview.expect(delta, page);
    f.advance(20);
  }
  assert.equal(f.arrive(4500), 0);
  assert.equal(f.arrive(4000), 0);
  assert.equal(f.arrive(3500), 8);
});

test("a finished but unconfirmed turn does not hide a kept turn that has yet to move", t => {
  const f = moving(t);
  function reverse() {
    f.left = 1500;
    f.preview.expect(1, 5);
    f.advance(130);
    f.preview.expect(-1, 4);
    assert.equal(f.arrive(2000), 0);
    assert.equal(f.arrive(1500), 0); // Back on 4, but held unconfirmed.
    f.events.relocated();
    assert.equal(f.preview.begin(1), true);
    assert.equal(f.preview.finish(), 4); // The count starts here again.
  }
  // The turn to page 5 is shown from the kept frame and is late.
  reverse();
  f.preview.expect(1, 6);
  assert.equal(f.arrive(2000), 0);
  assert.equal(f.arrive(2500), 6);
  // Much later the kept turn to 5 has moved, the one to 6 has not.
  reverse();
  f.advance(4500);
  f.left = 2000;
  f.preview.expect(1, 7);
  assert.equal(f.arrive(2500), 0);
  assert.equal(f.arrive(3000), 7);
});

test("a kept move at the start of the book needs evidence of the return", t => {
  const f = moving(t);
  f.left = 0;
  f.viewer.locations.currentPage = 1;
  f.item.DOM.html.offsetLeft = 0;
  f.item.DOM.html.offsetWidth = 5000;
  assert.equal(f.preview.begin(1), true);
  assert.equal(f.preview.finish(), 1);
  // The kept moves to 2 and back are still queued. A third tap is at the end.
  f.preview.expect(-1, 0);
  f.advance(600);
  assert.equal(f.preview.opened(), 0);
  f.preview.expect(1, 0);
  assert.equal(f.arrive(500), 0);
  assert.equal(f.arrive(0), 0);
  assert.equal(f.arrive(500), 0);
  f.advance(4500);
  f.preview.expect(1, 0);
  assert.equal(f.arrive(1000), 3);
});

test("missing every intermediate event for a long burst only defers the preview", t => {
  const f = moving(t);
  f.viewer.locations.totalPage = 100;
  for (let page = 5; page <= 76; page++) {
    f.preview.expect(1, page);
    f.advance(90);
  }
  for (let page = 5; page <= 76; page++) assert.equal(f.arrive((page - 1) * 500), 0);
  f.advance(4500);
  f.preview.expect(1, 77);
  assert.equal(f.arrive(38000), 77);
});

test("a late poll without an event does not postpone recovery from a missing move", t => {
  const f = moving(t);
  f.preview.expect(1, 6);
  f.advance(500);
  f.left = 2000;
  f.advance(2800);
  assert.equal(f.preview.opened(), 0);
  f.advance(2600);
  f.preview.expect(1, 7);
  assert.equal(f.arrive(2500), 6);
});
