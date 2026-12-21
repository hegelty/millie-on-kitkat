const assert = require("node:assert/strict");
const test = require("node:test");
const warm = require("./epub-fonts.cjs");

const local = "http://127.0.0.1:4123";
const face = (fontFamily, src = 'url("' + local + '/font")') =>
  ({type: 5, style: {fontFamily, src}});
const text = fontFamily => ({type: 1, selectorText: ".chapter", style: {fontFamily}});

function trial(rules, configure = () => {}) {
  const measured = [];
  const context = {measureText(value) { measured.push([this.font, value]); }};
  const viewer = {url: {baseURL: local}, options: {}};
  const doc = {
    body: {}, styleSheets: [{rules}],
    createElement(tag) {
      if (tag === "a") return new URL(local);
      return {getContext: () => context};
    }
  };
  configure(viewer, doc);
  warm(viewer, doc);
  return measured;
}

test("measure only referenced local primary families once in declaration order", () => {
  const rules = [text("B"), face('"A"'), face("B", "url(" + local + "/book) format('truetype')"),
    face("C"), face("D"), text("'a', C"), text("A")];
  assert.deepEqual(trial(rules), [['16px "A"', "가A"], ["16px B", "가A"]]);
});

test("read CSSOM lengths and family names once per scan, then refresh on the next scan", () => {
  let sheetsRead = 0, lengths = 0, names = 0;
  function list(items) {
    return Object.assign({get length() { lengths++; return items.length; }}, items);
  }
  const rule = text("A");
  let name = "A";
  rule.style = {get fontFamily() { names++; return name; }};
  const rules = list([{}, rule, face("A"), {style: {fontFamily: ""}}]);
  const sheets = list([{rules}, {rules: null}, {rules: list([face("B")])}]);
  const viewer = {url: {baseURL: local}, options: {}};
  const measured = [];
  const context = {measureText() { measured.push(this.font); }};
  const doc = {
    body: {}, get styleSheets() { sheetsRead++; return sheets; },
    createElement(tag) {
      return tag === "a" ? new URL(local) : {getContext: () => context};
    }
  };
  warm(viewer, doc);
  name = "B";
  warm(viewer, doc);
  assert.deepEqual(measured, ["16px A", "16px B"]);
  assert.deepEqual([sheetsRead, lengths, names], [2, 6, 2]);
});

test("reject ambiguous, alternate and nonlocal font sources", () => {
  const rules = [text("A"), face("A")];
  for (const src of ["url(http://example.org/a)", "url(http://127.0.0.1:4124/font)",
    "url(https://127.0.0.1:4123/font)", "url(" + local + "/a),url(" + local + "/b)", "local(A)"]) {
    assert.deepEqual(trial([text("A"), face("A", src)]), []);
  }
  assert.deepEqual(trial([...rules, face("a")]), []);
  assert.deepEqual(trial(rules, v => { v.url.baseURL = "http://example.org/"; }), []);
});

test("skip custom fonts, unbounded collections and unavailable rendering APIs", () => {
  const rules = [text("A"), face("A")];
  assert.deepEqual(trial(rules, v => { v.options.fontFamily = "custom"; }), []);
  assert.deepEqual(trial(rules, (_, doc) => {
    Object.defineProperty(doc, "styleSheets", {get() { throw Error("unavailable"); }});
  }), []);
  assert.deepEqual(trial(rules, (_, doc) => { doc.styleSheets = [{get rules() { throw Error(); }}]; }), []);
  assert.deepEqual(trial(rules, (_, doc) => { doc.createElement = () => { throw Error(); }; }), []);
  assert.deepEqual(trial(Array.from({length: 9}, (_, i) => [text("f" + i), face("f" + i)]).flat()), []);
});

function warmed(viewerChanges) {
  const queue = [];
  const readings = [];
  const context = {measureText(sample) {
    readings.push(this.font);
    return {width: this.font.endsWith("serif") && this.font.includes(" B,") ? 8 : 10};
  }};
  const doc = {
    body: {}, styleSheets: [{rules: [text("A"), face("A"), text("B"), face("B")]}],
    createElement(tag) {
      return tag === "a" ? new URL(local) : {getContext: () => context};
    }
  };
  let elapsed = 0;
  const viewer = {url: {baseURL: local}, options: {}, epubDocument: doc};
  const warmup = require("node:vm").runInNewContext("(" + warm.toString() + ")", {
    setTimeout(fn, wait) { queue.push(fn); return queue.length; },
    Date: {now: () => elapsed}
  });
  warmup(viewer, doc);
  assert.equal(queue.length, 1);
  viewerChanges(viewer, context, queue, readings, t => { elapsed = t; });
}

test("revisit only unresolved local faces and bound the number of checks", () => {
  warmed((_, context, queue, readings) => {
    assert.deepEqual(readings, ["16px A", "16px B"]);
    for (let i = 0; i < 12; i++) {
      assert.equal(queue.length, 1);
      queue.shift()();
    }
    assert.equal(queue.length, 0);
    assert.equal(readings.filter(s => s.startsWith("18px A,")).length, 2);
    assert.equal(readings.filter(s => s.startsWith("18px B,")).length, 24);
  });
});

