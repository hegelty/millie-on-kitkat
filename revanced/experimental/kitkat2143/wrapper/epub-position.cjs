// Run after the last hidden chapter has been revealed, before reporting the
// completed layout. No book data or position is persisted outside the reader.
module.exports = function position(viewer, finish) {
  let target = viewer.options && viewer.options.href;
  let timer, loaded = false;
  function stop() {
    if (timer) clearTimeout(timer);
    viewer.off("touchstart", cancel);
    if (viewer.kitkatRequestedLocation === requested) delete viewer.kitkatRequestedLocation;
  }
  function cancel() {
    target = null;
    if (loaded) stop();
  }
  viewer.on("touchstart", cancel);
  function requested(value) {
    if (loaded) cancel();
    else target = value;
  }
  viewer.kitkatRequestedLocation = requested;

  function trailingPage(item, width, doc, size) {
    // KitKat's column layout can count a trailing clear/empty block as a
    // second column. Inspect the complete range, including images. Never
    // collapse an empty chapter, a middle column or multiple missing pages.
    const {html, contents, body} = item.DOM;
    if (size < 2 * width || size % width || !contents || !body ||
        !html || !contents.firstChild || !html.offsetWidth ||
        typeof item.setWidth !== "function") return false;
    const boundary = size - width;
    if (body.scrollWidth <= boundary || body.scrollWidth > size) return false;
    const range = doc.createRange();
    const left = html.getBoundingClientRect().left;
    // A final text node in the last column proves it is not blank without
    // collecting every rectangle of a long text chapter.
    let last = contents.lastChild;
    while (last && last.lastChild) last = last.lastChild;
    if (last && last.nodeType === 3) {
      range.selectNodeContents(last);
      // Empty trailing whitespace returns (0,0,0,0). For a chapter to
      // the left of the screen, that zero is *not* a content coordinate.
      const box = range.getBoundingClientRect();
      if (box.width && box.height && box.right - left > boundary) return false;
    }
    range.selectNodeContents(contents);
    const boxes = range.getClientRects();
    let end = 0;
    for (let i = boxes.length - 1; i >= 0; --i) {
      const box = boxes[i];
      if (!box.width || !box.height) continue;
      if (box.right - left > boundary) return false;
      end = Math.max(end, box.right - left);
    }
    return end > boundary - width;
  }

  function complete(ok) {
    loaded = true;
    const {layout, spine, locations, epubDocument: doc} = viewer;
    if (!ok || !layout || !layout.isPageMode || layout.isFixed || layout.divisor !== 1 ||
        !layout.width || !spine || !locations || viewer.isSettingMode || !doc ||
        !viewer.DOM || !viewer.DOM.viewport || !doc.defaultView ||
        doc.defaultView.getComputedStyle(viewer.DOM.viewport).direction !== "ltr") return stop();
    const width = layout.width;
    const height = layout.height;
    const items = spine.items;
    if (!Array.isArray(items) || !items.every(item => item && item.DOM && item.load &&
        item.width > 0 && item.width % width === 0 && typeof item.setWidth === "function")) return stop();
    // The scroll handler measures again after fonts and images arrive.
    // Apply the same correction to those reads. Don't retain a fixed width.
    for (const item of items) {
      const measure = item._getTextWidth;
      if (typeof measure !== "function") continue;
      item._getTextWidth = function (next) {
        const raw = measure.apply(this, arguments);
        if (next !== layout || next.isFixed || !next.isPageMode || next.divisor !== 1 ||
            viewer.isSettingMode || next.width !== width || next.height !== height) return raw;
        const full = Math.ceil(raw / width) * width;
        if (full <= width) return raw;
        if (trailingPage(this, width, doc, full)) return full - width;
        return raw;
      };
    }

    function align() {
      const current = viewer.scrollLeft();
      // Read all widths before writing any, including stale saved sizes.
      const sizes = items.map(item => {
        const raw = item._getTextWidth ? item._getTextWidth(layout) : item.width;
        return Math.max(1, Math.ceil(raw / width)) * width;
      });
      if (!sizes.every(size => isFinite(size) && size > 0)) return;
      const changed = items.some((item, i) => sizes[i] !== item.width);
      let page = Math.round(current / width) + 1;
      if (changed) {
        // Keep the current chapter and the column within it if the user
        // has already navigated during loading.
        let before = 0, after = 0;
        for (let i = 0; i < items.length; i++) {
          const old = items[i].width;
          if (current >= before && current < before + old) {
            const offset = Math.min(Math.round((current - before) / width), sizes[i] / width - 1);
            page = after / width + offset + 1;
          }
          before += old;
          after += sizes[i];
          if (old !== sizes[i]) items[i].setWidth(sizes[i]);
        }
        if (finish.resizeRow) finish.resizeRow();
      }
      // The opening CFI was resolved before all fonts and preceding columns
      // were available. Only accept it inside the chapter it actually names.
      if (typeof target === "string" && viewer.epubCfi.isCfiStr(target)) {
        try {
          const parsed = viewer.epubCfi.parse(target);
          const item = items[parsed.chapterIndex];
          const resolved = viewer.getPage(target);
          if (item && resolved > 0 && (resolved - 1) * width >= item.DOM.html.offsetLeft &&
              resolved * width <= item.DOM.html.offsetLeft + item.width) page = resolved;
        } catch (_) { /* Keep the current column if the supplied range is invalid. */ }
      }
      if (!changed && (page - 1) * width === current) return;
      viewer.scrollTo((page - 1) * width);
      viewer.forceUpdate();
      locations._relocated();
    }
    align();
    // KitKat lacks FontFaceSet.ready. A late webfont can move a saved
    // character even after load. Bound retries and never rewind user input.
    if (!target || typeof window === "undefined") return stop();
    let tries = 0;
    let left = viewer.scrollLeft();
    function retry() {
      if (!target || viewer.isDestroy || viewer.isSettingMode || viewer.layout !== layout ||
          viewer.locations !== locations || viewer.spine !== spine || !layout.isPageMode ||
          layout.width !== width || layout.height !== height || viewer.scrollLeft() !== left) return stop();
      align();
      left = viewer.scrollLeft();
      if (++tries === 3) stop();
      else timer = setTimeout(retry, 1500 * tries);
    }
    timer = setTimeout(retry, 500);
  }
  return complete;
};
