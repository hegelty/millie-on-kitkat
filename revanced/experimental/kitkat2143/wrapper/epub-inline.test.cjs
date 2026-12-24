const assert = require("node:assert/strict");
const execFile = require("node:util").promisify(require("node:child_process").execFile);
const fs = require("node:fs");
const os = require("node:os");
const path = require("node:path");
const test = require("node:test");
const vm = require("node:vm");

// Compile synthetic fixtures only. Never execute a book or an APK in these tests.
async function fixture(t, flag) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "epub-inline-"));
  t.after(() => fs.rmSync(dir, {recursive: true, force: true}));
  await execFile("javac", ["--release", "8", "-d", dir,
    "membership/EpubLayoutBatch.java", "EpubLayoutBatchTest.java"], {cwd: __dirname});
  const {stdout} = await execFile("java", ["-cp", dir,
    "me.hegelty.kitkatwrapper.EpubLayoutBatchTest", flag], {encoding: "utf8"});
  const methods = stdout.trim().split(/\r?\n/);
  assert.equal(methods.length, 2);
  assert.notEqual(methods[0], methods[1]);
  return methods;
}

test("share a fresh top-level list across forward and reverse CFI scans", async t => {
  const [original, patched] = await fixture(t, "--block-fixture");
  for (const source of [original, patched]) {
    let observer, visits = 0;
    class Observer {
      constructor(notify) { this.notify = notify; observer = this; }
      observe(root) { this.root = root; }
      takeRecords() { return this.records.splice(0); }
      disconnect() { this.records = []; }
    }
    const child = ignored => ({nodeType: 1, ignored});
    const a = child(false), b = child(true), text = {nodeType: 3};
    const root = {childNodes: [a, b, text]};
    const items = [{DOM: {contents: root}}];
    const locations = {index: 0, _getElementInViewport(list, test, reverse) {
      return Array.from(reverse ? list.reverse() : list);
    }};
    const Bt = {locations, spine: {items, get: i => items[i]}, epubCfi: {getChildNodes: () => [text]}};
    const [forward, reverse] = vm.runInNewContext(source, {Bt, Node: {ELEMENT_NODE: 1},
      y(node, key) { assert.equal(key, "epub-ignore"); visits++; return node.ignored; }});
    assert.deepEqual(forward.value.call(locations), [a, text]);
    let active = true;
    let copies = 0;
    Bt.kitkatScope = {nodes(list) {
      assert.equal(list, root.childNodes);
      copies++;
      return list.slice();
    }};
    require("./epub-turn.cjs")(Bt, {defaultView: {MutationObserver: Observer}}, () => active);
    delete Bt.kitkatScope;
    visits = 0;
    assert.deepEqual(reverse.value.call(locations), [text, a]);
    assert.deepEqual(Bt.epubCfi.getChildNodes(root), [text]);
    assert.deepEqual(forward.value.call(locations), [a, text]);
    assert.equal(visits, source === original ? 4 : 2);
    b.ignored = false;
    observer.records.push({});
    assert.deepEqual(reverse.value.call(locations), [text, b, a]);
    root.childNodes.shift();
    observer.notify();
    assert.deepEqual(forward.value.call(locations), [b, text]);
    active = false;
    root.childNodes.pop();
    assert.deepEqual(forward.value.call(locations), [b]);
    assert.equal(copies, source === original ? 0 : 3);
  }
});

