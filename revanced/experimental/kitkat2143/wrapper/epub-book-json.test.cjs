const assert = require("node:assert/strict");
const test = require("node:test");
const vm = require("node:vm");
const bookSerializer = require("./epub-book-json.cjs");

test("book updates use the current TOC and preserve Unicode and escaping", () => {
  const encode = bookSerializer(JSON.stringify);
  const book = {toc: [{label: '한글 "목차"\n📚', children: []}], metadata: {empty: null}};
  assert.equal(encode(book), JSON.stringify(book));
  book.toc[0].children.push({label: "다음 장", page: 3});
  assert.equal(encode(book), JSON.stringify(book));
});

test("repair isolated high and low surrogates without splitting valid pairs", () => {
  const label = "\ud800📖\udfff\\ud800";
  const encode = bookSerializer(() => '{"toc":"' + label.replace(/\\/g, "\\\\") + '"}');
  assert.equal(encode({}), JSON.stringify({toc: label}));
});

test("do not fabricate a payload on serialization failure", () => {
  const book = {};
  book.toc = [book];
  assert.throws(() => bookSerializer(JSON.stringify)(book), TypeError);
});

test("inlined serializer keeps its original binding without changing other callers", () => {
  const context = vm.createContext({});
  const result = vm.runInContext(`
    (function (kitkatBookJSON) {
      JSON.stringify = function () { return "polyfilled"; };
      return [kitkatBookJSON({toc: null}), JSON.stringify({})];
    }).call(this, (${bookSerializer.toString()})(JSON.stringify));
  `, context);
  assert.deepEqual(Array.from(result), ['{"toc":null}', "polyfilled"]);
});

function freshViewer() {
  const win = vm.runInNewContext("({JSON, Function})");
  const doc = win.document = {defaultView: win};
  const content = {contentWindow: win, contentDocument: doc, hasAttribute: () => false};
  return win.book = {options: {}, DOM: {content}, epubDocument: doc, epubWindow: win};
}

test("the frame function is scoped to its document and survives later polyfills", () => {
  const encode = bookSerializer(() => '"fallback"');
  const viewer = freshViewer();
  const value = {toc: [{label: "가📖", page: 1}]};
  assert.equal(encode(value, viewer), '"fallback"');
  encode.prepare(viewer);
  viewer.epubWindow.JSON.stringify = () => '"later"';
  assert.equal(encode(value, viewer), JSON.stringify(value));
  value.toc[0].page++;
  assert.equal(encode(value, viewer), JSON.stringify(value));
  assert.equal(encode(value, freshViewer()), '"fallback"');
  viewer.epubDocument = {};
  assert.equal(encode(value, viewer), '"fallback"');
});

test("do not capture supplied, mismatched, inaccessible or patched frames", () => {
  for (const mutate of [
    v => { v.options.iframeSrc = "reader.html"; },
    v => { v.DOM.content.hasAttribute = n => n === "src"; },
    v => { v.DOM.content.hasAttribute = n => n === "srcdoc"; },
    v => { v.DOM.content.contentWindow = {}; },
    v => { v.DOM.content.contentDocument = {}; },
    v => { v.epubWindow.book = {}; },
    v => { v.epubDocument.defaultView = null; },
    v => { v.epubWindow.JSON.stringify = () => '"patched"'; },
    v => { v.epubWindow.JSON.stringify = JSON.parse; },
    v => { v.epubWindow.JSON.stringify = (() => '"patched"').bind(null); },
    v => { v.epubWindow.JSON.stringify = function stringify() { return "[native code]"; }; },
    v => { Object.defineProperty(v.epubWindow, "document", {get() { throw new Error("denied"); }}); }
  ]) {
    const encode = bookSerializer(() => '"fallback"');
    const viewer = freshViewer();
    mutate(viewer);
    encode.prepare(viewer);
    assert.equal(encode({}, viewer), '"fallback"');
  }
});

test("an inaccessible document after a successful capture uses the fallback", () => {
  const encode = bookSerializer(() => '"fallback"');
  const first = freshViewer();
  encode.prepare(first);
  assert.equal(encode({}, first), "{}");
  const other = freshViewer();
  Object.defineProperty(other, "epubDocument", {get() { throw new Error("detached"); }});
  encode.prepare(other);
  assert.equal(encode({}, other), '"fallback"');
  assert.equal(encode({}, first), "{}");
});

test("do not retry or mask a throwing getter when the frame is active", () => {
  const encode = bookSerializer(() => '"fallback"');
  const viewer = freshViewer();
  encode.prepare(viewer);
  let count = 0;
  assert.throws(() => encode({get toc() { count++; throw new Error("failed"); }}, viewer), /failed/);
  assert.equal(count, 1);
});
