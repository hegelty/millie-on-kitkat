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
  assert.deepEqual(trial(rules, (_, doc) => { doc.styleSheets = [{get rules() { throw Error(); }}]; }), []);
  assert.deepEqual(trial(rules, (_, doc) => { doc.createElement = () => { throw Error(); }; }), []);
  assert.deepEqual(trial(Array.from({length: 9}, (_, i) => [text("f" + i), face("f" + i)]).flat()), []);
});