test("read the selector once per rule and preserve the shared line-height cache", async t => {
  const [guarded, patched] = await fixture(t, "--line-fixture");
  function measure(source) {
    const zn = Object.create(null), reads = [], writes = [];
    const spacing = vm.runInNewContext(source, {zn, i: 10, convert: parseFloat});
    const reader = {_repeatStyleRules(visit) {
      let selector;
      const rule = {
        get selectorText() { reads[reads.length - 1]++; return selector; }
      };
      // The same CSS rule can have a different selector on a later callback.
      for (const [key, height, parent] of [
        [".same", "1.5em"], [".same", "4em"], [".empty", ""],
        [".empty", "2em", true], [".other", "3em", true], [".same", ""]
      ]) {
        selector = key;
        reads.push(0);
        const style = {
          lineHeight: height,
          getPropertyPriority(name) {
            assert.equal(name, "line-height");
            return parent ? "important" : "";
          },
          setProperty(...args) { writes.push([key, ...args]); }
        };
        rule.style = parent ? undefined : style;
        rule.parentStyleSheet = parent ? {ownerNode: {style}} : undefined;
        visit(rule);
      }
    }};
    spacing.call(reader, 5);
    return {reads, writes, cache: {...zn}};
  }
  const before = measure(guarded), after = measure(patched);
  assert.deepEqual(before.reads, [3, 2, 3, 3, 3, 2]);
  assert.deepEqual(after.reads, [1, 1, 1, 1, 1, 1]);
  assert.deepEqual(after.cache, before.cache);
  assert.deepEqual(after.writes, before.writes);
  assert.deepEqual(after.writes, [
    [".same", "line-height", "2", ""], [".same", "line-height", "2", ""],
    [".empty", "line-height", "2.5", "important"], [".other", "line-height", "3.5", "important"],
    [".same", "line-height", "2", ""]
  ]);
});

test("use the spine's own lookup only for string targets and its original items", async t => {
  const [original, patched] = (await fixture(t, "--find-fixture")).map(source =>
    vm.runInNewContext('(' + source + ')', {
      Array, s: value => typeof value === "number", a: value => typeof value === "string",
      u: value => value == null
    }));
  const first = {href: "part/start/end", idref: "title"};
  const second = {href: "start", idref: "part/start/end"};
  const last = {href: "title", idref: "other"};
  const items = [first, second, last], spine = {items};
  const targets = ["part/start/end", "start", "title", "other", "end", "missing"];
  for (const key of targets) assert.equal(patched.call(spine, key), original.call(spine, key));

  const calls = [];
  function lookup(key) {
    assert.equal(this, spine);
    calls.push(key);
    return original.call(spine, key);
  }
  spine.kitkatFind = Object.assign(lookup, {owner: spine, items});
  for (const value of [0, 1, -1, 4, null, undefined, false, {}]) {
    assert.equal(patched.call(spine, value), original.call(spine, value));
  }
  assert.deepEqual(calls, []);
  // An earlier path segment or idref takes precedence over a later exact href.
  assert.deepEqual(targets.map(key => patched.call(spine, key)), [first, first, first, last, undefined, undefined]);
  assert.deepEqual(calls, targets);

  const borrowed = {items, kitkatFind: lookup};
  assert.equal(patched.call(borrowed, "other"), last);
  spine.items = [second, first];
  assert.equal(patched.call(spine, "start"), second);
  spine.items = items;
  items.find = function (predicate) {
    assert.equal(this, items);
    assert.equal(predicate(first), true);
    return last;
  };
  assert.equal(patched.call(spine, "start"), last);
  delete items.find;
  assert.deepEqual(calls, targets);
  for (const value of [null, {owner: spine, items}, () => { throw Error("foreign lookup"); }]) {
    spine.kitkatFind = value;
    assert.equal(patched.call(spine, "start"), first);
  }
});

test("keep chapter queries and callbacks with and without the layout helper", async t => {
  const [original, patched] = await fixture(t, "--nodes-fixture");
  function visit(source, enabled) {
    const calls = [], copies = [];
    const node = {get href() { calls.push("href"); return "local"; }};
    const xml = {
      querySelector(tag) { calls.push(tag); return xml; },
      querySelectorAll(tag) { calls.push(tag); return {0: node, length: 1}; }
    };
    const scope = enabled ? {nodes(list) { copies.push(list); return Array.from(list); }} : undefined;
    const methods = vm.runInNewContext(source, {
      w: value => value, z: null,
      r: () => ({mark: fn => fn, wrap: (fn, _, owner) => fn.call(owner, {next: 0})}),
      cb: element => { assert.equal(element, node); calls.push("link callback"); }
    });
    const chapter = {api: {kitkatScope: scope}, xml};
    for (const method of methods.slice(0, 2)) method.value.call(chapter);
    return {calls, copies};
  }
  const baseline = visit(original, false);
  assert.deepEqual(visit(patched, false), baseline);
  const fast = visit(patched, true);
  assert.deepEqual(fast.calls, baseline.calls);
  assert.equal(fast.copies.length, 9);
  assert.equal(fast.copies[7], fast.copies[8]);
});