test("drop font work after loading, view replacement or timeout without blocking layout", () => {
  for (const change of [{isDestroy: true}, {isLoad: true}, {isSettingMode: true},
    {epubDocument: {}}, {options: {fontFamily: "another"}}]) {
    warmed((viewer, _, queue, readings) => {
      Object.assign(viewer, change);
      queue.shift()();
      assert.equal(readings.length, 2);
      assert.equal(queue.length, 0);
    });
  }
  warmed((_, context, queue, readings, setTime) => {
    setTime(16000);
    queue.shift()();
    assert.equal(readings.length, 2);
    assert.equal(queue.length, 0);
  });
  warmed((_, context, queue) => {
    context.measureText = () => { throw Error("unavailable"); };
    queue.shift()();
    assert.equal(queue.length, 0);
  });
});

test("stagger local hints for the inherited face only on a long opening", () => {
  for (const mode of ["long", "short", "few", "unavailable", "missing", "unused",
                      "destroy", "choice", "changed", "settings"]) {
    const timers = [], measured = [], contents = {};
    const context = {measureText() { measured.push(this.font); return {width: 18}; }};
    const rules = ["A", "B", "C"].flatMap(n => [text(n), face(n)]);
    rules.push(face("Unused"));
    const doc = {
      body: {}, styleSheets: [{rules}],
      createElement(tag) { return tag === "a" ? new URL(local) : {getContext: () => context}; },
      defaultView: {getComputedStyle(node) {
        if (node !== contents || mode === "unavailable") throw Error("detached");
        const name = mode === "missing" ? "system" : mode === "unused" ? "Unused" : '"C"';
        return {fontFamily: name + ", sans-serif"};
      }}
    };
    const viewer = {epubDocument: doc, url: {baseURL: local}, options: {}, layout: {width: 100},
      spine: {items: Array(mode === "few" ? 17 : 18)}};
    const warmup = require("node:vm").runInNewContext("(" + warm.toString() + ")", {
      setTimeout(fn, delay) { timers.push({fn, delay}); return timers.length; }
    });
    const opening = {width: mode === "short" ? 1500 : 1600, DOM: {contents}};
    const pending = warmup(viewer, doc, opening);
    const priority = !["short", "few", "missing", "unused", "unavailable"].includes(mode);
    assert.equal(typeof pending, priority ? "function" : "undefined");
    assert.deepEqual(measured, priority ? ["16px C"] : ["16px A", "16px B", "16px C"]);
    assert.equal(timers.length, 1);
    assert.equal(timers[0].delay, priority ? 1240 : 20);
    if (mode === "destroy") viewer.isDestroy = true;
    if (mode === "choice") viewer.options.fontFamily = "other";
    if (mode === "changed") viewer.epubDocument = {};
    if (mode === "settings") viewer.isSettingMode = true;
    timers.shift().fn();
    if (mode === "long") assert.equal(pending(), false);
    const cancelled = ["destroy", "choice", "changed", "settings"].includes(mode);
    for (const name of ["A", "B", "C"]) {
      assert.equal(measured.includes("18px " + name + ", serif"), !cancelled);
    }
    assert.equal(timers.length, 0);
  }
});

test("only a pending inherited local face can defer opening a long saved chapter", () => {
  for (const mode of ["late", "already", "other", "failed", "choice", "changed", "loaded", "expired"]) {
    const queue = [], contents = {};
    let t = 0, ready = mode === "already";
    const context = {measureText() {
      if (mode === "failed" && t) throw Error("detached");
      if (this.font === "18px A, serif" && !ready && mode !== "other") return {width: 12};
      if (this.font === "18px B, serif") return {width: 14};
      return {width: 18};
    }};
    const doc = {
      body: {}, styleSheets: [{rules: ["A", "B", "C"].flatMap(n => [text(n), face(n)])}],
      createElement(tag) { return tag === "a" ? new URL(local) : {getContext: () => context}; },
      defaultView: {getComputedStyle() { return {fontFamily: '"A", sans-serif'}; }}
    };
    const v = {epubDocument: doc, url: {baseURL: local}, options: {}, layout: {width: 100},
      spine: {items: Array(18)}};
    const setup = require("node:vm").runInNewContext("(" + warm.toString() + ")", {
      Date: {now: () => t}, setTimeout(fn) { queue.push(fn); }
    });
    const pending = setup(v, doc, {width: 1600, DOM: {contents}});
    t = 1240;
    queue.shift()();
    if (mode === "choice") v.options.fontFamily = "other";
    if (mode === "loaded") v.isLoad = true;
    if (mode === "changed") v.epubDocument = {};
    if (mode === "expired") t = 16000;
    assert.equal(pending(), mode === "late");
    ready = true;
    assert.equal(pending(), false);
  }
});
