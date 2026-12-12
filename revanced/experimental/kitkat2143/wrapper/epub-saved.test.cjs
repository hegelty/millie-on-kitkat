const assert = require("node:assert/strict");
const test = require("node:test");
const schedule = require("./epub-chapters.cjs");
const savedSpine = require("./epub-saved.cjs");
const waitForImage = require("./epub-images.cjs");

function fixture() {
  const events = {};
  const fetched = [], placed = [];
  const enqueue = task => setTimeout(task, 1);
  const items = Array.from({length: 18}, (_, index) => ({
    index, width: 200, DOM: {html: {}, contents: {style: {display: "block"}}},
    queue: {enqueue, isEmpty: () => true},
    async _init() { fetched.push(index); },
    async _appendContents() { await new Promise(resolve => this.queue.enqueue(resolve)); },
    async _render() {
      if (this.ready || this.load) return;
      this.ready = true;
      await this._appendContents();
      await new Promise(resolve => this.queue.enqueue(resolve));
      this.load = true;
      placed.push(index);
    }
  }));
  const viewer = {
    locations: {index: 0, currentPage: 1, totalPage: 36, _getTotalPage: () => 36},
    display() {}, epubDocument: {}, options: {}, layout: {width: 100, isPageMode: true},
    spine: {items}, isSaved: true,
    on(name, fn) { (events[name] ||= new Set()).add(fn); },
    off(name, fn) { events[name].delete(fn); }
  };
  const finish = schedule(viewer, savedSpine, waitForImage);
  function render(i) { return items[i]._render(viewer.layout); }
  return {viewer, events, items, fetched, placed, enqueue, finish, render};
}

test("all saved chapters complete once and are visible before load, including read-ahead", async () => {
  const {viewer, items, finish, fetched, placed, render, events, enqueue} = fixture();
  const order = items.slice();
  [order[4], order[6]] = [order[6], order[4]];
  const display = viewer.display, total = viewer.locations._getTotalPage;
  await viewer.kitkatPrepareSpine();
  await render(0);
  viewer.kitkatPlan(order);
  for (const item of order) await render(item.index);
  assert.deepEqual(fetched.slice().sort(), items.map(i => i.index).sort());
  assert.equal(placed.length, items.length);
  assert.ok(items.every(i => i.load && i.DOM.contents.style.display === "block"));
  assert.equal(finish(), true);
  assert.equal(viewer.display, display);
  assert.equal(viewer.locations._getTotalPage, total);
  assert.equal(viewer.epubDocument.kitkatImage, undefined);
  assert.equal(viewer.kitkatPlan, undefined);
  assert.ok(items.every(i => i.queue.enqueue === enqueue));
  assert.ok(Object.values(events).every(set => !set.size));
});

test("an invalid width or order uses the original serial renderer", async () => {
  for (const badWidth of [true, false]) {
    const {viewer, items, finish, render, fetched} = fixture();
    await viewer.kitkatPrepareSpine();
    if (badWidth) items[4].width = 41;
    const order = items.slice();
    if (!badWidth) order[6] = order[7];
    viewer.kitkatPlan(order);
    await render(4);
    assert.deepEqual(fetched, [0, 1, 4]);
    assert.equal(items[4].DOM.contents.style.display, "block");
    assert.equal(finish(), false);
  }
});

test("jumps, moves and aborts reveal buffered chapters", async () => {
  for (const move of ["jump", "nearby", "abort"]) {
    const {viewer, items, finish, render, events} = fixture();
    await viewer.kitkatPrepareSpine();
    viewer.kitkatPlan(items);
    await render(7);
    assert.equal(items[7].DOM.contents.style.display, "none");
    if (move === "jump") viewer.display("url");
    if (move === "nearby") {
      viewer.locations.index = 6;
      for (const fn of events.relocate) fn();
    }
    if (move !== "abort") assert.equal(items[7].DOM.contents.style.display, "block");
    assert.equal(finish(), false);
    assert.ok(items.every(i => i.DOM.contents.style.display === "block"));
  }
});

test("a read-ahead error reaches the original loop and prevents success", async () => {
  const {viewer, items, finish, render} = fixture();
  items[4]._init = async () => { throw Error("read error"); };
  await viewer.kitkatPrepareSpine();
  viewer.kitkatPlan(items);
  await render(3);
  await assert.rejects(render(4), /read error/);
  assert.equal(finish(), false);
});