test("only shorten a measured non-scroll deadline, keeping the original event and promise", async t => {
  const [before, after] = (await fixture(t, "--schedule-fixture")).map(source =>
    vm.runInNewContext('(' + source + ')', {Date: {now: () => 1000}}));
  function run(fn, scroll, options, own = false) {
    const pendingRelocated = {}, event = scroll ? {} : undefined;
    let arms = 0;
    const target = {pendingRelocated, _armRelocated() { arms++; }, ...options};
    if (own) target.kitkatReady.locations = target;
    assert.equal(fn.call(target, scroll, event), pendingRelocated);
    assert.equal(target._pendingEvent, event);
    return [target._updateDeadline, target._scrollDeadline, arms];
  }
  assert.deepEqual(run(after, false, {kitkatReady: () => true}, true), [1000, undefined, 1]);
  assert.deepEqual(run(before, false, {kitkatReady: () => true}, true), [1250, undefined, 1]);
  assert.deepEqual(run(after, false, {kitkatReady: () => false}, true), [1250, undefined, 1]);
  for (const flag of [true, undefined, null, 0]) {
    const mustNotCall = {kitkatReady() { throw new Error("not a normal update"); }};
    assert.deepEqual(run(after, flag, mustNotCall, true), run(before, flag, {}));
  }
  for (const options of [{}, {kitkatReady: true}, {kitkatReady: () => true},
                         {_updateDeadline: 1170, timeoutId: 1}, {_scrollDeadline: 1110, timeoutId: 2}]) {
    for (const scroll of [true, false, undefined, null, 0]) {
      assert.deepEqual(run(after, scroll, options), run(before, scroll, options));
    }
  }
});

test("snapshot each font-family set in insertion order, even after duplicate declarations", async t => {
  const methods = await fixture(t, "--family-fixture");
  const [original, fast] = methods.map(fn => vm.runInNewContext('"use strict";(' + fn + ')'));
  function run(fn, rules, isFixed) {
    const history = [];
    const resource = {set families(names) {
      assert.ok(Array.isArray(names));
      assert.ok(!history.includes(names));
      history.push(names);
    }};
    const count = fn.call({resource, rules, layout: {isFixed}, options: {}});
    return [count, history.map(list => Array.from(list))];
  }
  for (const rules of [[], [""], ["A", "A", " B,A , B ", " 가, 나, 가", ","],
                       ["constructor, __proto__", "toString", "'a,b', C"],
                       Array.from({length: 70}, (_, i) => "f" + (i % 11) + ", fallback")]) {
    for (const fixed of [true, false]) assert.deepEqual(run(fast, rules, fixed), run(original, rules, fixed));
  }
  // A different collection with the same local variable name can override
  // iteration. Preserve the original iterator in that case.
  for (const override of [
    "n[Symbol.iterator]=function*(){yield 'custom'};",
    "n.forEach=function(){throw Error()};",
    "n=new Map();n.add=function(v){n.set(v,v)};"
  ]) {
    const [before, after] = methods.map(fn => vm.runInNewContext('(' +
      fn.replace("this.rules.", override + "this.rules.") + ')'));
    const rules = ["A", "B"];
    assert.deepEqual(JSON.stringify(run(after, rules, false)), JSON.stringify(run(before, rules, false)));
  }
  const noSpread = vm.runInNewContext('(' + methods[1] + ')', {
    Array: {isArray: Array.isArray, from() { throw new Error("slow path"); }}
  });
  assert.deepEqual(run(noSpread, ["A, B"], false), [1, [["A", "B"]]]);
});

