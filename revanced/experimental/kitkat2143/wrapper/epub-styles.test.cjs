const assert = require("node:assert/strict");
const test = require("node:test");
const install = require("./epub-styles.cjs");

// Same collection and callback structure as the recognized minified method.
function iterator(items) {
  let position = 0;
  return {
    s() {},
    n() { return position < items.length ? {value: items[position++]} : {done: true}; },
    e(error) { throw error; },
    f() {}
  };
}
function callable(value) { return typeof value === "function"; }
const original = function(t){for(var e=this.epubDocument.styleSheets,n=0,r=Array.from(e);n<r.length;n++){var i,a=r[n],s=a.rules,u=iterator(s=s?Array.from(a.rules):Array.from(a.ownerNode.style));try{for(u.s();!(i=u.n()).done;){var c=i.value;callable(t)&&t(c)}}catch(t){u.e(t)}finally{u.f()}}};

function fixture(inherited = false) {
  const source = {_repeatStyleRules: original};
  const viewer = inherited ? Object.create(source) : source;
  viewer.epubDocument = {styleSheets: [
    {rules: ["a", "b"]}, {rules: ["c"]}, {ownerNode: {style: {0: "d", length: 1}}}
  ]};
  return viewer;
}

test("snapshot scoped rules before deletion and reinsertion, only for a recognized reader", () => {
  const viewer = fixture(), scope = () => {};
  const first = {}, second = {};
  const list = {0: first, 1: second, 2: first, length: 3};
  assert.equal(install({_repeatStyleRules() {}}, scope), undefined);
  assert.equal(scope.snapshot, undefined);
  assert.equal(scope.nodes, undefined);
  const finish = install(viewer, scope);
  const copy = scope.snapshot(list);
  list[0] = {};
  delete list[1];
  list.length = 1;
  assert.deepEqual(Object.keys(copy), ["0", "1", "2"]);
  assert.equal(copy[0], first);
  assert.equal(copy[1], second);
  assert.equal(copy[2], first);
  assert.deepEqual(scope.snapshot(list), [list[0]]);
  finish();
});

test("snapshot live NodeLists into independent arrays with or without the array iterator", () => {
  const scope = () => {};
  const finish = install(fixture(), scope);
  assert.equal(typeof scope.snapshot, "function");
  const nodes = scope.nodes;
  for (const iterable of [false, true]) {
    const list = {[Symbol.toStringTag]: "NodeList", length: 0};
    if (iterable) list[Symbol.iterator] = Array.prototype[Symbol.iterator];
    const empty = nodes(list);
    assert.deepEqual(empty, []);
    assert.notEqual(empty, nodes(list));

    const a = {}, b = {};
    Object.assign(list, {0: a, 1: b, 2: a, length: 3});
    const before = nodes(list), again = nodes(list);
    assert.ok(Array.isArray(before));
    assert.notEqual(before, again);
    again.splice(0, 2);
    list[0] = b;
    list.length = 1;
    assert.equal(before.length, 3);
    assert.equal(before[0], a);
    assert.equal(before[1], b);
    assert.equal(before[2], a);
    const after = nodes(list);
    assert.equal(after.length, 1);
    assert.equal(after[0], b);
    assert.equal(empty.length, 0);
  }
  finish();
});

test("respect custom iterators on NodeLists and other array-like collections", () => {
  const scope = () => {};
  const finish = install(fixture(), scope);
  const nodes = scope.nodes;
  for (const brand of ["NodeList", "HTMLCollection"]) {
    const a = {}, b = {};
    const list = {
      [Symbol.toStringTag]: brand, length: 1,
      get 0() { throw new Error("iterator must take precedence"); },
      *[Symbol.iterator]() { yield b; yield a; }
    };
    const result = nodes(list);
    assert.ok(Array.isArray(result));
    assert.equal(result.length, 2);
    assert.equal(result[0], b);
    assert.equal(result[1], a);
  }
  finish();
});

