// Build-time only. The caller checks the original 2.14.3 viewer's SHA-256.
module.exports = function adaptBridge(source) {
  function replaceExact(from, to, count) {
    if (source.split(from).length !== count + 1) {
      throw new Error("Unexpected EPUB bridge expression: " + from);
    }
    source = source.replaceAll(from, to);
  }

  // These payloads contain plain data. Avoid core-js's second pass through
  // the JSON string. Leave selection, annotation and storage handlers alone.
  function encode(expression, count) {
    replaceExact("JSON.stringify(" + expression + ")", "kitkatBridgeJSON(" + expression + ",this.viewer)", count);
  }
  encode("{toc:this.getToc(),metadata:this.viewer.package.metadata}", 5);
  encode("this._getLocations()", 4);
  const point = "{contentWidth:this.viewer.layout.width,contentHeight:this.viewer.layout.height,touchX:t.clientX,touchY:t.clientY}";
  for (const method of ["didTouchContentView", "didTouchStartContentView", "didTouchEndContentView"]) {
    const end = ");window.native." + method + "(";
    replaceExact("JSON.stringify(" + point + end, "kitkatBridgeJSON(" + point + ",this.viewer" + end, 1);
  }

  // Do not make the single-core WebView prepare and log the URL, CFI or
  // location objects on every book open, progress notification or turn.
  replaceExact("console.log(t),console.log(r.cfi);", "", 1);
  replaceExact('console.log("_getLocations : "+this.viewer.locations.cfi),', "", 1);
  replaceExact("console.log(this.viewer.locations),", "", 3);
  return source;
};

// Serialized into the ES5 bootstrap. The marker is local to the generated
// script and never selected by a downloaded reader's feature list alone.
module.exports.prepared = function prepared(bundled) {
  return !!(bundled && typeof Map === "function" && Map.prototype.get &&
    typeof Set === "function" && Set.prototype.has &&
    typeof Symbol === "function" && Symbol.iterator &&
    typeof Promise === "function" && Promise.allSettled && Promise.prototype.finally &&
    Object.assign && Object.getOwnPropertySymbols && Number.isInteger &&
    Array.from && Array.prototype.includes && Array.prototype.find &&
    String.prototype.startsWith && String.prototype.endsWith && String.prototype.includes);
};