test("the rewritten viewer joins the same paths, including empty and relative segments", async t => {
  const lines = await fixture(t, "--path-fixture");
  const [original, fast] = lines.map(fn => vm.runInNewContext('"use strict";(' + fn + ')'));
  const parts = ["", "/", "//", ".", "..", "./", "../", "a/b", "a///b", "한글", "./../..",
    "/../", "%2F", "http://localhost:13000", "file:///a/b/", "./한글?a+b=#1", "잘/..//.", "1".repeat(510)];
  function check(...args) {
    assert.equal(fast(...args), original(...args));
  }
  check();
  for (const a of parts) {
    check(a);
    for (const b of parts) {
      check(a, b);
      for (const c of parts) check(a, b, c);
    }
  }
  check("a", new String("b"));
  check({split: () => ["..", "a"]}, "c");
  check("a", {split: () => ["b", "c"]});
  for (const value of [0, null, undefined, {}]) {
    for (const join of [original, fast]) assert.throws(() => join("a", value), {name: "TypeError"});
  }
});

async function compileBundle(t, source, kind) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "epub-bundled-"));
  t.after(() => fs.rmSync(dir, {recursive: true, force: true}));
  const file = path.join(dir, "Fixture.java");
  fs.writeFileSync(file, `package me.hegelty.kitkatwrapper;
public class Fixture {
    public static void main(String[] args) {
        String input = args[0];
        if (args[1].equals("inline")) {
            System.out.println(PrecompileViewer.inlineBridge(input));
            return;
        }
        if (args[1].equals("tap")) {
            System.out.println(PrecompileViewer.pairTap(input));
            for (String invalid : new String[] {"", input + input, input.replace("_onSelEnd", "end")}) {
                try {
                    PrecompileViewer.pairTap(invalid);
                    throw new AssertionError("invalid selection site");
                } catch (IllegalStateException expected) {}
            }
            return;
        }
        if (args[1].equals("nodes")) {
            System.out.println(PrecompileViewer.collectCfiNodes(input));
            for (String invalid : new String[] {"", input + input, input.replace("epub-ignore", "ignore")}) {
                try {
                    PrecompileViewer.collectCfiNodes(invalid);
                    throw new AssertionError("invalid CFI node site");
                } catch (IllegalStateException expected) {}
            }
            return;
        }
        if (args[1].equals("ticker")) {
            System.out.println(PrecompileViewer.sleepIdleTicker(input));
            for (String invalid : new String[] {"", input + input}) {
                try {
                    PrecompileViewer.sleepIdleTicker(invalid);
                    throw new AssertionError("invalid ticker site");
                } catch (IllegalStateException expected) {}
            }
            return;
        }
        System.out.println(PrecompileViewer.coalesceOpening(PrecompileViewer.overlapStyles(input)));
        for (String invalid : new String[] {"", input + input}) {
            try {
                PrecompileViewer.overlapStyles(invalid);
                throw new AssertionError("invalid style site");
            } catch (IllegalStateException expected) {}
            try {
                PrecompileViewer.coalesceOpening(invalid);
                throw new AssertionError("invalid timer site");
            } catch (IllegalStateException expected) {}
        }
    }
}`);
  await execFile("javac", ["--release", "8", "-d", dir,
    "membership/EpubLayoutBatch.java", "PrecompileViewer.java", file], {cwd: __dirname});
  const result = await execFile("java", ["-cp", dir, "me.hegelty.kitkatwrapper.Fixture", source, kind]);
  return result.stdout;
}

test("the inline bridge keeps its scope and the already loaded reader", async t => {
  const bridge = await compileBundle(t,
    'var privateBridge = 123; this.seen = [kkBundled2143, this === window, ePub];', "inline");
  const doc = {ePub: {}, kkBundled2143: "outer"};
  doc.window = doc;
  vm.runInNewContext(bridge, doc);
  assert.deepEqual([...doc.seen], [false, true, doc.ePub]);
  assert.equal(doc.kkBundled2143, "outer");
  assert.equal(doc.privateBridge, undefined);
});

