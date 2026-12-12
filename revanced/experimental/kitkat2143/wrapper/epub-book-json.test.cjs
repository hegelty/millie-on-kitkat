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
