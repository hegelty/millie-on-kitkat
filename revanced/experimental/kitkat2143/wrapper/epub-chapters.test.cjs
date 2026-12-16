const assert = require("node:assert/strict");
const test = require("node:test");
const schedule = require("./epub-chapters.cjs");

function fixture() {
  const fetched = [], rendered = [], events = {};
  const items = Array.from({length: 9}, (_, i) => ({
    DOM: {html: {}},
    async _init() {
      assert.equal(this, items[i]);
      fetched.push(i);
      this.xml = {};
    },
    async _render(layout) {
      assert.equal(layout, viewer.layout);
      assert.ok(this.xml);
      delete this.xml;
      rendered.push(i);
      return i;
    }
  }));
  const viewer = {
    options: {href: "pos"}, layout: {isPageMode: true},
    epubCfi: {isCfiStr: () => true, parse: () => ({chapterIndex: 4})},
    spine: {items, get: index => items[index]},
    locations: {index: 4},
    on(name, callback) { events[name] = callback; },
    off(name, callback) { if (events[name] === callback) delete events[name]; }
  };
  return {viewer, items, fetched, rendered, events};
}

test("scope the CSS helper to accepted books, restoring even on a partial load", async () => {
  for (const complete of [false, true]) {
    const {viewer, items} = fixture();
    const state = [];
    const finish = schedule(viewer, null, null, null, null, (owner, scope) => {
      assert.equal(owner, viewer);
      assert.equal(typeof scope, "function");
      assert.equal(scope, owner.kitkatScope);
      state.push("on");
      return () => state.push("off");
    });
    viewer.layout.isFixed = true;
    assert.equal(viewer.kitkatPrepareSpine(), null);
    assert.deepEqual(state, []);
    viewer.layout.isFixed = false;
    await viewer.kitkatPrepareSpine();
    assert.deepEqual(state, ["on"]);
    if (complete) await Promise.all(items.map(item => item._render(viewer.layout)));
    assert.equal(finish(), complete);
    assert.deepEqual(state, ["on", "off"]);
    assert.equal(viewer.kitkatScope, undefined);
  }
});

test("reuse only the current href segment while preserving first-match order", async () => {
  const {viewer, items} = fixture();
  for (const [i, item] of items.entries()) {
    item.href = ["folder/one/two", "one", "two", "a//b", "/abc/", "d/", "장/읽기", "a/1", "end"][i];
    item.idref = "id" + i;
  }
  items[2].idref = "one";
  const finish = schedule(viewer);
  await viewer.kitkatPrepareSpine();
  const find = viewer.spine.kitkatFind;
  assert.equal(find.owner, viewer.spine);
  assert.equal(find.items, items);
  const check = () => {
    for (const target of ["one", "two", "abc", "읽기", "folder/one/two", "", "id0", "1", "missing"]) {
      assert.equal(find(target), items.find(item => item.href === target ||
        item.idref === target || item.href.split("/")[1] === target));
    }
  };
  check();
  assert.equal(find("one"), items[0]);
  items[0].href = "new/two";
  check();
  items[0].idref = "abc";
  check();
  items.reverse();
  check();
  const last = items.pop();
  check();
  items.unshift(last);
  check();
  assert.equal(finish(), false);
  assert.ok(!("kitkatFind" in viewer.spine));
});

test("respect custom paths, lookup ownership, and a nonextensible spine", async () => {
  for (const mode of ["normal", "occupied", "sealed", "replaced"]) {
    const {viewer, items} = fixture();
    const spine = viewer.spine;
    const other = () => {};
    if (mode === "occupied") spine.kitkatFind = other;
    if (mode === "sealed") Object.preventExtensions(spine);
    const finish = schedule(viewer);
    await viewer.kitkatPrepareSpine();
    if (mode === "normal") {
      let calls = 0;
      items[0].href = {split(separator) {
        assert.equal(separator, "/");
        return ["folder", String(++calls)];
      }};
      assert.equal(spine.kitkatFind("1"), items[0]);
      assert.equal(spine.kitkatFind("2"), items[0]);
      items[0].href = null;
      assert.throws(() => spine.kitkatFind("1"), TypeError);
    } else if (mode === "replaced") spine.kitkatFind = other;
    else assert.equal(spine.kitkatFind, mode === "occupied" ? other : undefined);
    await Promise.all(items.map(item => item._render(viewer.layout)));
    assert.equal(finish(), true);
    assert.equal(spine.kitkatFind, ["occupied", "replaced"].includes(mode) ? other : undefined);
  }
});

