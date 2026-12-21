// Transpile the supplied viewer without executing it or loading project Babel plugins.
const fs = require("node:fs");
const babel = require("@babel/core");
const acorn = require("acorn");
const crypto = require("node:crypto");
const accelerateTurns = require("./epub-turn.cjs");
const installPreview = require("./epub-preview.cjs");
const position = require("./epub-position.cjs");
const bindPagination = require("./epub-progress.cjs");
const bookSerializer = require("./epub-book-json.cjs");
const scheduleChapters = require("./epub-chapters.cjs");
const savedSpine = require("./epub-saved.cjs");
const waitForImage = require("./epub-images.cjs");
const warmFonts = require("./epub-fonts.cjs");
const installStyleLoop = require("./epub-styles.cjs");
const adaptBridge = require("./epub-bridge.cjs");
const source = fs.readFileSync(0);
if (crypto.createHash("sha256").update(source).digest("hex") !==
    "d8aead1bdb498c0f6b4b0112f734e0de8dcd35fbf6e608029d64cbc008997506") {
  throw new Error("Unexpected 2.14.3 e-ink viewer");
}
// The hash-pinned Webpack entry also boots @babel/polyfill (core-js 2)
// and a separate Promise shim. Install just one set of ES fixes below.
// Keep the original regenerator runtime, DOM and idle callback shims, and
// both style loaders with their dependencies. Do not touch the inline book.
function readerBundle(bundle) {
  const table = bundle.indexOf("var t={") + "var t=".length;
  const end = bundle.indexOf("},e={};function n(r)", table) + 1;
  const boot = bundle.indexOf("n(4572);", end);
  const entry = bundle.indexOf('})(),(()=>{"use strict";n.d(r,{default:()=>p})', boot);
  if (table < 6 || end <= table || boot < end || entry <= boot ||
      !bundle.slice(boot, entry).endsWith("e.default._babelPolyfill=!0") ||
      bundle.split("n(3480),n(9683),n(4188)").length !== 2) {
    throw new Error("Unexpected Webpack initialization");
  }
  const text = bundle.slice(table, end);
  const modules = acorn.parseExpressionAt(text, 0, {ecmaVersion: 2022}).properties;
  const keep = new Set([1517, 3480, 4188, 5757, 7452, 5072, 503, 6264, 6314]);
  const selected = modules.filter(m => keep.has(m.key.value));
  if (selected.length !== keep.size) throw new Error("Missing reader module");
  return bundle.slice(0, table) + "{" + selected.map(m => text.slice(m.start, m.end)).join(",") +
    "}" + bundle.slice(end, boot) + "n(7452)" +
    bundle.slice(entry).replace("n(3480),n(9683),n(4188)", "n(3480),n(4188)");
}
const original = readerBundle(source.toString("utf8"));
// The reader fires "load" from finally even when it could not load the
// container. Do not signal a successful load with a fabricated position.
const current = "cfi:this.viewer.locations.cfi,href:this.viewer.locations.href";
if (original.split(current).length !== 2) throw new Error("Unexpected location payload");
const request = 'console.log("setLocation : "+t),';
if (original.split(request).length !== 2) throw new Error("Unexpected location handler");
const start = "onLoad:function(){";
if (original.split(start).length !== 2) throw new Error("Unexpected load handler");
const loadListener = 'this.viewer.on("load",function(){t.onLoad()})';
const progressListener = 'this.viewer.on("progress",function(){t.onProgress()}),';
const progressMethod = 'onProgress:function(){';
const sendProgress = 'window.native.didLoadToLocation(t,e)';
for (const listener of [loadListener, progressListener, progressMethod, sendProgress]) {
  if (original.split(listener).length !== 2) throw new Error("Unexpected viewer listener");
}
const pagination = `(${bindPagination.toString()})(this, (${scheduleChapters.toString()})(this.viewer, ${savedSpine.toString()}, ${waitForImage.toString()}, ${warmFonts.toString()}, kitkatBridgeJSON.prepare, ${installStyleLoop.toString()}), (v, f) => (${position.toString()})(v, f, ${accelerateTurns.toString()}, typeof kkBundled2143 !== "undefined" && kkBundled2143 && ${installPreview.toString()}))`;
const guarded = adaptBridge(original)
  .replace(current, "cfi:(this.viewer.kitkatOpeningCfi&&this.viewer.kitkatOpeningCfi())||this.viewer.locations.cfi,href:this.viewer.locations.href")
  .replace(request, '(this.viewer.kitkatRequestedLocation&&this.viewer.kitkatRequestedLocation(t)),')
  .replace(loadListener, () => pagination)
  .replace(progressListener, "")
  .replace(progressMethod, 'onProgress:function(shouldReport){')
  .replace(sendProgress, `(!shouldReport||shouldReport(t,e))&&${sendProgress}`)
  .replace(start, start + `
  if (!this.viewer || !this.viewer.package || !this.viewer.locations) {
    document.title = "kitkat-epub-load-failed";
    return;
  }
`);
const {code} = babel.transformSync(guarded, {
  sourceType: "script", babelrc: false, configFile: false, compact: true, comments: false,
  presets: [[require("@babel/preset-env"), {targets: {chrome: "30"}, modules: false}]]
});
// The inline ePub library already has its own core-js imports, including
// URL, RegExp, and iterator support. Keep the families used by the bridge,
// the chapter scheduler and the fetch/text shims on KitKat. Include the
// string and array operations shared with the bundled and updated readers.
const features = [
  /^es\.(object|map|weak-map|weak-set|number|reflect|promise|set|symbol)(\.|$)/,
  /^es\.array\.(flat|find|of|includes|from|iterator)/,
  /^es\.string\.(pad-|trim|code-point-at|from-code-point|repeat|starts-with|ends-with|includes|replace-all|iterator)/,
  /^web\.(dom-collections|queue-microtask)/
];
const modules = require("core-js-compat")({
  targets: "chrome 30", filter: /^(es|web)\./
}).list.filter(name => features.some(feature => feature.test(name)));
// The pinned viewer already installs core-js before the bridge. Reuse
// those operations only when the marker and the actual APIs agree.
// Keep a single module graph so the general path shares its dependencies.
const supplement = ["es.weak-map", "es.weak-set", "es.number.is-finite", "es.object.entries"];
const include = names => names.map(name => "require(" +
  JSON.stringify(require.resolve("core-js/modules/" + name)) + ");").join("\n");
const compat = require("esbuild").buildSync({
  stdin: {
    contents: `if ((${adaptBridge.prepared.toString()})(typeof kkBundled2143 !== "undefined" && kkBundled2143)) {
      ${include(supplement)}
    } else {
      ${include(modules)}
    }`,
    resolveDir: __dirname
  },
  target: "es5", platform: "browser", bundle: true, minify: true, write: false
}).outputFiles[0].text;
const polyfills = ["fast-text-encoding", "whatwg-fetch"]
  .map(name => fs.readFileSync(require.resolve(name), "utf8"));
// Capture the fallback before installing our polyfills. Leave the global
// JSON API and all other calls (including annotations) unchanged.
const result = [
  "(function(kitkatBridgeJSON){",
  compat, ...polyfills, code,
  "}).call(this, (" + bookSerializer.toString() + ")(JSON.stringify));"
].join("\n;\n");
acorn.parse(result, {ecmaVersion: 5});
process.stdout.write(result);