test("the opening queue runs directly only with a valid saved page width", async () => {
  for (const mode of ["valid", "unsaved", "fraction", "busy"]) {
    const {viewer, items, finish, render, enqueue} = fixture();
    const item = items[0];
    if (mode === "unsaved") viewer.isSaved = false;
    if (mode === "fraction") item.width++;
    if (mode === "busy") item.queue.handler = 1;
    let immediate;
    item._appendContents = async function () {
      immediate = this.queue.enqueue !== enqueue;
    };
    await viewer.kitkatPrepareSpine();
    await render(0);
    assert.equal(immediate, mode === "valid");
    assert.equal(item.queue.enqueue, enqueue);
    assert.equal(finish(), false);
  }
});

test("share up to four renders even if the first render finishes out of order", async () => {
  const {viewer, items, finish, render, placed} = fixture();
  const started = [];
  const release = [];
  for (const item of items) {
    item._appendContents = function () {
      started.push(this.index);
      return new Promise(resolve => { release[this.index] = resolve; });
    };
  }
  await viewer.kitkatPrepareSpine();
  viewer.kitkatPlan(items);
  const first = render(1);
  await new Promise(resolve => setImmediate(resolve));
  assert.deepEqual(started, [1, 2, 3, 4]);
  const late = render(2);
  release[1]();
  release[3]();
  release[4]();
  await first;
  await render(4);
  assert.deepEqual(placed.slice().sort(), [1, 3, 4]);
  assert.equal(render(2), late);
  release[2]();
  await late;
  assert.equal(started.length, 4);
  assert.equal(finish(), false);
});

test("expose early multi-page content, keep one-page and later boxes buffered", async () => {
  const {viewer, items, finish, render} = fixture();
  items[8].width = 400;
  items[10].width = 400;
  await viewer.kitkatPrepareSpine();
  viewer.kitkatPlan(items.slice(7).concat(items.slice(0, 7)));
  await render(7);
  await render(10);
  assert.equal(items[7].DOM.contents.style.display, "none");
  assert.equal(items[8].DOM.contents.style.display, "block");
  assert.equal(items[10].DOM.contents.style.display, "none");
  assert.equal(finish(), false);
  assert.ok(items.every(t => t.DOM.contents.style.display === "block"));
});

function boxes(f) {
  const {viewer, items} = f;
  viewer.layout.height = 300;
  const viewport = {offsetWidth: items.length * 200, offsetHeight: 300,
    style: {width: "", height: "", display: "inline-flex"}};
  viewer.DOM = {viewport};
  viewer.epubDocument.defaultView = {getComputedStyle: () => ({direction: "ltr"})};
  for (const item of items) {
    Object.assign(item.DOM.html, {
      offsetLeft: item.index * 200, offsetTop: 0, offsetWidth: 200, offsetHeight: 300,
      parentNode: viewport, style: {cssFloat: "", height: ""}
    });
  }
  return viewport;
}

test("measure the row and undo fixed sizes before settings, resize or teardown", async () => {
  for (const key of ["settingMode", "resize", "destroy"]) {
    const f = fixture(), viewport = boxes(f);
    const {viewer, items, render, finish} = f;
    const fn = viewer[key] = function (arg) {
      assert.equal(this, viewer);
      assert.equal(viewport.style.display, "inline-flex");
      assert.ok(items.every(t => t.DOM.html.style.cssFloat === ""));
      return arg;
    };
    await viewer.kitkatPrepareSpine();
    viewer.kitkatPlan(items);
    assert.equal(viewport.style.display, "block");
    assert.ok(items.every(t => t.DOM.html.style.cssFloat === "left"));
    for (const item of items) await render(item.index);
    assert.equal(finish(), true);
    assert.equal(viewer[key](17), 17);
    assert.equal(viewer[key], fn);
  }
});

test("geometry mismatch, RTL and failures keep the original viewport", async () => {
  for (const mode of ["size", "offset", "rtl", "failure"]) {
    const f = fixture(), viewport = boxes(f);
    const {viewer, items, finish} = f;
    if (mode === "size") viewport.offsetWidth++;
    if (mode === "offset") items[7].DOM.html.offsetTop++;
    if (mode === "rtl") viewer.epubDocument.defaultView.getComputedStyle = () => ({direction: "rtl"});
    await viewer.kitkatPrepareSpine();
    viewer.kitkatPlan(items);
    if (mode !== "failure") assert.equal(viewport.style.display, "inline-flex");
    assert.equal(finish(), false);
    assert.equal(viewport.style.display, "inline-flex");
    assert.ok(items.every(t => t.DOM.html.style.height === ""));
  }
});
