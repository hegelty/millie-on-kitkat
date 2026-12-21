// A software WebView can paint the adjacent column into a private bitmap.
// Never scroll for that paint. The reader's scroll event commits a location.
module.exports = function installPreview(viewer, active, measuredRow) {
  // A downloaded reader must have completed the saved-spine scheduler
  // with the measured LTR row intact. Keep unknown inline readers untouched.
  if (!(typeof kkBundled2143 !== "undefined" && kkBundled2143) && measuredRow !== true) return;
  const doc = viewer.epubDocument, win = viewer.epubWindow;
  const viewport = viewer.DOM && viewer.DOM.viewport;
  if (!viewport || !win || !doc || viewer.kitkatPreview) return;
  const layout = viewer.layout;
  // Read live selection and computed style objects in the owning frame.
  // A call from WebView.evaluateJavascript need not have a frame context.
  let selection, computed, Observer;
  try {
    if (win.innerWidth !== layout.width) return;
    selection = win.getSelection();
    computed = win.getComputedStyle(viewport);
    Observer = win.MutationObserver;
  } catch (_) { return; }
  if (!selection || !computed || !Observer) return;
  let restore, pending, relocating = false;
  function cancel() {
    if (restore) restore();
  }
  function finish() {
    const check = pending;
    cancel();
    return check && check() || 0;
  }
  function begin(delta) {
    cancel();
    // The scroll listener measures both CFIs after its debounce. Preserve
    // the real viewport until the reader has finished measuring it.
    if (relocating) return 0;
    try { return shiftColumn(delta); }
    catch (_) { cancel(); return false; }
  }
  function shiftColumn(delta) {
    if ((delta !== 1 && delta !== -1) || !active() || !viewer.isLoad ||
        viewer.isSettingMode || !layout.isPageMovable || layout.divisor !== 1 ||
        !layout.isPageMode || layout.isFixed || viewer.isDestroy ||
        (viewer.animations && viewer.animations.turnEffect === "slide") ||
        viewer.DOM.viewport !== viewport || viewport.style.left ||
        viewport.style.position || viewport.style.webkitTransform ||
        !selection.isCollapsed || computed.direction !== "ltr") return false;
    const w = layout.width, left = viewer.scrollLeft(), page = left / w + 1;
    const loc = viewer.locations, item = viewer.spine.items[loc.index];
    if (!item || !item.load || !item.DOM || !item.DOM.contents ||
        page % 1 !== 0 || loc.currentPage !== page || loc.freezeCfi ||
        !(page >= 1 && page <= loc.totalPage)) return false;
    // A chapter boundary is temporary. Leave navigation to the reader
    // and retain the verified opposite neighbour for a reversal.
    const html = item.DOM.html, contents = item.DOM.contents;
    const start = html.offsetLeft, end = start + html.offsetWidth;
    if (!(start <= left && left + w <= end)) return false;
    if (page + delta < 1 || page + delta > loc.totalPage ||
        left + delta * w < start || left + (delta + 1) * w > end) return 0;

    // Do not anticipate a tap on a link, figure, control or annotation.
    const nodes = contents.querySelectorAll(
      'a[href],img,svg,video,audio,object,iframe,canvas,button,input,select,textarea,' +
      '[contenteditable],[onclick],[role],mark,.epub-ignore');
    if (nodes.length > 128) return false;
    for (let i = 0; i < nodes.length; i++) {
      const rect = nodes[i].getBoundingClientRect();
      if (rect.right > Math.min(0, delta * w) && rect.left < Math.max(w, (1 + delta) * w)) return false;
    }
    const style = viewport.style, x = viewport.getBoundingClientRect().left;
    const shift = -delta * w + "px";
    const observer = new Observer(cancel);
    const timeout = setTimeout(cancel, 350);
    restore = () => {
      restore = pending = null;
      clearTimeout(timeout);
      observer.disconnect();
      if (style.left === shift) style.removeProperty("left");
      if (style.position === "relative") style.removeProperty("position");
    };
    try {
      observer.observe(contents, {childList: true, subtree: true, characterData: true, attributes: true});
      style.setProperty("position", "relative", "important");
      style.setProperty("left", shift, "important");
      if (x - viewport.getBoundingClientRect().left !== delta * w) {
        cancel();
        return false;
      }
      pending = () => active() && viewer.scrollLeft() === left && loc.currentPage === page && page;
      return true;
    } catch (_) {
      cancel();
      return false;
    }
  }
  viewer.kitkatPreview = {begin, finish, cancel, busy: () => !!restore};
  viewer.on("relocate", () => { relocating = true; cancel(); });
  viewer.on("relocated", () => { relocating = false; });
  for (const event of ["touchstart", "resize", "destroy"]) viewer.on(event, cancel);
};
