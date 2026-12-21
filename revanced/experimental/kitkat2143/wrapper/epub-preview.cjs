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
    if (relocating) return -1;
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
    const html = item.DOM.html, contents = item.DOM.contents;
    const start = html.offsetLeft, end = start + html.offsetWidth;
    if (!(start <= left && left + w <= end)) return false;
    if (page + delta < 1 || page + delta > loc.totalPage) return 0;
    const index = loc.index, target = left + delta * w;
    const across = target < start || target + w > end;
    const neighbour = across && viewer.spine.items[index + delta];
    function column(t) {
      if (!t || !t.load || !t.isVisible || !t.DOM || !t.DOM.contents) return false;
      const {html: box, body} = t.DOM;
      return box && box.parentNode === viewport && box.classList.contains("visible") &&
        body && body.style.display !== "none" && t.DOM.contents.parentNode === body &&
        box.offsetTop === 0 && box.offsetHeight === layout.height &&
        box.offsetWidth === t.width && t.width > 0 && t.width % w === 0;
    }
    // The measured row contains the reader's actual visible chapter boxes.
    // Missing, hidden or non-contiguous boxes leave the reverse frame usable.
    function adjacent() {
      if (measuredRow !== true || !column(item) || !column(neighbour) ||
          viewer.spine.items[index] !== item || item.DOM.html !== html ||
          html.offsetLeft !== start || start + html.offsetWidth !== end ||
          viewer.spine.items[index + delta] !== neighbour) return false;
      const other = neighbour.DOM.html;
      return delta === 1 ? end === target && other.offsetLeft === target :
        start === left && other.offsetLeft + other.offsetWidth === left;
    }
    if (across && !adjacent()) return 0;
    const roots = across ? [contents, neighbour.DOM.contents] : [contents];
    for (const root of roots) {
      const nodes = root.querySelectorAll(
        'a[href],img,svg,video,audio,object,iframe,canvas,button,input,select,textarea,' +
        '[contenteditable],[onclick],[role],mark,.epub-ignore');
      if (nodes.length > 128) return false;
      for (let i = 0; i < nodes.length; i++) {
        const node = nodes[i], rect = node.getBoundingClientRect();
        if (rect.right <= Math.min(0, delta * w) || rect.left >= Math.max(w, (1 + delta) * w)) continue;
        // A fully loaded image can be painted, but never predict a tap on it.
        if (!across || node.nodeName !== "IMG" || !node.complete || !node.naturalWidth ||
            node.hasAttribute("usemap") || node.hasAttribute("ismap") ||
            node.hasAttribute("onclick") || node.hasAttribute("role")) return false;
      }
    }
    const style = viewport.style, x = viewport.getBoundingClientRect().left;
    const shift = -delta * w + "px";
    const observer = new Observer(cancel);
    // A neighbouring illustration can take more than 350 ms to paint.
    // Input, navigation and mutation still cancel the offset immediately.
    const timeout = setTimeout(cancel, across ? 650 : 350);
    restore = () => {
      restore = pending = null;
      clearTimeout(timeout);
      observer.disconnect();
      if (style.left === shift) style.removeProperty("left");
      if (style.position === "relative") style.removeProperty("position");
    };
    try {
      for (const root of roots) {
        observer.observe(root, {childList: true, subtree: true, characterData: true, attributes: true});
      }
      style.setProperty("position", "relative", "important");
      style.setProperty("left", shift, "important");
      if (x - viewport.getBoundingClientRect().left !== delta * w) {
        cancel();
        return false;
      }
      pending = () => active() && viewer.scrollLeft() === left && loc.currentPage === page &&
        loc.index === index && (!across || (adjacent() && item.DOM.contents === contents &&
          neighbour.DOM.contents === roots[1])) && page;
      // At every chapter edge wait for the native page command, including
      // reversals. The buffer may only save the subsequent WebView paint.
      return across ? 2 : true;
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