test("pair only the primary mouse fallback of an unfinished KitKat tap", async t => {
  const source = [
    '([{key:"_onSelStart",value:function(t){',
    'this.starts++;this._isTouchStart=t.type==="touchstart";',
    'var r=this._isTouchStart?t.touches[0]:t;this._touchType=r.touchType;',
    'this._isPressDown=!0,this._startX=r.clientX;',
    'if(this._isTouchStart)this._longPressTimer=setTimeout(()=>{if(!this.selections)this.selections++;},500);',
    'else this.selections++;}},{key:"_onSelEnd",value:function(t){',
    'this._isPressDown=false;clearTimeout(this._longPressTimer);this.ends++;}}])'
  ].join("");
  const patched = await compileBundle(t, source, "tap");
  function fixture(text, touches = [{}]) {
    const state = {starts: 0, ends: 0, selections: 0};
    let timer, now = 1000;
    const [start, end] = vm.runInNewContext(text, {
      Date: {now: () => now},
      setTimeout(fn) { timer = fn; return 1; },
      clearTimeout(id) { if (id === 1) timer = null; }
    });
    const target = {}, point = {clientX: 35.5, clientY: 52.2};
    const send = event => start.value.call(state, event);
    if (touches) send({type: "touchstart", target, touches: touches.map(t => ({...point, ...t}))});
    return {
      state,
      mouse(overrides, delay = 320) {
        now += delay;
        send({type: "mousedown", button: 0, target, clientX: 36, clientY: 52, ...overrides});
      },
      hold() { if (timer) timer(); },
      end(type) { end.value.call(state, {type}); }
    };
  }
  for (const [text, starts, selections] of [[source, 2, 1], [patched, 1, 0]]) {
    const tap = fixture(text);
    tap.mouse();
    tap.hold();
    tap.end("mouseup");
    assert.deepEqual([tap.state.starts, tap.state.ends, tap.state.selections], [starts, 1, selections]);
    assert.ok(!tap.state._kkDown);
  }
  const held = fixture(patched);
  held.hold();
  held.end("touchend");
  assert.equal(held.state.selections, 1);
  assert.equal(held.state._kkDown, null);
  held.mouse();
  assert.equal(held.state.selections, 2);
  for (const [touches, event, delay] of [
    [null], [[{}, {}]], [[{touchType: "stylus"}]], [undefined, {button: 2}],
    [undefined, {target: {}}], [undefined, {clientX: 38}], [undefined, {clientY: 49}],
    [undefined, {}, -1], [undefined, {}, 900]
  ]) {
    const other = fixture(patched, touches);
    other.mouse(event, delay);
    assert.equal(other.state.selections, 1);
  }
});

test("pinned CFI collection preserves every descendant index with one output array", async t => {
  const original = String.raw`({key:"getChildNodes",value:function(t){if(t){for(var e=[],n=t.childNodes.length,r=0;r<n;r++){var i=t.childNodes[r];(i.nodeType!==Node.TEXT_NODE||i.nodeType===Node.TEXT_NODE&&/\S+/g.test(i.textContent))&&e.push(i),i.nodeType===Node.ELEMENT_NODE&&(y(i,"epub-ignore")||e.push.apply(e,Ot(this.getChildNodes(i))))}return e}}})`;
  const updated = await compileBundle(t, original, "nodes");
  function reader(source) {
    const stats = {copies: 0, checks: 0};
    const entry = vm.runInNewContext(source, {
      Node: {TEXT_NODE: 3, ELEMENT_NODE: 1},
      y(n, name) { assert.equal(name, "epub-ignore"); stats.checks++; return n.ignored; },
      Ot(list) { stats.copies++; return list.slice(); }
    });
    return {getChildNodes: entry.value, stats};
  }
  const a = reader(original), b = reader(updated);
  const text = value => ({nodeType: 3, textContent: value});
  let listReads = 0;
  const element = (...children) => ({
    nodeType: 1,
    get childNodes() { listReads++; return children; }
  });
  const hidden = {nodeType: 1, ignored: true, get childNodes() { throw new Error("ignored subtree"); }};
  const small = element(text("  "), text("가"), {nodeType: 8}, hidden,
    element(element(text("a")), text("\u00a0"), {nodeType: 4}), text("\u200b"));
  function check(root) {
    const copiesBefore = a.stats.copies;
    const reference = a.getChildNodes(root);
    const visitedParents = 1 + a.stats.copies - copiesBefore;
    listReads = 0;
    const actual = b.getChildNodes(root);
    assert.equal(listReads, visitedParents);
    assert.equal(actual.length, reference.length);
    for (let i = 0; i < actual.length; i++) assert.equal(actual[i], reference[i]);
    assert.equal(a.stats.checks, b.stats.checks);
    assert.equal(b.stats.copies, 0);
    return actual;
  }
  assert.equal(b.getChildNodes(null), undefined);
  check(element());
  const seen = check(small);
  assert.equal(seen[2], hidden);
  assert.equal(seen.length, 8);
  seen.reverse();
  small.childNodes[0].textContent = "요";
  assert.equal(check(small)[0], small.childNodes[0]);

  const long = element();
  for (let i = 0; i < 1377; i++) {
    const child = i % 13 ? element(text(String(i))) : hidden;
    long.childNodes.push(element(child), text("\n"));
  }
  const copiesBefore = a.stats.copies;
  check(long);
  assert.equal(a.stats.copies - copiesBefore, 2 * 1377 - Math.ceil(1377 / 13));
  let nested = text("end");
  for (let i = 0; i < 128; i++) nested = element(nested);
  assert.equal(check(nested).length, 128);
});

