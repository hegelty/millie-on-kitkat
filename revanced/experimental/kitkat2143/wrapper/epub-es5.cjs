// Transpile the supplied viewer without executing it or loading project Babel plugins.
const fs = require("node:fs");
const babel = require("@babel/core");
const acorn = require("acorn");
const crypto = require("node:crypto");
const bindPagination = require("./epub-progress.cjs");
const bookSerializer = require("./epub-book-json.cjs");
const scheduleChapters = require("./epub-chapters.cjs");
const savedSpine = require("./epub-saved.cjs");
const waitForImage = require("./epub-images.cjs");
const adaptBridge = require("./epub-bridge.cjs");
const source = fs.readFileSync(0);
if (crypto.createHash("sha256").update(source).digest("hex") !==
    "d8aead1bdb498c0f6b4b0112f734e0de8dcd35fbf6e608029d64cbc008997506") {
  throw new Error("Unexpected 2.14.3 e-ink viewer");
}
// The reader fires "load" from finally even when it could not load the
// container. Do not signal a successful load with a fabricated position.
const original = source.toString("utf8");
const start = "onLoad:function(){";
if (original.split(start).length !== 2) throw new Error("Unexpected load handler");
const loadListener = 'this.viewer.on("load",function(){t.onLoad()})';
const progressListener = 'this.viewer.on("progress",function(){t.onProgress()}),';
const progressMethod = 'onProgress:function(){';
const sendProgress = 'window.native.didLoadToLocation(t,e)';
for (const listener of [loadListener, progressListener, progressMethod, sendProgress]) {
  if (original.split(listener).length !== 2) throw new Error("Unexpected viewer listener");
}
const pagination = `(${bindPagination.toString()})(this, (${scheduleChapters.toString()})(this.viewer, ${savedSpine.toString()}, ${waitForImage.toString()}))`;
const guarded = adaptBridge(original)
  .replace(loadListener, () => pagination)
  .replace(progressListener, "")
  .replace(progressMethod, 'onProgress:function(shouldReport){')
  .replace(sendProgress, `(!shouldReport||shouldReport(t,e))&&${sendProgress}`)
  .replace(start, start + `
  if (!this.viewer || !this.viewer.package || !this.viewer.locations) {
    document.title = "kitkat-epub-load-failed";
    return;
  }
  document.title = "kitkat-epub-load-ready";
`);
const {code} = babel.transformSync(guarded, {
  sourceType: "script", babelrc: false, configFile: false, compact: true, comments: false,
  presets: [[require("@babel/preset-env"), {targets: {chrome: "30"}, modules: false}]]
});
// Include stable ES and web-platform fixes for the KitKat (Chrome 30)
// engine. The reader also loads an inline library, so do not infer the
// required APIs from the outer script alone.
const modules = require("core-js-compat")({
  targets: "chrome 30", filter: /^(es|web)\./
}).list;
const compat = require("esbuild").buildSync({
  stdin: {
    contents: modules.map(name => "require(" +
      JSON.stringify(require.resolve("core-js/modules/" + name)) + ");").join("\n"),
    resolveDir: __dirname
  },
  target: "es5", platform: "browser", bundle: true, minify: true, write: false
}).outputFiles[0].text;
const polyfills = ["fast-text-encoding", "whatwg-fetch"]
  .map(name => fs.readFileSync(require.resolve(name), "utf8"));
// Capture WebView's serializer before installing polyfills. Leave the global
// JSON API and all other calls (including annotations) unchanged.
const result = [
  "(function(kitkatBridgeJSON){",
  compat, ...polyfills, code,
  "}).call(this, (" + bookSerializer.toString() + ")(JSON.stringify));"
].join("\n;\n");
acorn.parse(result, {ecmaVersion: 5});
process.stdout.write(result);
