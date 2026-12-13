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