test("an inline ticker with renamed bindings wakes and keeps its periodic check", async t => {
  const versions = await fixture(t, "--ticker-fixture");
  for (const [index, code] of versions.entries()) {
    const slept = [], painted = [];
    const clock = {
      frame: 0, _listeners: [],
      sleep() { slept.push(this.frame); },
      add(fn) { this._listeners.push(fn); }
    };
    const root = {_ts: 1, _first: null, render() { painted.push(clock.frame); }};
    const context = {$t: clock, Rt: root, rA: {}, to() {}, start() {}};
    vm.runInNewContext(code, context);
    const tick = frame => { clock.frame = frame; clock._listeners[0](frame); };
    tick(1);
    tick(2);
    root._first = {_ts: 1};
    tick(3);
    root._first = null;
    tick(30);
    assert.deepEqual(painted, [1, 2, 3, 30]);
    assert.deepEqual(slept, index ? [2, 30] : [30]);
    assert.equal(context.E2, 150);
    // A forwarding listener can enter the root without being that root.
    // Its own work still needs the clock running.
    const custom = {...context, rA: {}, cb: {updateRoot: frame => custom.rA.updateRoot(frame)}};
    clock._listeners.length = 0;
    slept.length = 0;
    vm.runInNewContext(code.replace(".add(rA.updateRoot)", ".add(cb.updateRoot)"), custom);
    tick(2);
    assert.deepEqual(slept, []);
  }
});

async function tickerFixture(t) {
  const input = `(function (Go,Tr,Br,xi,Ei,paint,oa) {
    var kr;
    if (Tr._ts&&(paint(),kr=Go.frame),Go.frame>=Ei){Ei+=Br.autoSleep||120;Go.regular()}
    return [kr,Ei]
  })`;
  return vm.runInNewContext(await compileBundle(t, input, "ticker"));
}

test("the bundled ticker sleeps early only on an idle second frame", async t => {
  const tick = await tickerFixture(t);
  function run({frame = 2, first = null, lazy = [], listeners = 1, custom = false, autoSleep = 120, next = 30} = {}) {
    const calls = [];
    const clock = {frame, _listeners: new Array(listeners).fill(custom ? () => {} : tick),
      sleep() { calls.push("sleep"); }, regular() { calls.push("regular"); }};
    const [drawn, due] = tick(clock, {_ts: 1, _first: first}, {autoSleep}, lazy, next,
      () => calls.push("paint"), {updateRoot: tick});
    assert.equal(drawn, frame);
    assert.equal(due, next + (frame >= next ? autoSleep || 120 : 0));
    return calls;
  }
  assert.deepEqual(run(), ["paint", "sleep"]);
  for (const options of [{frame: 1}, {frame: 3}, {first: {_ts: 1}}, {first: {_ts: 0}}, {lazy: [{}]},
    {listeners: 2}, {listeners: 0}, {custom: true}, {autoSleep: 0}, {autoSleep: 20}, {next: 150}]) {
    assert.deepEqual(run(options), ["paint"]);
  }
  assert.deepEqual(run({frame: 30}), ["paint", "regular"]);
  assert.deepEqual(run({frame: 150, next: 150}), ["paint", "regular"]);
});