test("snapshot the list of sheets once and each live list of rules only at its turn", () => {
  function collect(fast) {
    const viewer = fixture();
    if (fast) assert.equal(typeof install(viewer), "function");
    const sheets = viewer.epubDocument.styleSheets, visited = [];
    viewer._repeatStyleRules(rule => {
      visited.push(rule);
      if (rule !== "a") return;
      sheets[0].rules.splice(1, 1, "added now");
      sheets[1].rules.unshift("added later");
      sheets.splice(1, 1, {rules: ["new sheet"]});
    });
    return visited;
  }
  assert.deepEqual(collect(false), ["a", "b", "added later", "c", "d"]);
  assert.deepEqual(collect(true), collect(false));
});

test("preserve order, duplicates and changes between passes even when ready", () => {
  const viewer = fixture();
  const rules = viewer.epubDocument.styleSheets[0].rules;
  const same = {};
  rules.splice(0, 2, same, same);
  install(viewer);
  viewer.isReady = true;
  const output = [];
  viewer._repeatStyleRules(rule => output.push(rule));
  assert.equal(output[0], same);
  assert.equal(output[1], same);
  rules.splice(0);
  viewer._repeatStyleRules(rule => output.push(rule));
  assert.deepEqual(output, [same, same, "c", "d", "c", "d"]);
  assert.equal(viewer._repeatStyleRules(null), undefined);
});

test("restore both inherited and own methods and leave a subsequent replacement intact", () => {
  for (const inherited of [false, true]) {
    const viewer = fixture(inherited);
    const restore = install(viewer);
    assert.notEqual(viewer._repeatStyleRules, original);
    restore();
    restore();
    assert.equal(viewer._repeatStyleRules, original);
    assert.equal(Object.hasOwn(viewer, "_repeatStyleRules"), !inherited);
    const finish = install(viewer);
    const replacement = () => {};
    viewer._repeatStyleRules = replacement;
    finish();
    assert.equal(viewer._repeatStyleRules, replacement);
  }
});

test("a read-only method or a sealed instance keeps the original traversal", () => {
  const local = fixture();
  Object.defineProperty(local, "_repeatStyleRules", {writable: false});
  const sealed = Object.seal(fixture(true));
  const inherited = fixture(true);
  Object.defineProperty(Object.getPrototypeOf(inherited), "_repeatStyleRules", {writable: false});
  for (const viewer of [local, sealed, inherited]) {
    assert.equal(install(viewer), undefined);
    assert.equal(viewer._repeatStyleRules, original);
    const output = [];
    viewer._repeatStyleRules(rule => output.push(rule));
    assert.deepEqual(output, ["a", "b", "c", "d"]);
  }
});

test("do not swallow or retry errors from stylesheets or callbacks", () => {
  const viewer = fixture();
  install(viewer);
  const error = new Error("test");
  const seen = [];
  assert.throws(() => viewer._repeatStyleRules(rule => {
    seen.push(rule);
    if (rule === "b") throw error;
  }), e => e === error);
  assert.deepEqual(seen, ["a", "b"]);
  Object.defineProperty(viewer.epubDocument.styleSheets[1], "rules", {get() { throw error; }});
  seen.length = 0;
  assert.throws(() => viewer._repeatStyleRules(rule => seen.push(rule)), e => e === error);
  assert.deepEqual(seen, ["a", "b"]);
});

test("leave unknown functions intact, including an extra callback or a different argument", () => {
  for (const variant of [null, Array.from, () => {}, ...[
    ["t(c)", "t(c),t(c)"], ["t(c)", "t(i)"], ["a.rules", "a.cssRules"],
    ["n++", "n+=2"], ["Array.from(e)", "Array.from(e).reverse()"]
  ].map(([from,to]) => Function("return " + String(original).replace(from, to))())]) {
    const viewer = {_repeatStyleRules: variant};
    assert.equal(install(viewer), undefined);
    assert.equal(viewer._repeatStyleRules, variant);
  }
});
