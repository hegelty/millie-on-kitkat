// Inlined into the viewer by epub-es5.cjs, after validating the spine.
module.exports = function installStyleLoop(viewer, scope) {
  const method = "_repeatStyleRules";
  const original = viewer[method];
  if (typeof original !== "function") return;
  // Match the reader's two snapshots and the transpiled iterator, including
  // the sole callback. Leave other implementations and native code alone.
  const known = /^function\s*\(([\w$]+)\)\{for\(var ([\w$]+)=this\.epubDocument\.styleSheets,([\w$]+)=0,([\w$]+)=Array\.from\(\2\);\3<\4\.length;\3\+\+\)\{var ([\w$]+),([\w$]+)=\4\[\3\],([\w$]+)=\6\.rules,([\w$]+)=[\w$]+\(\7=\7\?Array\.from\(\6\.rules\):Array\.from\(\6\.ownerNode\.style\)\);try\{for\(\8\.s\(\);!\(\5=\8\.n\(\)\)\.done;\)\{var ([\w$]+)=\5\.value;[\w$]+\(\1\)&&\1\(\9\)\}\}catch\(([\w$]+)\)\{\8\.e\(\10\)\}finally\{\8\.f\(\)\}\}\}$/;
  try {
    if (!known.test(Function.prototype.toString.call(original))) return;
  } catch (_) { return; }

  // Both CSSOM collections are live. Capture the sheets once and the
  // current sheet's rules just before visiting it. The callbacks can add
  // or remove rules, including in sheets that haven't been visited yet.
  function snapshot(list) {
    const size = list.length;
    const copy = new Array(size);
    for (let i = 0; i < size; i++) copy[i] = list[i];
    return copy;
  }

  function visit(callback) {
    if (this !== viewer || typeof callback !== "function" || viewer.isDestroy) {
      return original.apply(this, arguments);
    }
    const sheets = snapshot(viewer.epubDocument.styleSheets);
    for (let i = 0; i < sheets.length; i++) {
      const sheet = sheets[i], list = sheet.rules;
      const rules = list ? snapshot(list) : Array.from(sheet.ownerNode.style);
      for (let j = 0; j < rules.length; j++) callback(rules[j]);
    }
  }

  const own = Object.prototype.hasOwnProperty.call(viewer, method);
  try {
    viewer[method] = visit;
    if (viewer[method] !== visit) return;
  } catch (_) {
    // A read-only implementation can still run the original traversal.
    return;
  }
  // This function belongs to a single layout pass. Its rule loop runs
  // before the normal style passes and can also mutate the live list.
  if (scope) {
    scope.snapshot = snapshot;
    scope.nodes = function (list) {
      if (list && Object.prototype.toString.call(list) === "[object NodeList]") {
        const iterator = typeof Symbol !== "undefined" && Symbol.iterator
          ? list[Symbol.iterator] : undefined;
        if ((iterator == null && list["@@iterator"] == null) ||
            (iterator != null && iterator === Array.prototype.values)) return snapshot(list);
      }
      return Array.from(list);
    };
  }
  return function restoreStyles() {
    if (viewer[method] !== visit) return;
    if (own) viewer[method] = original;
    else delete viewer[method];
  };
};
