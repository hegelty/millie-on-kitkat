// Inlined before core-js in the ES5 viewer. Keep this function ES5-compatible.
module.exports = function bookSerializer(stringify) {
  var frames;
  function encode(book, viewer) {
    var local;
    if (viewer && frames) {
      try { local = frames.get(viewer.epubDocument); }
      catch (_) { /* The frame may have been detached or replaced. */ }
    }
    // KitKat can emit isolated UTF-16 surrogates literally. Preserve the
    // well-formed JSON behavior of the polyfill without parsing every string.
    return (local || stringify)(book).replace(/[\uD800-\uDBFF][\uDC00-\uDFFF]|[\uD800-\uDFFF]/g, function (match) {
      return match.length === 2 ? match : "\\u" + match.charCodeAt(0).toString(16);
    });
  }

  // The inline library can already have wrapped JSON before the outer
  // bridge starts. Take the reader's own blank frame's function before its
  // polyfills and chapter scripts run. Never use a supplied frame URL.
  encode.prepare = function (viewer) {
    try {
      var frame = viewer.DOM.content, doc = viewer.epubDocument, win = viewer.epubWindow;
      if (viewer.options.iframeSrc || !frame || !win || !doc ||
          frame.hasAttribute("src") || frame.hasAttribute("srcdoc") ||
          frame.contentWindow !== win || frame.contentDocument !== doc ||
          win.document !== doc || doc.defaultView !== win || win.book !== viewer) return;
      var fn = win.JSON.stringify;
      if (typeof fn !== "function" || fn === stringify ||
          !/^function\s+stringify\s*\(\s*\)\s*\{\s*\[native code\]\s*\}$/.test(
            win.Function.prototype.toString.call(fn))) return;
      // WeakMap is only available after the outer polyfills have run.
      if (!frames) frames = new WeakMap();
      frames.set(doc, fn);
    } catch (_) {
      // An inaccessible or unfamiliar frame keeps the previous serializer.
    }
  };
  return encode;
};
