// Follow the opening character through the provisional layout and recheck
// it when all chapters are visible. Nothing is persisted outside the reader.
module.exports = function position(viewer, finish, accelerateTurns, installPreview) {
  let target = viewer.options && viewer.options.href;
  let timer, loaded = false, openingLeft;
  let undoCheck, anchor;
  let pendingSearch;
  // During pagination a provisional column can start at an earlier character.
  // Keep the requested character only for that exact chapter and column.
  function openingCfi() {
    const l = viewer.locations;
    if (anchor && l && l.index === anchor.index && l.currentPage === anchor.page &&
        !viewer.isSettingMode && viewer.layout === anchor.layout && viewer.layout.width === anchor.width &&
        viewer.scrollLeft() === (anchor.page - 1) * anchor.width) return target;
  }
  viewer.kitkatOpeningCfi = openingCfi;
  function stop() {
    if (timer) clearTimeout(timer);
    viewer.off("touchstart", cancel);
    viewer.off("started", started);
    if (undoCheck) undoCheck();
    if (viewer.kitkatOpeningCfi === openingCfi) delete viewer.kitkatOpeningCfi;
    if (viewer.kitkatRequestedLocation === requested) delete viewer.kitkatRequestedLocation;
  }
  function cancel() {
    target = anchor = null;
    if (loaded) stop();
  }
  viewer.on("touchstart", cancel);
  function requested(value) {
    if (loaded) cancel();
    else { anchor = null; target = value; }
  }
  viewer.kitkatRequestedLocation = requested;

  function resolve(items, width) {
    anchor = null;
    if (typeof target !== "string" || !viewer.epubCfi || !viewer.epubCfi.isCfiStr(target)) return;
    try {
      const index = viewer.epubCfi.parse(target).chapterIndex;
      const item = items[index];
      if (!item || !item.load || !item.DOM.html.offsetWidth) return;
      const page = viewer.getPage(target);
      const start = item.DOM.html.offsetLeft;
      if (page > 0 && (page - 1) * width >= start && page * width <= start + item.width) {
        anchor = {index, page, width, layout: viewer.layout};
        return page;
      }
    } catch (_) { /* An invalid or not yet rendered range is not a page. */ }
  }

  function searchContext(layout, spine, doc) {
    const width = layout.width, height = layout.height;
    const {locations, epubCfi} = viewer;
    return () => !viewer.isDestroy && !viewer.isSettingMode && viewer.layout === layout &&
      viewer.epubDocument === doc && viewer.epubCfi === epubCfi && viewer.locations === locations &&
      viewer.spine === spine && layout.isPageMode && !layout.isFixed &&
      layout.divisor === 1 && layout.width === width && layout.height === height;
  }

  // A measured row has a verified direction before display() resolves its
  // first CFI. Share nodes from that lookup onwards without reading styles
  // again while the opening chapter is being appended.
  function prepareSearch() {
    const {layout, spine, epubDocument: doc} = viewer;
    if (target && !loaded && viewer.isSaved && accelerateTurns && !pendingSearch &&
        layout && spine && doc && doc.defaultView && viewer.locations && viewer.epubCfi &&
        Array.isArray(spine.items) && spine.items.every(item => item && item.DOM)) {
      const {locations, epubCfi} = viewer;
      const current = searchContext(layout, spine, doc);
      if (!current()) return;
      // The observer owns nodes, not dimensions. Once the completed layout
      // has been validated, retarget its guard without stacking wrappers.
      pendingSearch = () => viewer.epubDocument === doc && viewer.spine === spine &&
        viewer.locations === locations && viewer.epubCfi === epubCfi;
      accelerateTurns(viewer, doc, () => loaded ? !!acceptedSearch && acceptedSearch() :
        current() && viewer.isSaved);
    }
  }
  if (typeof finish === "function") finish.beforeOpening = prepareSearch;

  // The first render can use fallback glyphs with the previous install's
  // column counts. Track the saved character while other chapters load.
  function started() {
    const {layout, spine, epubDocument: doc} = viewer;
    if (!target || loaded || !viewer.isSaved || !layout || !layout.isPageMode || layout.isFixed ||
        layout.divisor !== 1 || !layout.width || !spine || !doc || !doc.defaultView ||
        doc.defaultView.getComputedStyle(viewer.DOM.viewport).direction !== "ltr") return;
    const width = layout.width, height = layout.height;
    prepareSearch();
    let attempts = 0;
    let previous;
    function follow() {
      if (!target || loaded || viewer.isSettingMode || viewer.isDestroy || viewer.spine !== spine ||
          viewer.layout !== layout || layout.width !== width || layout.height !== height ||
          !layout.isPageMode || layout.divisor !== 1) return;
      if (previous !== undefined && viewer.scrollLeft() !== previous) return cancel();
      const page = resolve(spine.items, width);
      if (page && (page - 1) * width !== viewer.scrollLeft()) viewer.scrollTo((page - 1) * width);
      previous = viewer.scrollLeft();
      if (++attempts < 6) timer = setTimeout(follow, 500 * attempts);
    }
    timer = setTimeout(follow, 250);
  }
  viewer.on("started", started);

  function trailingPage(item, width, doc, size) {
    // KitKat's column layout can count a trailing clear/empty block as a
    // second column. Inspect the complete range, including images. Never
    // collapse an empty chapter, a middle column or multiple missing pages.
    const {html, contents, body} = item.DOM;
    if (size < 2 * width || size % width || !contents || !body ||
        !html || !contents.firstChild || !html.offsetWidth ||
        typeof item.setWidth !== "function") return false;
    const boundary = size - width;
    const extent = body.scrollWidth;
    if (extent <= boundary || extent > size) return false;
    const range = doc.createRange();
    const left = html.getBoundingClientRect().left;
    // Trailing whitespace and empty blocks are common. Look behind them
    // before asking WebKit to materialize every rectangle in the chapter.
    let last = contents.lastChild;
    for (let steps = 0; last && steps < 24; steps++) {
      if (last.lastChild) {
        last = last.lastChild;
        continue;
      }
      if (last.nodeType === 3 && /\S/.test(last.nodeValue)) {
        range.selectNodeContents(last);
        const box = range.getBoundingClientRect();
        if (box.width && box.height && box.right - left > boundary) return false;
        if (box.width && box.height) break;
      }
      while (last && last !== contents && !last.previousSibling) last = last.parentNode;
      if (!last || last === contents) break;
      last = last.previousSibling;
    }
    range.selectNodeContents(contents);
    const boxes = range.getClientRects();
    // First look for content in the last two columns. Once the penultimate
    // one is occupied, only a box past its right edge can change the result.
    let limit = boundary - width;
    for (let i = boxes.length - 1; i >= 0; --i) {
      const box = boxes[i];
      const right = box.right - left;
      if (right <= limit || !box.width || !box.height) continue;
      if (!(right <= boundary)) return false;
      limit = boundary;
    }
    return limit === boundary;
  }

  let acceptedSearch;
  function complete(ok) {
    loaded = true;
    if (finish && finish.beforeOpening === prepareSearch) delete finish.beforeOpening;
    if (timer) clearTimeout(timer);
    viewer.off("started", started);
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
    const active = searchContext(layout, spine, doc);
    if (pendingSearch && pendingSearch()) acceptedSearch = active;
    if (accelerateTurns && !acceptedSearch) accelerateTurns(viewer, doc, active);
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
      page = resolve(items, width) || page;
      if (!changed && (page - 1) * width === current) return;
      viewer.scrollTo((page - 1) * width);
      viewer.forceUpdate();
      locations._relocated();
    }
    align();
    if (installPreview) installPreview(viewer, active, finish && finish.measuredRow);
    // KitKat lacks FontFaceSet.ready. A late webfont can move a saved
    // character even after load. Bound retries and never rewind user input.
    if (!target || typeof window === "undefined") return stop();
    let tries = 0;
    openingLeft = viewer.scrollLeft();
    // check() can shift the scroll offset itself when a font changes.
    // Treat only motion inside that call as automatic. An unrelated move
    // (including a hardware key) still terminates the opening correction.
    const check = viewer.check;
    if (typeof check === "function") {
      const own = Object.prototype.hasOwnProperty.call(viewer, "check");
      function measure() {
        const automatic = active() && viewer.scrollLeft() === openingLeft;
        const result = check.apply(this, arguments);
        if (automatic && active()) openingLeft = viewer.scrollLeft();
        return result;
      }
      viewer.check = measure;
      undoCheck = () => {
        if (viewer.check !== measure) return;
        if (own) viewer.check = check;
        else delete viewer.check;
      };
    }
    function retry() {
      if (!target || !active() || viewer.scrollLeft() !== openingLeft) return stop();
      // Don't measure a temporary paint offset as a change to book geometry.
      // The paint has its own bounded timeout. Preserve all three checks.
      if (installPreview && viewer.kitkatPreview && viewer.kitkatPreview.busy()) {
        timer = setTimeout(retry, 100);
        return;
      }
      align();
      openingLeft = viewer.scrollLeft();
      if (++tries === 3) stop();
      else timer = setTimeout(retry, single && tries === 1 ? 600 : 1500 * tries);
    }
    // A verified one-column opener has no preceding chapters whose late
    // fonts can shift its origin. Start the idle interval after this task's
    // synchronous progress and load callbacks return. Otherwise they can
    // consume most of the interval before the user can turn the first page.
    // The full initial align is complete. Retain all three repeat scans.
    const single = finish && finish.measuredRow === true && anchor && anchor.index === 0 &&
      openingLeft === 0 && items[0].width === width;
    if (single) {
      timer = setTimeout(() => {
        if (target) timer = setTimeout(retry, 1400);
      }, 0);
    } else timer = setTimeout(retry, 500);
  }
  return complete;
};
