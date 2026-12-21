const assert = require("node:assert/strict");
const test = require("node:test");
const schedule = require("./epub-chapters.cjs");
const savedSpine = require("./epub-saved.cjs");
const waitForImage = require("./epub-images.cjs");

function fixture(warmFonts, setup = schedule) {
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
  const finish = setup(viewer, savedSpine, waitForImage, warmFonts);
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
  assert.equal(finish.measuredRow, false);
  assert.equal(viewer.display, display);
  assert.equal(viewer.locations._getTotalPage, total);
  assert.equal(viewer.epubDocument.kitkatImage, undefined);
  assert.equal(viewer.epubDocument.kitkatPageSizesReady, undefined);
  assert.equal(viewer.kitkatPlan, undefined);
  assert.ok(items.every(i => i.queue.enqueue === enqueue));
  assert.ok(Object.values(events).every(set => !set.size));
});

test("warm fonts once after the initial render, only on a valid saved plan", async () => {
  for (const mode of ["valid", "invalid", "settings"]) {
    const calls = [];
    const {viewer, items, render, finish} = fixture((v, doc) => calls.push(v.epubDocument === doc));
    await viewer.kitkatPrepareSpine();
    await render(0);
    if (mode === "invalid") items[3].width = 0;
    viewer.kitkatPlan(items);
    if (mode === "settings") viewer.isSettingMode = true;
    assert.deepEqual(calls, []);
    for (let i = 1; i < items.length; i++) await render(i);
    assert.equal(finish(), true);
    assert.deepEqual(calls, mode === "valid" ? [true] : []);
  }
});

