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
