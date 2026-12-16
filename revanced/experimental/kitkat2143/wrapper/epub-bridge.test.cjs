const assert = require("node:assert/strict");
const test = require("node:test");
const vm = require("node:vm");
const adaptBridge = require("./epub-bridge.cjs");
const serializer = require("./epub-book-json.cjs");

const point = "JSON.stringify({contentWidth:this.viewer.layout.width,contentHeight:this.viewer.layout.height,touchX:t.clientX,touchY:t.clientY})";
const fixture = [
  "console.log(t),console.log(r.cfi);",
  'console.log("_getLocations : "+this.viewer.locations.cfi),this.viewer.locations.cfi;',
  "console.log(this.viewer.locations),g.close();".repeat(3),
  "JSON.stringify({toc:this.getToc(),metadata:this.viewer.package.metadata});".repeat(5),
  "window.native.location(JSON.stringify(this._getLocations()));".repeat(4),
  ...["didTouchStartContentView", "didTouchEndContentView", "didTouchContentView", "didMoveSelection"]
    .map(method => "var p=" + point + ";window.native." + method + "(p);")
].join("\n");

function run(script) {
  const calls = [];
  const bridge = {};
  const state = {
    viewer: {layout: {width: 1072, height: 1448}, locations: {cfi: "장📖"}, package: {metadata: {}}},
    window: {native: bridge}, console: {log() {}}, g: {close() { calls.push("close"); }},
    t: {clientX: 1008.25, clientY: 0}, r: {cfi: null}, getToc: () => [],
    _getLocations() { return this.viewer.locations; },
    kitkatBridgeJSON: serializer(JSON.stringify)
  };
  for (const method of ["location", "didTouchStartContentView", "didTouchEndContentView", "didTouchContentView", "didMoveSelection"]) {
    bridge[method] = data => calls.push([method, data]);
  }
  vm.runInNewContext(script, state);
  return calls;
}

test("location, menu close and tap callbacks retain their arguments and ordering", () => {
  const result = adaptBridge(fixture);
  assert.deepEqual(run(result), run(fixture));
  assert.equal(result.match(/kitkatBridgeJSON\(/g).length, 12);
  assert.equal(result.match(/,this\.viewer\)/g).length, 12);
  assert.ok(result.includes(point + ";window.native.didMoveSelection("));
  assert.ok(!result.includes("console.log"));
});

test("reject missing, repeated and already adapted handlers", () => {
  for (const input of [fixture.replace("didTouchContentView", "other"), fixture + fixture, adaptBridge(fixture)]) {
    assert.throws(() => adaptBridge(input), /Unexpected EPUB bridge/);
  }
});

test("reuse only the built-in reader's complete bridge prerequisites", () => {
  const prepared = adaptBridge.prepared.toString();
  function run(bundled, remove = "") {
    return vm.runInNewContext(remove + ";(" + prepared + ")(bundled)", {bundled});
  }
  assert.equal(run(true), true);
  assert.equal(run(false), false);
  for (const api of ["Map", "Map.prototype.get", "Set", "Set.prototype.has", "Symbol",
    "Promise", "Promise.allSettled", "Promise.prototype.finally", "Number.isInteger",
    "Object.assign", "Object.getOwnPropertySymbols", "Array.from", "Array.prototype.find",
    "Array.prototype.includes", "String.prototype.startsWith", "String.prototype.endsWith",
    "String.prototype.includes"]) {
    assert.equal(run(true, api + " = undefined"), false, api);
  }
  assert.equal(run(true, "WeakMap = WeakSet = Object.entries = Number.isFinite = undefined"), true);
});