test("prepare JSON only for the recognized reader before initializing any chapter", async () => {
  const {viewer, fetched} = fixture();
  const seen = [];
  const finish = schedule(viewer, null, null, null, owner => {
    assert.equal(owner, viewer);
    seen.push(fetched.length);
  });
  viewer.archive = {};
  assert.equal(viewer.kitkatPrepareSpine(), null);
  viewer.archive = null;
  await viewer.kitkatPrepareSpine();
  assert.equal(viewer.kitkatPrepareSpine(), null);
  assert.deepEqual(seen, [0]);
  finish();
});

test("open at the saved chapter, defer distant requests and restore each renderer", async () => {
  const {viewer, items, fetched, rendered} = fixture();
  const originals = items.map(item => item._render);
  const finish = schedule(viewer);
  await viewer.kitkatPrepareSpine();
  assert.deepEqual(fetched, [3, 4, 5]);
  const run = i => items[i]._render(viewer.layout);
  const a = run(4);
  assert.equal(run(4), a);
  assert.equal(await a, 4);
  for (const i of [5, 6, 7, 8, 3, 2, 1, 0]) await run(i);
  assert.equal(finish(), true);
  assert.deepEqual(fetched.sort(), items.map((_, i) => i));
  assert.deepEqual(rendered, [4,5,6,7,8,3,2,1,0]);
  assert.deepEqual(items.map(item => item._render), originals);
  assert.equal(viewer.kitkatPrepareSpine, undefined);
});

test("leave preloaded, archived, fixed, short and unrecognized readers alone", () => {
  for (const change of [
    f => f.viewer.options.preload = true, f => f.viewer.archive = {},
    f => f.viewer.layout.isFixed = true, f => f.viewer.layout.isPageMode = false,
    f => f.items.length = 2, f => f.items[1].DOM = null,
    f => f.viewer.spine.get = () => null
  ]) {
    const f = fixture();
    change(f);
    const finish = schedule(f.viewer);
    assert.equal(f.viewer.kitkatPrepareSpine(), null);
    assert.deepEqual(f.fetched, []);
    assert.equal(finish(), true);
  }
});

test("an early load, failed request, failed render or destroyed viewer never completes the book", async () => {
  for (const failure of ["incomplete", "_init", "_render", "destroy"]) {
    const {viewer, items} = fixture();
    if (failure.startsWith("_")) items[8][failure] = () => Promise.reject(new Error("test"));
    const finish = schedule(viewer);
    await viewer.kitkatPrepareSpine();
    if (failure === "destroy") viewer.isDestroy = true;
    if (failure !== "incomplete") await assert.rejects(items[8]._render(viewer.layout));
    assert.equal(finish(), false);
  }
});

test("last page and new book only prepare the two chapters at the relevant edge", async () => {
  for (const href of ["lastpage", ""]) {
    const {viewer, fetched, events} = fixture();
    viewer.options.href = href;
    const finish = schedule(viewer);
    await viewer.kitkatPrepareSpine();
    assert.deepEqual(fetched, href ? [7, 8] : [0, 1]);
    finish();
    for (const name of ["touchstart", "touchend", "relocate"]) assert.equal(events[name], undefined);
  }
});

test("CSS fast path handles ordinary selectors and falls back for unsupported rules", async () => {
  const {viewer} = fixture();
  const finish = schedule(viewer);
  await viewer.kitkatPrepareSpine();
  for (const selectorText of ["body", "html", ".book > p", "p:first-child"]) {
    const rule = {type: 1, selectorText};
    assert.ok(viewer.kitkatScope(rule, "one"));
    const suffix = ["body", "html"].includes(selectorText) ? "" : " " + selectorText;
    assert.equal(rule.selectorText, ".epub-scope-one" + suffix);
    assert.equal(viewer.kitkatScope(rule, "one"), false);
  }
  for (const rule of [
    {type: 5}, {type: 1, selectorText: "p, pre"},
    {type: 1, selectorText: '[role="dialog"]'},
    {type: 1, selectorText: "p", originalSelectorText: "pre"},
    {type: 1, get selectorText() { return "p"; }, set selectorText(_) {}}
  ]) {
    const before = rule.selectorText;
    assert.equal(viewer.kitkatScope(rule, "one"), false);
    assert.equal(rule.selectorText, before);
  }
  finish();
  assert.equal(viewer.kitkatScope, undefined);
});

