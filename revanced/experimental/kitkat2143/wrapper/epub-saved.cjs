// A saved, fixed-width spine can prepare more chapters while waiting for
// images. The reader still owns visibility, order and progress.
module.exports = function savedSpine(viewer, items, opening, waitForImage, warmFonts) {
  const locations = viewer.locations;
  const layout = viewer.layout;
  const width = layout.width;
  const doc = viewer.epubDocument;
  const buffered = [];
  const positions = [];
  const requests = [];
  let plan;
  let closed = false;
  let resetRow, resizeRow;
  let measuredHeight;
  let flight = 0;
  let timersSkipped = 0, columnsBatched = 0, flushMs = 0;
  const total = locations && locations._getTotalPage;
  const display = viewer.display;
  const original = new Map();
  function replace(owner, key, value) {
    const old = owner[key];
    const own = Object.prototype.hasOwnProperty.call(owner, key);
    owner[key] = value;
    original.set(value, () => {
      if (owner[key] !== value) return;
      if (own) owner[key] = old;
      else delete owner[key];
    });
  }

  function valid() {
    return !closed && viewer.isSaved && !viewer.isDestroy && viewer.layout === layout &&
      layout.width === width && layout.isPageMode && !layout.isFixed &&
      viewer.locations === locations && !viewer.isSettingMode;
  }
  function reveal(entry) {
    if (entry.style.display === "none") entry.style.display = entry.before;
  }
  function flush() {
    while (buffered.length) reveal(buffered.pop());
  }
  function nearby() {
    if (!valid()) return flush();
    for (const entry of buffered) {
      if (Math.abs(entry.index - locations.index) <= 2) reveal(entry);
    }
  }
  // KitKat repeatedly sizes the inline flex row while images arrive. Lay
  // out the same LTR row using the measured outer boxes. Do not keep the
  // fixed dimensions across a settings change or a viewport resize.
  function fixedRow() {
    const viewport = viewer.DOM && viewer.DOM.viewport;
    const height = layout.height;
    const size = items.reduce((sum, t) => sum + t.width, 0);
    if (!viewport || !height || viewport.offsetWidth !== size || viewport.offsetHeight !== height ||
        !doc || !doc.defaultView || doc.defaultView.getComputedStyle(viewport).direction !== "ltr" ||
        !items.every(t => t.DOM.html.parentNode === viewport)) return;
    const undo = [];
    function set(style, prop, value) {
      const old = style[prop];
      style[prop] = value;
      undo.push(() => { if (style[prop] === value) style[prop] = old; });
    }
    function reset() {
      flush();
      while (undo.length) undo.pop()();
      resetRow = undefined;
    }
    resizeRow = () => set(viewport.style, "width", items.reduce((sum, item) => sum + item.width, 0) + "px");
    set(viewport.style, "width", size + "px");
    set(viewport.style, "height", height + "px");
    set(viewport.style, "display", "block");
    for (const item of items) {
      set(item.DOM.html.style, "cssFloat", "left");
      set(item.DOM.html.style, "height", height + "px");
    }
    let x = 0;
    for (const item of items) {
      const box = item.DOM.html;
      if (box.offsetLeft !== x || box.offsetTop !== 0 || box.offsetWidth !== item.width ||
          box.offsetHeight !== height) return reset();
      x += item.width;
    }
    if (viewport.offsetWidth !== size || viewport.offsetHeight !== height) return reset();
    for (const key of ["resize", "settingMode", "destroy"]) {
      const fn = viewer[key];
      if (typeof fn !== "function") continue;
      const own = Object.prototype.hasOwnProperty.call(viewer, key);
      function restoreRow() {
        reset();
        return fn.apply(this, arguments);
      }
      viewer[key] = restoreRow;
      undo.push(() => {
        if (viewer[key] !== restoreRow) return;
        if (own) viewer[key] = fn;
        else delete viewer[key];
      });
    }
    measuredHeight = height;
    resetRow = reset;
  }
  function planChapters(order) {
    if (!valid() || !Array.isArray(order) || order.length !== items.length ||
        !locations || typeof total !== "function" || typeof display !== "function" ||
        !width || !order.every(t => t && items[t.index] === t && t.width > 0 &&
          t.width % width === 0 && t.DOM.contents && t.DOM.contents.style) ||
        new Set(order).size !== items.length || plan) return;
    fixedRow();
    plan = order.slice();
    // The reader will still await the append promise and run its own
    // pagination. Only elide its trailing timer while these widths hold.
    if (doc && !doc.kitkatPageSizesReady) {
      const height = layout.height;
      replace(doc, "kitkatPageSizesReady", () => {
        if (!valid() || layout.height !== height) return false;
        timersSkipped++;
        return true;
      });
    }
    plan.forEach((item, j) => { positions[item.index] = j; });
    // Match the maximum number of speculative requests to the render window.
    for (const item of plan.slice(0, 4)) prefetch(item);
    // Multiple read-ahead jobs can finish together. A pending flag cannot
    // distinguish the loop's progress reads from navigation in between.
    const height = layout.height;
    replace(viewer, "kitkatTotal", () => valid() && resetRow && layout.height === height &&
      buffered.length && locations.totalPage > 0 ? locations.totalPage : 0);
    replace(viewer, "display", function (target) {
      if (!valid() || typeof target !== "number" ||
          Math.abs(target - locations.currentPage) > 1) flush();
      else nearby();
      return display.apply(this, arguments);
    });
    viewer.on("relocate", nearby);
  }

  if (doc && !doc.kitkatImage && waitForImage) replace(doc, "kitkatImage", waitForImage);
  replace(viewer, "kitkatPlan", planChapters);
  function load(i) {
    if (!requests[i]) {
      requests[i] = Promise.resolve(items[i]._init());
      // Read-ahead errors are propagated when the normal loop joins this promise.
      requests[i].catch(() => {});
    }
    return requests[i];
  }
  function prefetch(item) {
    if (item && !item.load && !item.ready && Math.abs(item.index - opening) > 1) load(item.index);
  }
  function render(item, fn, startNext) {
    // The opening render precedes kitkatPlan. It can also avoid the frame
    // waits, but must not start speculative renders until the order is known.
    if (!plan && valid() && item.index === opening && width > 0 &&
        item.width > 0 && item.width % width === 0) return runQueued(item, fn);
    if (!plan || !valid()) {
      flush();
      return fn();
    }
    const i = item.index;
    const other = plan[positions[i] + 1];
    prefetch(plan[positions[i] + 2]);
    if (other && !other.ready && !other.load && Math.abs(other.index - opening) > 1) {
      // One caller from the viewer and up to three shared read-ahead jobs.
      if (flight >= 3) load(other.index);
      else {
        flight++;
        const done = () => { flight--; };
        startNext(other.index).then(done, done);
      }
    }
    // Keep the outer chapter box at its verified width. Batch the inner
    // style/layout work until completion, never hide the reading neighbourhood.
    // Let the WebView discover the fonts used in the first multi-page
    // chapters before forcing layout of the rest. Don't synthesize text,
    // request unused fonts or assume that the opening page contains prose.
    const earlyText = positions[i] < 3 && item.width > 2 * width;
    if (Math.abs(i - locations.index) > 2 && !earlyText) {
      // With a verified outer box, batch the multicolumn body itself.
      // Hiding just its child still lays out empty columns on KitKat.
      const {body, contents} = item.DOM;
      const style = resetRow && body && body.style && contents.parentNode === body
        ? body.style : contents.style;
      if (style !== contents.style) columnsBatched++;
      buffered.push({index: i, style, before: style.display});
      style.display = "none";
    }
    return runQueued(item, fn);
  }
  function runQueued(item, fn) {
    const queue = item.queue;
    if (!queue || typeof queue.isEmpty !== "function" || !queue.isEmpty() ||
        typeof queue.enqueue !== "function" || queue.handler) return fn();
    // A chapter-local empty queue otherwise schedules an idle callback and
    // then a frame for each of append and pagination, even with known sizes.
    const enqueue = queue.enqueue;
    function immediate(task) {
      if (!valid() || !queue.isEmpty() || typeof task !== "function") return enqueue.apply(this, arguments);
      task();
      return queue;
    }
    replace(queue, "enqueue", immediate);
    const undo = original.get(immediate);
    try {
      return fn().then(value => { undo(); return value; }, err => { undo(); throw err; });
    } catch (err) { undo(); throw err; }
  }
  function rendered(last, item) {
    if (!plan) return;
    // Leave the opening render alone. Start once the initial read-ahead
    // has reached the third position in the reader's verified order.
    if (warmFonts && !last && valid() && positions[item.index] >= 2) {
      warmFonts(viewer, doc);
      warmFonts = null;
    }
    if (last || !valid()) {
      const start = Date.now();
      flush();
      if (valid()) {
        locations.totalPage = total.call(locations);
        flushMs = Date.now() - start;
        // Only the final, fully measured location update is eligible for
        // the next task. The viewer owns scrolling and outstanding timers.
        if (resetRow && Object.isExtensible(locations) && !("kitkatReady" in locations)) {
          const ready = () => valid() && !!resetRow && measuredHeight === layout.height &&
            locations._scrollDeadline == null && locations._updateDeadline == null && locations._pendingEvent == null;
          ready.locations = locations;
          replace(locations, "kitkatReady", ready);
        }
      }
    }
  }
  function close(success) {
    if (!success && resetRow) resetRow();
    closed = true;
    flush();
    if (plan) {
      viewer.off("relocate", nearby);
      if (success) console.info("KitKat EPUB batch " + [timersSkipped, columnsBatched, flushMs].join(" "));
    }
    original.forEach(undo => undo());
    original.clear();
  }
  return {load, render, rendered, close, resizeRow: () => resetRow && resizeRow(), active: () => !!plan && valid()};
};
