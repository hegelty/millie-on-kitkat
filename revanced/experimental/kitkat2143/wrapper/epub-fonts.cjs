// KitKat first discovers some local typefaces when the buffered chapters
// become visible. Ask the same document's text engine to measure a constant
// sample while the remaining chapters are loading. Do not insert DOM text.
module.exports = function warmFonts(viewer, doc) {
  if (!viewer.url || viewer.options.fontFamily || !doc || !doc.body || !doc.styleSheets) return;
  try {
    const base = doc.createElement("a");
    const link = doc.createElement("a");
    base.href = viewer.url.baseURL;
    if (!/^https?:$/.test(base.protocol) || !/^(localhost|127\.0\.0\.1)$/.test(base.hostname)) return;

    const faces = new Map(), used = new Set();
    function key(name) {
      return name.trim().replace(/^["']|["']$/g, "").toLowerCase();
    }
    for (let i = 0; i < doc.styleSheets.length; i++) {
      const rules = doc.styleSheets[i].rules;
      if (!rules) continue;
      for (let j = 0; j < rules.length; j++) {
        const rule = rules[j], style = rule.style;
        if (!style || !style.fontFamily) continue;
        const family = style.fontFamily;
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
    for (const family of selected) {
      context.font = "16px " + family;
      context.measureText("가A");
    }
  } catch (_) {
    // Inaccessible CSSOM, a missing canvas, or an unsupported font descriptor.
    // The normal reader still discovers the fonts during layout.
  }
};
