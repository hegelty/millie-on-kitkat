const assert = require("node:assert/strict");
const execFile = require("node:util").promisify(require("node:child_process").execFile);
const fs = require("node:fs");
const os = require("node:os");
const path = require("node:path");
const test = require("node:test");
const vm = require("node:vm");

test("the rewritten viewer joins the same paths, including empty and relative segments", async t => {
  // Execute just the two synthetic Java fixtures. No viewer file or APK required.
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "epub-join-"));
  t.after(() => fs.rmSync(dir, {recursive: true, force: true}));
  await execFile("javac", ["--release", "8", "-d", dir,
    "membership/EpubLayoutBatch.java", "EpubLayoutBatchTest.java"], {cwd: __dirname});
  const {stdout: pair} = await execFile("java", ["-cp", dir,
    "me.hegelty.kitkatwrapper.EpubLayoutBatchTest", "--path-fixture"], {encoding: "utf8"});
  const lines = pair.trim().split(/\r?\n/);
  assert.equal(lines.length, 2);
  assert.notEqual(lines[0], lines[1]);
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