test("new work wakes the idle ticker and keeps the original periodic deadline", async t => {
  const tick = await tickerFixture(t);
  const timeline = {_ts: 1, _first: null};
  let due = 30, scheduled = false;
  const sleeps = [], frames = [];
  const clock = {
    frame: 0, _listeners: [tick],
    sleep() { scheduled = false; sleeps.push(this.frame); },
    wake() { scheduled = true; },
    regular() { if (!timeline._first) this.sleep(); }
  };
  function advance() {
    if (!scheduled) return;
    // The ticker requests the following frame before dispatching listeners.
    clock.frame++;
    [, due] = tick(clock, timeline, {autoSleep: 120}, [], due,
      () => frames.push(clock.frame), {updateRoot: tick});
  }
  clock.wake();
  advance();
  advance();
  advance();
  assert.deepEqual(frames, [1, 2]);
  assert.deepEqual(sleeps, [2]);
  timeline._first = {_ts: 1};
  clock.wake();
  advance();
  assert.deepEqual(frames, [1, 2, 3]);
  timeline._first = null;
  for (let i = 0; i < 28; i++) advance();
  assert.equal(clock.frame, 30);
  assert.deepEqual(sleeps, [2, 30]);
  assert.equal(due, 150);
});

test("the pinned reader preserves the CSS fallback and every unpaired location timer", async t => {
  const source = `({
    open:function(t){return t._initFrame()},
    css:function(t,u){return Promise.allSettled(u.map(function(e){return t._fileUrls.push(e),x({url:e,headers:t.options.headers})}))},
    update:function(){var t=this;this._relocate(),setTimeout(function(){return t._relocated()},250)},
    finish:function(t){setTimeout(function(){delete t.isPrepend,delete t.startIndex},250)}
  })`;
  const stdout = await compileBundle(t, source, "loading");
  const timers = [], visits = [];
  const methods = vm.runInNewContext(stdout, {
    setTimeout(fn, ms) { timers.push({fn, ms}); },
    x({url, headers}) { assert.equal(headers, "same"); visits.push(url); return url; }
  });
  for (const early of [true, false]) {
    const viewer = {_initFrame() { visits.push("frame"); }, options: {headers: "same"}, _fileUrls: []};
    if (early) {
      let result;
      viewer.kitkatPrepareSpine = {styles: {
        start(request) { result = Promise.allSettled([request("sheet")]); },
        take() { viewer._fileUrls.push("sheet"); return result; }
      }};
    }
    methods.open(viewer);
    const [response] = await methods.css(viewer, ["sheet"]);
    assert.equal(response.value, "sheet");
    assert.deepEqual(viewer._fileUrls, ["sheet"]);
    assert.deepEqual(visits.splice(0), early ? ["sheet", "frame"] : ["frame", "sheet"]);
  }
  const loc = {_relocate() { visits.push(1); }, _relocated() { visits.push(2); }};
  for (const paired of [undefined, false, true]) {
    if (paired !== undefined) loc.kitkatOpeningScan = Object.assign(() => () => paired, {locations: loc});
    methods.update.call(loc);
    const timer = timers.shift();
    assert.equal(timer.ms, 250);
    timer.fn();
    assert.deepEqual(visits.splice(0), paired ? [1] : [1, 2]);
  }
  for (const ready of [undefined, false, true]) {
    if (ready !== undefined) loc.kitkatReady = Object.assign(final => final && ready, {locations: loc});
    const viewer = {locations: loc, startIndex: 3};
    methods.finish(viewer);
    assert.equal(viewer.startIndex, 3);
    const timer = timers.shift();
    assert.equal(timer.ms, ready ? 0 : 250);
    timer.fn();
    assert.equal(viewer.startIndex, undefined);
  }
});