test("pause distant work during input, keep nearby chapters ready and bound continuous deferral", async () => {
  const {viewer, events, items, fetched} = fixture();
  const vm = require("node:vm");
  let now = 0;
  const setup = vm.runInNewContext("(" + schedule.toString() + ")", {
    Date: {now: () => now}, setTimeout(fn, ms) {
      now += ms;
      events.touchstart();
      fn();
    }
  });
  const finish = setup(viewer);
  await viewer.kitkatPrepareSpine();
  events.touchstart();
  await items[4]._render(viewer.layout);
  assert.equal(now, 0);
  assert.equal(finish.interacting(), true);
  await items[7]._render(viewer.layout);
  assert.equal(now, 4200);
  assert.deepEqual(fetched, [3,4,5,7]);
  finish();
  assert.equal(finish.interacting(), false);
});

test("yield between DOM insertion and measurement using the original deadline", async () => {
  const {viewer, events, items} = fixture();
  const vm = require("node:vm");
  let now = 0;
  const delays = [];
  const setup = vm.runInNewContext("(" + schedule.toString() + ")", {
    Date: {now: () => now}, setTimeout(fn, ms) {
      delays.push(ms);
      now += ms;
      fn();
    }
  });
  const target = items[8];
  const value = {};
  const append = async function (layout) {
    assert.equal(this, target);
    assert.equal(layout, viewer.layout);
    assert.equal(target._appendContents, append);
    now += 2000;
    events.touchend();
    return value;
  };
  Object.setPrototypeOf(target, {_appendContents: append});
  target._render = async function (layout) {
    assert.equal(await this._appendContents(layout), value);
    assert.equal(now, 4200);
  };
  const finish = setup(viewer);
  await viewer.kitkatPrepareSpine();
  await target._render(viewer.layout);
  assert.deepEqual(delays, [50, 2150]);
  assert.equal(Object.hasOwn(target, "_appendContents"), false);
  assert.equal(finish(), false);
});

test("preserve append errors and cancel measurement when the viewer closes", async () => {
  for (const close of [true, false]) {
    const {viewer, events, items} = fixture();
    const target = items[8];
    const append = target._appendContents = async () => {
      if (!close) throw new Error("append failed");
      events.touchstart();
    };
    let measured = false;
    target._render = async function () {
      await this._appendContents();
      measured = true;
    };
    const setup = require("node:vm").runInNewContext("(" + schedule.toString() + ")", {
      setTimeout(fn, ms) {
        if (ms > 50) viewer.isDestroy = true;
        fn();
      }
    });
    const finish = setup(viewer);
    await viewer.kitkatPrepareSpine();
    await assert.rejects(target._render(viewer.layout), close ? /Viewer closed/ : /append failed/);
    assert.equal(measured, false);
    assert.equal(target._appendContents, append);
    assert.equal(finish(), false);
  }
});

test("the progress counter follows completed renders, including shared promises, not prefetch", async () => {
  const {viewer, items} = fixture();
  const finish = schedule(viewer);
  const counts = [];
  finish.rendered = (n, total) => counts.push([n, total]);
  await viewer.kitkatPrepareSpine();
  assert.deepEqual(counts, [[0, 9]]);
  const first = items[4]._render(viewer.layout);
  assert.equal(items[4]._render(viewer.layout), first);
  await first;
  assert.deepEqual(counts, [[0, 9], [1, 9]]);
  await Promise.all(items.filter((_, i) => i !== 4).map(item => item._render(viewer.layout)));
  assert.equal(finish(), true);
  assert.deepEqual(counts, Array.from({length: 10}, (_, n) => [n, 9]));
});

