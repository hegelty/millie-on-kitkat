// A saved, fixed-width spine can prepare more chapters while waiting for
// images. The reader still owns visibility, order and progress.
module.exports = function savedSpine(viewer, items, opening, waitForImage, warmFonts, beforeOpening, interacting) {
  const locations = viewer.locations;
  const layout = viewer.layout;
  const width = layout.width, height = layout.height;
  const doc = viewer.epubDocument;
  const buffered = [];
  const positions = [];
  const requests = [];
  let plan;
  let openingOnly = false, scrollPending = false, touched = false;
  let silentTimers = 0, firstScanDone = false;
  let closed = false;
  let resetRow, resizeRow;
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
      layout.width === width && layout.height === height && viewer.epubDocument === doc &&
      layout.isPageMode && !layout.isFixed &&
      viewer.locations === locations && !viewer.isSettingMode;
  }
  function reveal(entry) {
    if (entry.style.display === "none") entry.style.display = entry.before;
  }
  function flush() {
    while (buffered.length) reveal(buffered.pop());
  }
  function relocated() { scrollPending = false; }
  function moving() {
    scrollPending = true;
    nearby();
  }
  function nearby() {
    if (!valid()) return flush();
    // A scroll event queued by the initial CFI can fire after kitkatPlan.
    if (openingOnly && resetRow && items[locations.index] === items[opening]) return;
    for (const entry of buffered) {
      if (Math.abs(entry.index - locations.index) <= 2) reveal(entry);
    }
  }
  function input() {
    touched = true;
    if (!openingOnly) return;
    openingOnly = false;
    nearby();
  }
  // KitKat repeatedly sizes the inline flex row while images arrive. Lay
  // out the same LTR row using the measured outer boxes. Do not keep the
  // fixed dimensions across a settings change or a viewport resize.
  function fixedRow() {
    const viewport = viewer.DOM && viewer.DOM.viewport;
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
    resetRow = reset;
    if (locations && Object.isExtensible(locations) && !("kitkatOpeningScan" in locations)) {
      // Only the opening forceUpdate runs before the reader establishes
      // the plan. Share its silent work with the actual scroll event when
      // it is still pending for the same saved page at the timer deadline.
      const here = () => valid() && resetRow && !touched && !locations.freezeCfi &&
        locations.index === opening && items[opening].load && items[opening].width > 2 * width;
      let taken = false;
      function scan() {
        const page = !taken && !plan && here() && locations.currentPage;
        if (page) taken = true;
        // Every _update has its own 250 ms timer, including unpaired
        // updates. Do not finish early while one of them is outstanding.
        silentTimers++;
        return () => {
          silentTimers--;
          if (page) firstScanDone = true;
          return page && openingOnly && scrollPending && here() && page === locations.currentPage;
        };
      }
      scan.locations = locations;
      replace(locations, "kitkatOpeningScan", scan);
    }
  }
  function sized(t) {
    return t && items[t.index] === t && t.width > 0 && t.width % width === 0 &&
      t.DOM.contents && t.DOM.contents.style;
  }
  function skipTimer() {
    // The reader will still await the append promise and run its own
    // pagination. Only elide its trailing timer while these widths hold.
    if (doc && !doc.kitkatPageSizesReady) {
      replace(doc, "kitkatPageSizesReady", () => {
        if (!valid() || (!plan && !resetRow)) return false;
        timersSkipped++;
        return true;
      });
    }
  }
  function planChapters(order) {
    if (plan) return;
    if (!valid() || !Array.isArray(order) || order.length !== items.length ||
        !locations || typeof total !== "function" || typeof display !== "function" ||
        !width || !order.every(sized) || new Set(order).size !== items.length) {
      if (resetRow) resetRow();
      return;
    }
    if (!resetRow) fixedRow();
    plan = order.slice();
    // A measured single-page row already reserves each chapter's space.
    // Keep both the opening and current chapters visible. Font changes
    // can cause display() requests before the first touch.
    openingOnly = !touched && !!resetRow && layout.divisor === 1 &&
      items[opening].load && items[opening].width > 2 * width;
    skipTimer();
    plan.forEach((item, j) => { positions[item.index] = j; });
    // Match the maximum number of speculative requests to the render window.
    for (const item of plan.slice(0, 4)) prefetch(item);
    // Multiple read-ahead jobs can finish together. A pending flag cannot
    // distinguish the loop's progress reads from navigation in between.
    replace(viewer, "kitkatTotal", () => valid() && resetRow &&
      buffered.length && locations.totalPage > 0 ? locations.totalPage : 0);
    replace(viewer, "display", function (target) {
      touched = true;
      if (!valid() || typeof target !== "number" ||
          Math.abs(target - locations.currentPage) > 1) flush();
      else if (openingOnly) input();
      else nearby();
      return display.apply(this, arguments);
    });
    viewer.on("relocate", moving);
    viewer.on("relocated", relocated);
  }

  // The fixed row already reserves each chapter's space. While four images
  // are outstanding, let WebKit lay out one offscreen text chapter. Only
  // consider bodies the viewer has finished and made visible. No geometry
  // reads here. The final width check still covers every chapter.
  let pendingImages = 0, restored = false;
  function settled() { pendingImages--; }
  function joinImage(image) {
    const result = waitForImage(image);
    if (!result || image.complete || restored || touched || !openingOnly || !resetRow ||
        !valid() || typeof result.then !== "function") return result;
    result.then(settled, settled);
    if (++pendingImages !== 4 || scrollPending || locations.index !== opening ||
        (interacting && interacting())) return result;

    let best = -1, widest = 2 * width;
    for (let i = 0; i < buffered.length; i++) {
      const entry = buffered[i], item = items[entry.index];
      if (!item || !item.load || !item.isVisible || !item.DOM || !(item.width > widest) ||
          Math.abs(entry.index - opening) <= 2 || entry.style.display !== "none") continue;
      const {html, body, contents} = item.DOM;
      if (!body || body.style !== entry.style || !contents || contents.parentNode !== body ||
          !html || !html.classList || !html.classList.contains("visible") || !viewer.DOM ||
          html.parentNode !== viewer.DOM.viewport || !html.contains || !html.contains(body) ||
          !contents.firstChild || !contents.querySelector ||
          contents.querySelector("img, svg, video, object, iframe")) continue;
      best = i;
      widest = item.width;
    }
    if (best >= 0) {
      // Relinquish this style so a subsequent reader change survives flush().
      reveal(buffered.splice(best, 1)[0]);
      restored = true;
    }
    return result;
  }

  viewer.on("touchstart", input);
  if (doc && !doc.kitkatImage && waitForImage) replace(doc, "kitkatImage", joinImage);
  replace(viewer, "kitkatPlan", planChapters);
  function load(i, failed) {
    if (!requests[i]) {
      try { requests[i] = Promise.resolve(items[i]._init()); }
      catch (err) {
        if (failed) failed();
        requests[i] = Promise.reject(err);
      }
      // Read-ahead errors are propagated when the normal loop joins this promise.
      requests[i].catch(() => {});
    }
    return requests[i];
  }
  function prefetch(item) {
    if (item && !item.load && !item.ready && Math.abs(item.index - opening) > 1) load(item.index);
  }
  function startOpening(item, fn, pendingFace) {
    // On a long saved chapter even the first CFI read can block WebKit
    // for several seconds. Let local XML requests progress while the
    // document fetches its fonts. Rendering still follows the reader's plan.
    const base = viewer.url && viewer.url.baseURL;
    if (item.width <= 2 * width || typeof base !== "string" ||
        !/^https?:\/\/(?:localhost|127\.0\.0\.1)(?::\d+)?\//i.test(base)) return renderOpening(item, fn);
    // Limit both active requests and the XML retained before the reader
    // starts consuming it. Only long openings can hide a longer read queue.
    const limit = Math.min(16, Math.max(4, item.width / width));
    let cursor = 0, scheduled = 0, waiting = true, failed = false;
    function stopReading() { failed = true; }
    function next() {
      while (waiting && !failed && valid() && resetRow && !plan && scheduled < limit && cursor < items.length) {
        const i = cursor++, other = items[i];
        if (Math.abs(i - opening) <= 1 || other.load || other.ready ||
            typeof other.url !== "string" || other.url.indexOf(base) !== 0) continue;
        scheduled++;
        return load(i, stopReading).then(next, err => {
          stopReading();
          throw err;
        });
      }
    }
    // On long openings a synchronous first layout stalls XML callbacks
    // and competes with font decoding. Give a full read window one extra
    // worker after font discovery. Shorter chapters keep the smaller wait.
    const full = limit === 16 && items.length >= limit + 2;
    const initial = [next(), next(), next()];
    if (full) initial.push(next());
    if (!scheduled) return renderOpening(item, fn);
    return new Promise(resolve => {
      // Stop issuing work on timeout or error. Already started requests
      // still belong to the normal chapter loop, including any rejection.
      const deadline = Date.now() + 8000;
      let timer = setTimeout(() => {
        // A stalled first wave or a sparse local spine should not extend
        // the wait. Account for time already spent in a busy event loop.
        const left = deadline - Date.now();
        if (full && scheduled >= 8 && waiting && valid() && resetRow && !plan && left > 0) {
          timer = setTimeout(resume, Math.min(4800, left));
        } else resume();
      }, limit > 4 ? 3200 : 1800);
      function resume() {
        if (!waiting) return;
        waiting = false;
        clearTimeout(timer);
        resolve();
      }
      Promise.all(initial).then(() => {
        if (!waiting || failed || !full || scheduled !== limit ||
            typeof pendingFace !== "function") return resume();
        // A fast XML batch can finish before the inherited face is usable.
        // Avoid laying out a long chapter in a fallback face and then
        // paginating it again. Keep the original read deadline.
        clearTimeout(timer);
        const until = Math.min(deadline, Date.now() + 3000);
        function check() {
          const left = until - Date.now();
          if (!valid() || !resetRow || touched || plan || left <= 0 || !pendingFace()) return resume();
          timer = setTimeout(check, Math.min(120, left));
        }
        check();
      }, resume);
    }).then(() => {
      if (closed || viewer.isDestroy) throw new Error("Viewer closed");
      if (!valid() || !resetRow) return fn();
      return renderOpening(item, fn);
    });
  }
  function renderOpening(item, fn) {
    const {body, contents, html} = item.DOM;
    if (!body || !body.style || contents.parentNode !== body ||
        !html.classList || !html.classList.contains("epub-html") ||
        html.classList.contains("visible") || item.isVisible || body.style.display === "none" ||
        typeof item.visible !== "function") return runQueued(item, fn);
    // The reader resolves the initial CFI, adds "visible", then reads
    // the TOC geometry. On KitKat the visibility change can paginate a
    // long chapter twice. Reveal the completed body and apply that class
    // together before either measurement. Leave isVisible to the reader.
    const entry = {index: opening, style: body.style, before: body.style.display};
    buffered.push(entry);
    entry.style.display = "none";
    function show() {
      const i = buffered.indexOf(entry);
      if (i < 0) return;
      buffered.splice(i, 1);
      reveal(entry);
    }
    try {
      return runQueued(item, fn).then(value => {
        show();
        if (valid() && resetRow && item.load && !item.isVisible &&
            item.DOM.html === html && item.DOM.body === body) html.classList.add("visible");
        return value;
      }, err => { show(); throw err; });
    } catch (err) { show(); throw err; }
  }
  function render(item, fn, startNext) {
    // The opening render precedes kitkatPlan. It can read local XML but
    // must not start speculative renders until the order is known.
    if (!plan && valid() && item.index === opening && width > 0 &&
        item.width > 0 && item.width % width === 0) {
      // Switch the empty boxes to their final row before inserting text.
      // Changing the layout model afterwards can paginate the opening
      // chapter a second time. Validate the actual order separately.
      if (height && !resetRow && layout.divisor === 1 && items.every(sized)) {
        fixedRow();
        if (resetRow) {
          skipTimer();
          if (beforeOpening) beforeOpening();
          const pendingFace = warmFonts && warmFonts(viewer, doc, item);
          warmFonts = null;
          return startOpening(item, fn, pendingFace);
        }
      }
      return runQueued(item, fn);
    }
    if (!plan || !valid()) {
      flush();
      return fn();
    }
    const i = item.index;
    const next = positions[i] + 1;
    let other = plan[next];
    prefetch(plan[next + 1]);
    // The opening chapter was rendered before this plan. The two
    // neighbours have already joined their initial XML reads, so a
    // saved row can render them without issuing another request.
    const openingRow = openingOnly && resetRow && !touched && locations.index === opening;
    if (openingRow && other === items[opening] && other.load) other = plan[next + 1];
    if (other && !other.ready && !other.load &&
        (openingRow || Math.abs(other.index - opening) > 1)) {
      // One caller from the viewer and up to three shared read-ahead jobs.
      if (flight >= 3) prefetch(other);
      else {
        flight++;
        const done = () => { flight--; };
        startNext(other.index).then(done, done);
      }
    }
    // With a short opening chapter the reader may immediately need its
    // neighbours. Also expose the first long chapter for font discovery.
    const earlyText = positions[i] < 3 && item.width > 2 * width;
    const batch = openingOnly && resetRow
      ? i !== opening && item !== items[locations.index]
      : Math.abs(i - locations.index) > 2 && !earlyText;
    if (batch) {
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
    // Fallback for readers without a verified row at the opening render.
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
          const ready = finishing => valid() && !!resetRow &&
            (!finishing || (firstScanDone && !silentTimers && openingOnly && locations.index === opening &&
              !touched && !scrollPending && !locations.freezeCfi)) &&
            locations._scrollDeadline == null && locations._updateDeadline == null && locations._pendingEvent == null;
          ready.locations = locations;
          replace(locations, "kitkatReady", ready);
        }
      }
    }
  }
  function close(success) {
    const measured = !!(success && plan && resetRow && valid());
    if (!measured && resetRow) resetRow();
    closed = true;
    flush();
    viewer.off("touchstart", input);
    if (plan) {
      viewer.off("relocate", moving);
      viewer.off("relocated", relocated);
      if (success) console.info("KitKat EPUB batch " + [timersSkipped, columnsBatched, flushMs].join(" "));
    }
    original.forEach(undo => undo());
    original.clear();
    requests.length = 0;
    plan = undefined;
    positions.length = 0;
    return measured;
  }
  return {load, render, rendered, close, resizeRow: () => resetRow && resizeRow(), active: () => !!plan && valid()};
};