test("an invalid width or order uses the original serial renderer", async () => {
  for (const badWidth of [true, false]) {
    const {viewer, items, finish, render, fetched} = fixture();
    await viewer.kitkatPrepareSpine();
    if (badWidth) items[4].width = 41;
    const order = items.slice();
    if (!badWidth) order[6] = order[7];
    viewer.kitkatPlan(order);
    assert.equal(viewer.epubDocument.kitkatPageSizesReady, undefined);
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

test("prepare a measured single-page row before the opening append, then verify the plan", async () => {
  for (const mode of ["valid", "badOrder", "resize", "newDocument", "unmeasured", "spread", "unsized"]) {
    const calls = [];
    const f = fixture((viewer, doc) => calls.push(viewer.epubDocument === doc));
    const viewport = boxes(f);
    const {viewer, items, finish, render, fetched} = f;
    const doc = viewer.epubDocument;
    viewer.layout.divisor = mode === "spread" ? 2 : 1;
    if (mode === "unmeasured") viewport.offsetWidth++;
    if (mode === "unsized") items[1].width = 41;
    const eligible = !["unmeasured", "spread", "unsized"].includes(mode);
    let prepared = 0;
    finish.beforeOpening = () => prepared++;
    items[0]._appendContents = async () => {
      assert.equal(prepared, eligible ? 1 : 0);
      assert.equal(viewport.style.display, eligible ? "block" : "inline-flex");
      assert.equal(doc.kitkatPageSizesReady?.(), eligible || undefined);
      assert.deepEqual(calls, eligible ? [true] : []);
    };
    await viewer.kitkatPrepareSpine();
    await render(0);
    assert.deepEqual(fetched, [0, 1]);
    const order = items.slice();
    if (mode === "badOrder") order[2] = order[1];
    if (mode === "resize") viewer.layout.height++;
    if (mode === "newDocument") viewer.epubDocument = {};
    viewer.kitkatPlan(order);
    if (mode === "valid") {
      for (const item of items) await render(item.index);
      assert.equal(finish(), true);
      assert.equal(finish.measuredRow, true);
      assert.deepEqual(calls, [true]);
      assert.equal(viewport.style.display, "block");
    } else {
      if (eligible) {
        assert.equal(doc.kitkatPageSizesReady(), false);
        assert.equal(viewport.style.display, "inline-flex");
      }
      assert.equal(finish(), false);
      assert.equal(finish.measuredRow, false);
    }
    assert.equal(doc.kitkatPageSizesReady, undefined);
  }
});

for (const [pages, workers] of [[4, 3], [15, 3], [16, 4], [22, 4]]) {
  test(`bound speculative reads and stop on timeout with a ${pages}-page opening`, async () => {
    for (const mode of ["complete", "stalled", "partial", "late"]) {
      const f = fixture();
      const viewport = boxes(f);
      const {items, viewer} = f;
      viewer.layout.divisor = 1;
      viewer.url = {baseURL: "http://127.0.0.1:8000/"};
      const extra = (pages - 2) * 100;
      items[0].width = items[0].DOM.html.offsetWidth += extra;
      viewport.offsetWidth += extra;
      const tasks = [];
      let count = 0;
      for (const item of items.slice(1)) {
        item.DOM.html.offsetLeft += extra;
        item.url = viewer.url.baseURL + item.index;
        item._init = () => {
          count++;
          return new Promise(resolve => tasks.push(resolve));
        };
      }
      let expire, elapsed = 0;
      const delays = [];
      const saved = require("node:vm").runInNewContext("(" + savedSpine.toString() + ")", {
        setTimeout(fn, wait) { delays.push(wait); expire = fn; return delays.length; },
        clearTimeout(id) { assert.equal(id, delays.length); expire = null; },
        Date: {now: () => elapsed}, Promise
      })(viewer, items, 0);
      let displayed = 0;
      const opening = saved.render(items[0], async () => { displayed++; });
      assert.equal(tasks.length, workers);
      assert.deepEqual(delays, [pages > 4 ? 3200 : 1800]);
      if (mode !== "complete") {
        if (mode !== "stalled" && workers === 4) {
          for (let i = 0; i < 4; ++i) {
            tasks.shift()();
            await Promise.resolve();
          }
          assert.equal(count, 8);
        }
        elapsed = mode === "late" ? 8500 : 3500;
        expire();
        if (mode === "partial" && workers === 4) {
          assert.deepEqual(delays, [3200, 4500]);
          assert.equal(displayed, 0);
          expire();
        } else assert.equal(delays.length, 1);
        await opening;
        assert.equal(displayed, 1);
      }
      const started = count;
      while (tasks.length) {
        assert.ok(tasks.length <= workers);
        tasks.shift()();
        await Promise.resolve();
      }
      await opening;
      assert.equal(count, mode === "complete" ? Math.min(pages, 16) : started);
      assert.equal(expire, null);
      assert.equal(displayed, 1);
      await saved.load(2);
      assert.equal(tasks.length, 0);
      saved.close(false);
    }
  });
}

test("only stage local chapter reads before opening and deliver their failures to the reader", async () => {
  for (const mode of ["success", "remote", "throw", "reject", "destroy"]) {
    const f = fixture(), viewport = boxes(f);
    const {viewer, items, render, finish, fetched, placed} = f;
    viewer.layout.divisor = 1;
    viewer.url = {baseURL: mode === "remote" ? "https://example.org/" : "http://localhost:8080/book/"};
    items[0].width = items[0].DOM.html.offsetWidth = 400;
    viewport.offsetWidth += 200;
    for (const item of items.slice(1)) {
      item.DOM.html.offsetLeft += 200;
      item.url = viewer.url.baseURL + item.index;
    }
    items[2].url = "https://example.org/";
    if (mode === "throw") items[3]._init = () => { throw Error("bad XML"); };
    if (mode === "reject") items[3]._init = async () => { throw Error("bad XML"); };
    if (mode === "destroy") items[3]._init = async () => { viewer.isDestroy = true; };
    await viewer.kitkatPrepareSpine();
    if (mode === "destroy") {
      await assert.rejects(render(0), /Viewer closed/);
      assert.deepEqual(placed, []);
      finish();
      continue;
    }
    await render(0);
    assert.deepEqual(placed, [0]);
    if (mode === "remote") assert.deepEqual(fetched, [0, 1]);
    if (mode === "success") assert.deepEqual(fetched, [0, 1, 3, 4, 5, 6]);
    if (mode === "throw") assert.deepEqual(fetched, [0, 1]);
    if (mode === "reject") assert.deepEqual(fetched, [0, 1, 4, 5]);
    viewer.kitkatPlan(items);
    if (mode === "throw" || mode === "reject") {
      await assert.rejects(render(3), /bad XML/);
      assert.equal(finish(), false);
    } else {
      for (const item of items) await render(item.index);
      assert.equal(finish(), true);
      assert.equal(new Set(fetched).size, items.length);
      assert.equal(fetched.length, items.length);
    }
  }
});

test("expose the opening body only after append and undo temporary hiding on error or resize", async () => {
  for (const mode of ["valid", "error", "resize", "replacement", "unknown"]) {
    const f = fixture();
    boxes(f);
    const {viewer, items, render, finish} = f;
    viewer.layout.divisor = 1;
    viewer.resize = () => {};
    const item = items[0], {DOM} = item;
    const body = DOM.body = DOM.contents.parentNode = {style: {display: "block"}};
    const classes = DOM.html.classList = new Set(mode === "unknown" ? [] : ["epub-html"]);
    classes.contains = classes.has;
    item.visible = () => { throw Error("the reader owns this call"); };
    item._appendContents = async () => {
      assert.equal(body.style.display, mode === "unknown" ? "block" : "none");
      assert.equal(classes.has("visible"), false);
      if (mode === "error") throw Error("append failed");
      if (mode === "resize") {
        viewer.resize();
        assert.equal(body.style.display, "block");
      }
      if (mode === "replacement") viewer.epubDocument = {};
    };
    await viewer.kitkatPrepareSpine();
    if (mode === "error") await assert.rejects(render(0), /append failed/);
    else await render(0);
    assert.equal(body.style.display, "block");
    assert.equal(classes.has("visible"), mode === "valid");
    assert.equal(item.isVisible, undefined);
    assert.equal(finish(), false);
  }
});

test("opening scrolls leave adjacent bodies batched until navigation or the final flush", async () => {
  for (const move of ["touch", "early", "display", "chapter", "finish", "short", "unmeasured"]) {
    const f = fixture(), viewport = boxes(f);
    const {viewer, items, events, finish, render} = f;
    viewer.layout.divisor = 1;
    if (move !== "short") {
      items[0].width = items[0].DOM.html.offsetWidth = 400;
      viewport.offsetWidth += 200;
      for (const item of items.slice(1)) item.DOM.html.offsetLeft += 200;
    }
    if (move === "unmeasured") viewport.offsetWidth++;
    for (const {DOM} of items) {
      DOM.body = {style: {display: ""}};
      DOM.contents.parentNode = DOM.body;
    }
    const neighbour = items[1].DOM.body.style;
    viewer.display = () => assert.equal(neighbour.display, "");
    await viewer.kitkatPrepareSpine();
    await render(0);
    if (move === "early") for (const fn of events.touchstart) fn();
    viewer.kitkatPlan(items);
    viewer.display("saved");
    for (const fn of events.relocate) fn();
    await render(1);
    assert.equal(items[0].DOM.body.style.display, "");
    assert.equal(neighbour.display, ["early", "short", "unmeasured"].includes(move) ? "" : "none");
    if (move === "display") viewer.display(2);
    if (move === "touch") for (const fn of events.touchstart) fn();
    if (move === "chapter") {
      viewer.locations.index = 1;
      for (const fn of events.relocate) fn();
    }
    if (move !== "finish") assert.equal(neighbour.display, "");
    for (const item of items) await render(item.index);
    assert.equal(finish(), true);
    assert.ok(items.every(item => item.DOM.body.style.display === ""));
  }
});

async function imageBatch() {
  const f = fixture(), viewport = boxes(f);
  const {viewer, items, render} = f;
  viewer.layout.divisor = 1;
  viewport.offsetWidth = 0;
  for (const item of items) {
    const {html, contents} = item.DOM;
    item.width = html.offsetWidth = [400, 200, 900, 400, 800, 500, 600][item.index] || 200;
    html.offsetLeft = viewport.offsetWidth;
    viewport.offsetWidth += item.width;
    html.classList = {contains: name => name === "visible"};
    item.DOM.body = contents.parentNode = {style: {display: "block"}};
    html.contains = node => node === item.DOM.body;
    contents.firstChild = {};
    contents.querySelector = () => item.index === 4 ? {} : null;
  }
  const display = i => items[i].DOM.body.style.display;
  viewer.locations._getTotalPage = () => {
    assert.ok(items.every(t => display(t.index) === "block"));
    return 53;
  };
  await viewer.kitkatPrepareSpine();
  await render(0);
  viewer.kitkatPlan(items);
  for (let i = 1; i <= 6; ++i) {
    await render(i);
    items[i].isVisible = true;
  }
  function image() {
    const handlers = new Map();
    const result = viewer.epubDocument.kitkatImage({
      complete: false, getAttribute: () => "test.png", hasAttribute: () => false,
      addEventListener(name, fn) { handlers.set(name, fn); },
      removeEventListener(name) { handlers.delete(name); }
    });
    return async (type = "load") => {
      handlers.get(type)({type});
      if (type === "error") await assert.rejects(result);
      else await result;
      assert.equal(handlers.size, 0);
    };
  }
  return {...f, display, image};
}

test("lay out one completed text chapter during four image waits and measure all at the end", async () => {
  const {viewer, items, finish, render, image, display} = await imageBatch();
  const pending = [image(), image(), image()];
  assert.equal(display(6), "none");
  pending.push(image());
  // A wider neighbour and a chapter with an embedded image stay buffered.
  assert.deepEqual([2, 3, 4, 5, 6].map(display), ["none", "none", "none", "none", "block"]);
  await pending.shift()();
  pending.push(image());
  assert.equal(display(5), "none");
  await Promise.all(pending.map(done => done()));
  for (const item of items.slice(7)) await render(item.index);
  assert.equal(finish(), true);
  assert.equal(viewer.locations.totalPage, 53);
  assert.equal(viewer.epubDocument.kitkatImage, undefined);
});

test("exclude settled images and leave a later reader hide intact on abort", async () => {
  const {viewer, items, finish, image, display} = await imageBatch();
  await image()("error");
  await image()();
  const pending = [image(), image(), image()];
  assert.equal(display(6), "none");
  pending.push(image());
  assert.equal(display(6), "block");
  items[6].DOM.body.style.display = "none";
  assert.equal(finish(), false);
  assert.equal(viewer.epubDocument.kitkatImage, undefined);
  await Promise.all(pending.map(done => done()));
  assert.equal(display(6), "none");
  assert.equal(display(5), "block");
});

test("skip busy rows and ignore incomplete or detached chapters during image waits", async () => {
  for (const mode of ["touch", "scroll", "quiet", "changed", "resize", "detached", "empty", "loading", "hidden"]) {
    const {viewer, items, events, finish, image, display} = await imageBatch();
    if (mode === "touch") for (const fn of events.touchstart) fn();
    if (mode === "scroll" || mode === "quiet") for (const fn of events.relocate) fn();
    if (mode === "quiet") for (const fn of events.relocated) fn();
    if (mode === "changed") viewer.locations.index = 1;
    if (mode === "resize") viewer.layout.height++;
    if (mode === "detached") items[6].DOM.html.contains = () => false;
    if (mode === "empty") items[6].DOM.contents.firstChild = null;
    if (mode === "loading") items[6].load = false;
    if (mode === "hidden") items[6].DOM.html.classList.contains = () => false;
    const pending = [image(), image(), image(), image()];
    assert.equal(display(6), "none", mode);
    const fallback = ["detached", "empty", "loading", "hidden"].includes(mode);
    assert.equal(display(5), fallback ? "block" : "none", mode);
    await Promise.all(pending.map(done => done()));
    assert.equal(finish(), false);
    assert.ok(items.every(t => display(t.index) === "block"));
  }
});

test("only skip the trailing append timer for an active saved plan", async () => {
  const {viewer, items, finish} = fixture();
  const doc = viewer.epubDocument;
  await viewer.kitkatPrepareSpine();
  assert.equal(doc.kitkatPageSizesReady, undefined);
  viewer.kitkatPlan(items);
  const ready = doc.kitkatPageSizesReady;
  assert.equal(ready(), true);
  viewer.layout.width++;
  assert.equal(ready(), false);
  viewer.layout.width--;
  viewer.layout.height = 600;
  assert.equal(ready(), false);
  delete viewer.layout.height;
  viewer.isSettingMode = true;
  assert.equal(ready(), false);
  viewer.isSettingMode = false;
  finish();
  assert.equal(ready(), false);
  assert.equal(doc.kitkatPageSizesReady, undefined);
});

test("batch the column container only in a measured row and restore on move or abort", async () => {
  for (const mode of ["valid", "geometry", "detached"]) {
    const f = fixture(), viewport = boxes(f);
    const {viewer, items, render, finish} = f;
    if (mode === "geometry") viewport.offsetWidth++;
    for (const {DOM} of items) {
      DOM.body = {style: {display: ""}};
      if (mode !== "detached") DOM.contents.parentNode = DOM.body;
    }
    await viewer.kitkatPrepareSpine();
    viewer.kitkatPlan(items);
    await render(7);
    const {contents, body} = items[7].DOM;
    assert.equal(body.style.display, mode === "valid" ? "none" : "");
    assert.equal(contents.style.display, mode === "valid" ? "block" : "none");
    viewer.display("jump");
    assert.equal(body.style.display, "");
    assert.equal(contents.style.display, "block");
    await render(14);
    finish();
    assert.ok(items.every(({DOM}) => DOM.body.style.display === "" && DOM.contents.style.display === "block"));
  }
});

test("only saved progress in a measured row can reuse the total across concurrent completions", async () => {
  for (const measured of [true, false]) {
    const f = fixture();
    if (measured) boxes(f);
    const {viewer, items, finish, render} = f;
    let reads = 0;
    const total = viewer.locations._getTotalPage = () => { reads++; return 41; };
    await viewer.kitkatPrepareSpine();
    viewer.kitkatPlan(items);
    const progress = viewer.kitkatTotal;
    assert.equal(progress(), 0);
    await Promise.all([render(7), render(10)]);
    assert.equal(progress(), measured ? 36 : 0);
    assert.equal(viewer.locations._getTotalPage, total);
    assert.equal(viewer.locations._getTotalPage(), 41);
    assert.equal(progress(), measured ? 36 : 0);
    assert.equal(reads, 1);
    viewer.isSettingMode = true;
    assert.equal(progress(), 0);
    viewer.isSettingMode = false;
    viewer.display("jump");
    assert.equal(progress(), 0);
    finish();
    assert.equal(viewer.kitkatTotal, undefined);
    assert.equal(progress(), 0);
  }
});

test("reveal every column before the final width read and keep its real total", async () => {
  const f = fixture();
  boxes(f);
  const {viewer, items, finish, render} = f;
  for (const {DOM} of items) {
    DOM.body = {style: {display: "block"}};
    DOM.contents.parentNode = DOM.body;
  }
  let reads = 0;
  viewer.locations._getTotalPage = () => {
    reads++;
    assert.ok(items.every(t => t.load && t.DOM.body.style.display === "block"));
    return 37;
  };
  await viewer.kitkatPrepareSpine();
  await render(0);
  viewer.kitkatPlan(items);
  for (const item of items) await render(item.index);
  assert.equal(reads, 1);
  assert.equal(viewer.locations.totalPage, 37);
  assert.equal(finish(), true);
});

test("location readiness is available only between the final width read and finish", async () => {
  const f = fixture();
  boxes(f);
  const {viewer, items, render, finish} = f;
  const {locations, layout} = viewer;
  let reads = 0;
  locations._getTotalPage = () => {
    reads++;
    assert.ok(items.every(item => item.load));
    assert.equal("kitkatReady" in locations, false);
    return 36;
  };
  await viewer.kitkatPrepareSpine();
  viewer.kitkatPlan(items);
  await render(0);
  assert.equal("kitkatReady" in locations, false);
  for (let i = 1; i < items.length; i++) await render(i);
  const ready = locations.kitkatReady;
  assert.equal(ready.locations, locations);
  assert.equal(ready(), true);
  assert.equal(ready(), true);
  for (const key of ["_scrollDeadline", "_updateDeadline", "_pendingEvent"]) {
    for (const value of [0, 1, false, {}]) {
      locations[key] = value;
      assert.equal(ready(), false, key);
      assert.equal(locations[key], value);
    }
    locations[key] = null;
    assert.equal(ready(), true);
    locations[key] = undefined;
    assert.equal(ready(), true);
  }
  for (const [owner, key, value] of [
    [layout, "height", 301], [layout, "width", 101],
    [viewer, "isSettingMode", true], [viewer, "isDestroy", true]
  ]) {
    const old = owner[key];
    owner[key] = value;
    assert.equal(ready(), false, key);
    owner[key] = old;
  }
  assert.equal(ready(), true);
  assert.equal(reads, 1);
  assert.equal(finish(), true);
  assert.equal("kitkatReady" in locations, false);
  assert.equal(ready(), false);
});

test("guard location readiness against unavailable slots and unverified or reset rows", async () => {
  for (const mode of ["existing", "zero", "sealed", "unmeasured", "height", "resize"]) {
    const f = fixture(), viewport = boxes(f);
    const {viewer, items, render, finish} = f;
    const {locations} = viewer;
    if (mode === "existing") locations.kitkatReady = () => false;
    if (mode === "zero") locations.kitkatReady = 0;
    if (mode === "sealed") Object.preventExtensions(locations);
    if (mode === "unmeasured") viewport.offsetWidth++;
    if (mode === "resize") viewer.resize = () => {};
    const original = locations.kitkatReady;
    await viewer.kitkatPrepareSpine();
    viewer.kitkatPlan(items);
    if (mode === "height") viewer.layout.height++;
    for (const item of items) await render(item.index);
    if (mode === "resize") {
      const ready = locations.kitkatReady;
      assert.equal(ready(), true);
      viewer.resize();
      assert.equal(ready(), false);
    } else if (mode === "unmeasured" || mode === "height") {
      assert.notEqual(locations.kitkatReady?.(), true);
    } else {
      assert.equal(locations.kitkatReady, original, mode);
    }
    assert.equal(finish(), true);
    assert.equal(locations.kitkatReady, original, mode);
  }
});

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

test("coalesce only the opening silent scan while its real scroll notification is pending", async () => {
  for (const mode of ["idle", "scroll", "settled", "early", "touch", "resize", "next", "page", "freeze", "setting", "closed"]) {
    const f = fixture(), viewport = boxes(f);
    const {viewer, items, events, finish, render} = f;
    const {locations} = viewer;
    viewer.layout.divisor = 1;
    viewer.resize = () => {};
    items[0].width = items[0].DOM.html.offsetWidth = 400;
    viewport.offsetWidth += 200;
    for (const item of items.slice(1)) item.DOM.html.offsetLeft += 200;
    await viewer.kitkatPrepareSpine();
    await render(0);
    const scan = locations.kitkatOpeningScan;
    assert.equal(scan.locations, locations);
    const pending = scan();
    if (mode === "early") for (const fn of events.touchstart) fn();
    viewer.kitkatPlan(items);
    if (mode !== "idle") for (const fn of events.relocate) fn();
    if (mode === "settled") for (const fn of events.relocated) fn();
    if (mode === "touch") for (const fn of events.touchstart) fn();
    if (mode === "resize") viewer.resize();
    if (mode === "next") locations.index++;
    if (mode === "page") locations.currentPage++;
    if (mode === "freeze") locations.freezeCfi = "locked";
    if (mode === "setting") viewer.isSettingMode = true;
    if (mode === "closed") viewer.isDestroy = true;
    assert.equal(!!pending(), mode === "scroll", mode);
    const other = scan();
    if (["idle", "scroll", "settled", "touch"].includes(mode)) {
      for (const item of items) await render(item.index);
      assert.equal(locations.kitkatReady(true), false, "another timer is outstanding");
      assert.equal(!!other(), false, "keep subsequent silent scans");
      assert.equal(locations.kitkatReady(true), mode === "settled" || mode === "idle", mode);
    }
    const late = scan();
    finish();
    assert.equal(!!late(), false);
    assert.equal("kitkatOpeningScan" in locations, false);
    assert.equal(events.relocated.size, 0);
    assert.equal(events.touchstart.size, 0);
  }
});
test("share initial neighbour reads across a completed saved opening without changing the render limit", async () => {
  for (const mode of ["saved", "touch", "moved", "resize", "error", "busy", "last"]) {
    const f = fixture(), viewport = boxes(f);
    const {items, viewer, finish, events, placed, fetched, render} = f;
    viewer.options.href = "saved";
    viewer.epubCfi = {isCfiStr: () => false};
    viewer.spine.get = () => items[4];
    viewer.layout.divisor = 1;
    viewer.locations.index = 4;
    items[4].width = items[4].DOM.html.offsetWidth = 400;
    viewport.offsetWidth += 200;
    for (const item of items.slice(5)) item.DOM.html.offsetLeft += 200;
    const posts = [], release = [];
    let fail;
    for (const item of items) {
      item._appendContents = function () {
        posts.push(this.index);
        if (this.index === 4) return Promise.resolve();
        if (this.index === 5 && mode === "error") return new Promise((_, reject) => { fail = reject; });
        return new Promise(resolve => { release[this.index] = resolve; });
      };
    }
    await viewer.kitkatPrepareSpine();
    assert.deepEqual(fetched, [3, 4, 5]);
    await render(4);
    const order = mode === "last" ? [3, 4] : [3, 4, 5, 6, 7, 8];
    const head = items.filter(i => !order.includes(i.index));
    viewer.kitkatPlan(head.concat(order.map(n => items[n])));
    if (mode === "touch") for (const fn of events.touchstart) fn();
    if (mode === "moved") viewer.locations.index = 5;
    if (mode === "resize") viewer.layout.height++;
    if (mode === "busy") items[5].ready = true;
    const first = render(3);
    await new Promise(resolve => setImmediate(resolve));
    if (mode === "saved" || mode === "error") {
      assert.deepEqual(posts, [4, 3, 5, 6, 7]);
      assert.equal(fetched.filter(n => n === 5).length, 1);
      if (mode === "error") {
        fail(Error("neighbour append"));
        await assert.rejects(render(5), /neighbour append/);
      } else {
        const neighbour = render(5);
        assert.equal(render(5), neighbour);
        release[5]();
        await neighbour;
        assert.deepEqual(placed, [4, 5]);
      }
    } else assert.deepEqual(posts, [4, 3]);
    for (const fn of release) if (fn) fn();
    await first;
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(finish(), false);
    assert.ok(items.every(i => i.DOM.contents.style.display === "block"));
  }
});

test("a full render window keeps the original XML request for the next neighbour", async () => {
  const f = fixture(), viewport = boxes(f);
  const {items, viewer, finish, placed, fetched, render} = f;
  viewer.layout.divisor = 1;
  items[0].width = items[0].DOM.html.offsetWidth = 400;
  viewport.offsetWidth += 200;
  for (const item of items.slice(1)) item.DOM.html.offsetLeft += 200;
  let release;
  const blocked = new Promise(resolve => { release = resolve; });
  const appended = [];
  for (const item of items) {
    item._appendContents = function () {
      appended.push(this.index);
      return this.index === 0 ? Promise.resolve() : blocked;
    };
  }
  await viewer.kitkatPrepareSpine();
  await render(0);
  const order = items.slice(0, 6).reverse().concat(items.slice(6));
  viewer.kitkatPlan(order);
  const first = render(5);
  await new Promise(resolve => setImmediate(resolve));
  assert.deepEqual(appended, [0, 5, 4, 3, 2]);
  assert.equal(fetched.filter(i => i === 1).length, 1);
  release();
  await first;
  for (const item of order) await render(item.index);
  assert.deepEqual(fetched.slice().sort(), items.map(item => item.index).sort());
  assert.equal(placed.length, items.length);
  assert.equal(finish(), true);
});

for (const mode of ["touch", "failure"]) {
  test(`recheck a speculative neighbour after append on ${mode}`, async () => {
    let now = 0;
    const delays = [], progress = [];
    const setup = require("node:vm").runInNewContext("(" + schedule.toString() + ")", {
      Date: {now: () => now},
      setTimeout(fn, ms) { delays.push(ms); now += ms; fn(); }
    });
    const f = fixture(undefined, setup), viewport = boxes(f);
    const {viewer, items, events, finish, placed, render} = f;
    finish.rendered = count => progress.push(count);
    viewer.layout.divisor = 1;
    items[0].width = items[0].DOM.html.offsetWidth = 400;
    viewport.offsetWidth += 200;
    for (const item of items.slice(1)) item.DOM.html.offsetLeft += 200;
    let release, reject;
    items[1]._appendContents = () => new Promise(resolve => { release = resolve; });
    if (mode === "failure") items[3]._appendContents = () => new Promise((_, fail) => { reject = fail; });
    await viewer.kitkatPrepareSpine();
    await render(0);
    viewer.kitkatPlan(items.slice(4).concat(items[2], items[3], items[0], items[1]));
    const current = render(3);
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(typeof release, "function");
    const next = render(1);
    if (mode === "failure") {
      reject(Error("current chapter"));
      await assert.rejects(current, /current chapter/);
      assert.equal(finish(), false);
      release();
      await assert.rejects(next, /Viewer closed/);
      assert.deepEqual(placed, [0]);
      assert.deepEqual(progress, [0, 1]);
    } else {
      await current;
      now = 200;
      viewer.locations.index = 3;
      for (const fn of events.touchstart) fn();
      release();
      await next;
      assert.deepEqual(delays, [130]); // Keep the original 330 ms deadline.
      assert.deepEqual(placed, [0, 3, 1]);
      assert.equal(finish(), false);
    }
  });
}

test("use only spare read time to check a late opening font after the full XML window", async () => {
  for (const mode of ["late", "ready", "stalled", "budget", "short", "missing", "touch",
                      "moved", "resize", "close", "failure", "timeout"]) {
    const f = fixture(), viewport = boxes(f);
    const {items, viewer, events} = f;
    viewer.layout.divisor = 1;
    viewer.url = {baseURL: "http://127.0.0.1:8211/"};
    const extra = mode === "short" ? 500 : 1400;
    items[0].width = items[0].DOM.html.offsetWidth += extra;
    viewport.offsetWidth += extra;
    for (const item of items.slice(1)) {
      item.DOM.html.offsetLeft += extra;
      item.url = viewer.url.baseURL + item.index;
    }
    let time = 0, display = 0, checks = 0, timer;
    if (mode === "missing") items[2].url = null;
    if (mode === "failure") items[2]._init = () => Promise.reject(Error("local read"));
    if (mode === "timeout") items[2]._init = () => new Promise(() => {});
    const setup = require("node:vm").runInNewContext("(" + savedSpine.toString() + ")", {
      Date: {now: () => time}, Promise,
      setTimeout(fn, ms) { return timer = {fn, ms}; },
      clearTimeout(id) { if (id === timer) timer = null; }
    });
    const saved = setup(viewer, items, 0, null, () => () => {
      checks++;
      return mode !== "ready" && (mode !== "late" || checks < 3);
    });
    const opening = saved.render(items[0], async () => { display++; });
    if (mode === "touch") for (const fn of events.touchstart) fn();
    if (mode === "budget") time = 7925;
    await new Promise(resolve => setImmediate(resolve));
    if (mode === "timeout") {
      time = 8000;
      timer.fn();
    } else if (["short", "missing", "touch", "failure"].includes(mode)) {
      assert.equal(checks, 0);
    } else if (mode !== "ready") {
      assert.equal(display, 0);
      assert.equal(checks, 1);
      if (mode === "resize") viewer.layout.height++;
      if (mode === "moved") for (const fn of events.touchstart) fn();
      if (mode === "close") saved.close(false);
      while (timer) {
        const {fn, ms} = timer;
        timer = null;
        assert.ok(ms > 0 && ms <= 120);
        time += ms;
        assert.ok(time <= 8000);
        fn();
      }
      const expected = {budget: 8000, late: 240, stalled: 3000};
      assert.equal(time, expected[mode] || 120);
    }
    if (mode === "close") await assert.rejects(opening, /Viewer closed/);
    else {
      await opening;
      assert.equal(display, 1);
      if (mode === "timeout") assert.equal(checks, 0);
      if (mode === "failure") await assert.rejects(saved.load(2), /local read/);
      saved.close(false);
    }
    assert.equal(timer, null);
  }
});
