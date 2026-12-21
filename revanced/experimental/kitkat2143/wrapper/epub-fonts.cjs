// KitKat first discovers some local typefaces when the buffered chapters
// become visible. Ask the same document's text engine to measure a constant
// sample while the remaining chapters are loading. Do not insert DOM text.
module.exports = function warmFonts(viewer, doc, opening) {
  if (!viewer.url || viewer.options.fontFamily || !doc || !doc.body) return;
  try {
    const sheets = doc.styleSheets;
    if (!sheets) return;
    const base = doc.createElement("a");
    const link = doc.createElement("a");
    base.href = viewer.url.baseURL;
    if (!/^https?:$/.test(base.protocol) || !/^(localhost|127\.0\.0\.1)$/.test(base.hostname)) return;

    const faces = new Map(), used = new Set();
    function key(name) {
      return name.trim().replace(/^["']|["']$/g, "").toLowerCase();
    }
    // This synchronous scan never edits the live CSSOM collections.
    // Read each length once and discard it before the next scan.
    for (let i = 0, count = sheets.length; i < count; i++) {
      const rules = sheets[i].rules;
      if (!rules) continue;
      for (let j = 0, size = rules.length; j < size; j++) {
        const rule = rules[j], style = rule.style;
        const family = style && style.fontFamily;
        if (!family) continue;
        if (rule.type === 1 && rule.selectorText) {
          used.add(key(family.split(",")[0]));
        } else if (rule.type === 5) {
          const name = key(family);
          // Skip ambiguous faces, alternate sources and external servers.
          const src = /^url\(["']?([^"'()]+)["']?\)(?:\s+format\([^()]+\))?$/i.exec(style.src);
          if (src) link.href = src[1];
          const local = src && link.protocol === base.protocol && link.host === base.host;
          faces.set(name, local && !faces.has(name) && family.indexOf(",") < 0 ? family : null);
        }
      }
    }
    const selected = [];
    faces.forEach((family, name) => { if (family && used.has(name)) selected.push(family); });
    if (!selected.length || selected.length > 8) return;
    const canvas = doc.createElement("canvas");
    canvas.width = canvas.height = 1;
    const context = canvas.getContext("2d");
    if (!context) return;
    // The measured row already has the book's scoped styles. Give the
    // font inherited by its opening container the first request, then let
    // the existing width probes discover all other local faces together.
    let primary;
    const contents = opening && opening.DOM && opening.DOM.contents;
    if (selected.length > 2 && contents && viewer.epubDocument === doc &&
        viewer.layout && viewer.layout.width > 0 && opening.width >= 16 * viewer.layout.width &&
        viewer.spine && viewer.spine.items && viewer.spine.items.length >= 18 &&
        typeof setTimeout === "function" && doc.defaultView) {
      try {
        const style = doc.defaultView.getComputedStyle(contents);
        const name = key(style.fontFamily.split(",")[0]);
        primary = faces.get(name);
        if (!used.has(name)) primary = null;
      } catch (_) { /* Unavailable style. Warm the whole set. */ }
    }
    for (const family of selected) {
      if (primary && family !== primary) continue;
      context.font = "16px " + family;
      context.measureText("가A");
    }
    // Chromium on API 19 has no FontFaceSet.ready. Request a small
    // mixed-script run while XML is in flight, then revisit unresolved
    // families only. Never hold up the first display or final pagination.
    if (viewer.epubDocument !== doc || typeof setTimeout !== "function") return;
    const deadline = Date.now() + 16000;
    function ready(family) {
      const font = "18px " + family;
      context.font = font + ", monospace";
      const a = context.measureText("가A1234구글.-신문").width;
      context.font = font + ", serif";
      const b = context.measureText("가A1234구글.-신문").width;
      return !(a >= 0 && b >= 0) || a === b;
    }
    let probes = 0;
    function revisit() {
      if (viewer.isDestroy || viewer.isLoad || viewer.epubDocument !== doc ||
          viewer.isSettingMode || viewer.options.fontFamily || Date.now() >= deadline) return;
      try {
        for (let i = selected.length - 1; i >= 0; --i) {
          if (ready(selected[i])) selected.splice(i, 1);
        }
        if (selected.length && ++probes < 12) setTimeout(revisit, 420);
      } catch (_) {
        // A detached canvas cannot delay the normal reader.
      }
    }
    // Give the inherited face a head start. Only the full saved row can
    // ask whether the opening face still has different fallback widths.
    setTimeout(revisit, primary ? 1240 : 20);
    if (!primary) return;
    return function pending() {
      if (viewer.isLoad || viewer.options.fontFamily || selected.indexOf(primary) < 0 ||
          viewer.epubDocument !== doc || Date.now() >= deadline) return false;
      try { return !ready(primary); } catch (_) { return false; }
    };
  } catch (_) {
    // Inaccessible CSSOM, a missing canvas, or an unsupported font descriptor.
    // The normal reader still discovers the fonts during layout.
  }
};