function styledBook(count = 19) {
  const origin = "http://127.0.0.1:9080/";
  const link = name => origin + "Styles/" + name + ".css";
  const links = [link("theme"), link("body")];
  const viewer = {
    spine: {length: count}, resource: {links}, url: {baseURL: origin + "Text/"},
    layout: {divisor: 1, isPageMode: true}, _fileUrls: ["container"],
    options: {href: "saved", chapterPageSize: new Array(count).fill(200)}
  };
  return {viewer, links, finish: schedule(viewer)};
}

test("start local styles in order and consume once at the original parsing step", async () => {
  const {viewer, links, finish} = styledBook();
  const requests = [];
  let resolve;
  const older = new Promise(ok => { resolve = ok; });
  const failure = new Error("unavailable stylesheet");
  const styles = viewer.kitkatPrepareSpine.styles;
  styles.start(link => {
    requests.push(link);
    return link === links[0] ? older : Promise.reject(failure);
  });
  styles.start(() => requests.push("duplicate"));
  assert.deepEqual(requests, links);
  assert.deepEqual(viewer._fileUrls, ["container"]);
  viewer._fileUrls.push("first chapter");
  const result = styles.take(links);
  assert.deepEqual(viewer._fileUrls, ["container", "first chapter", ...links]);
  assert.equal(styles.take(links), undefined);
  resolve("first");
  assert.deepEqual(await result, [
    {status: "fulfilled", value: "first"}, {status: "rejected", reason: failure}
  ]);
  finish();
  assert.equal(viewer.kitkatPrepareSpine, undefined);
});

test("a synchronous style error is raised in order at the original consumption point", () => {
  const {viewer, links, finish} = styledBook();
  links.push(links[0]);
  const styles = viewer.kitkatPrepareSpine.styles;
  const error = new Error("request failed");
  let calls = 0;
  styles.start(() => {
    if (++calls === 2) throw error;
    return Promise.reject(new Error("first stylesheet unavailable"));
  });
  assert.equal(calls, 2);
  assert.deepEqual(viewer._fileUrls, ["container"]);
  assert.throws(() => styles.take(links), e => e === error);
  assert.deepEqual(viewer._fileUrls, ["container", links[0], links[1]]);
  assert.equal(styles.take(links), undefined);
  finish();
});

test("foreign origins, archives, short books and unsupported layouts use the original style loader", () => {
  for (const prepare of [
    v => { v.url.baseURL = "https://example.org/Text/"; },
    v => { v.resource.links[1] = "http://127.0.0.1:90801/body.css"; },
    v => { v.resource.links[1] = "http://localhost:9080/body.css"; },
    v => { v.resource.links[1] = "http://127.0.0.1.example.org:9080/body.css"; },
    v => { v.resource.links[0] = "../style.css"; },
    v => { v.resource.links.length = 7; }, v => { delete v.resource.links[0]; },
    v => { v.archive = {}; }, v => { v.options.preload = true; },
    v => { v.spine.length = v.options.chapterPageSize.length = 17; },
    v => { v.isDestroy = true; }, v => { v.isSettingMode = true; },
    v => { v.layout.isFixed = true; }, v => { v.layout.isPageMode = false; },
    v => { v.layout.divisor = 2; }, v => { v.options.href = ""; },
    v => { v.options.chapterPageSize.length--; }
  ]) {
    const {viewer, links, finish} = styledBook();
    prepare(viewer);
    let calls = 0;
    viewer.kitkatPrepareSpine.styles.start(() => ++calls);
    assert.equal(calls, 0);
    assert.equal(viewer.kitkatPrepareSpine.styles.take(links), undefined);
    finish();
  }
});

test("retire early CSS results on changed resources, teardown or a changed link order", () => {
  for (const change of [
    v => { v.resource.links.reverse(); }, v => { v.resource.links.shift(); },
    v => { v.resource = {...v.resource}; }, v => { v.options = {...v.options}; },
    v => { v.archive = {}; }, v => { v.isDestroy = true; },
    v => { v.options.headers = {}; }, v => { v.isSettingMode = true; },
    (v, finish) => finish()
  ]) {
    const {viewer, links, finish} = styledBook();
    const styles = viewer.kitkatPrepareSpine.styles;
    styles.start(() => "cached");
    change(viewer, finish);
    assert.equal(styles.take(links), undefined);
    assert.deepEqual(viewer._fileUrls, ["container"]);
    finish();
  }
});
