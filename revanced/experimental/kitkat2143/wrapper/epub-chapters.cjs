// Register the spine scheduler before the viewer starts its async work.
// Only the pinned built-in library also calls the early style loader.
module.exports = function scheduleChapters(viewer, savedSpine, waitForImage, warmFonts, prepareJSON, installStyles) {
  let complete, saved;
  let ready = true;
  let quietUntil = 0;
  const gestures = ["touchstart", "touchend", "relocate"];
  const quietMs = 2600;
  const maxDelayMs = 4200;
  const delay = ms => new Promise(resolve => setTimeout(resolve, ms));

  // The built-in reader has the complete link list just before _initFrame.
  // CSS often lives beside the text directory. Compare the full local
  // origin including its terminating slash, not the chapter directory.
  let reading;
  const styles = {
    start(request) {
      const {options, layout, resource, spine, url} = viewer;
      const links = resource && resource.links;
      const sizes = options && options.chapterPageSize;
      const origin = url && typeof url.baseURL === "string" &&
        url.baseURL.match(/^https?:\/\/(?:localhost|127\.0\.0\.1)(?::\d+)?\//i);
      if (reading || !origin || viewer.isDestroy || viewer.isSettingMode || viewer.archive ||
          !layout || !layout.isPageMode || layout.isFixed || layout.divisor !== 1 ||
          !Array.isArray(sizes) || !spine || sizes.length !== spine.length || sizes.length < 18 ||
          !options.href || options.preload || !Array.isArray(links) || !links.length || links.length > 6 ||
          typeof Promise.allSettled !== "function") return;
      for (let i = 0; i < links.length; i++) {
        if (typeof links[i] !== "string" || links[i].indexOf(origin[0]) !== 0) return;
      }
      const order = links.slice();
      const batch = {resource, options, headers: options.headers, order};
      const jobs = [];
      try {
        for (const link of order) jobs.push(request(link));
      } catch (error) {
        // Array.map stops on a synchronous throw. Join any earlier
        // promises and deliver that error at the original call site.
        batch.failure = {index: jobs.length, error};
      }
      batch.result = Promise.allSettled(jobs);
      reading = batch;
    },
    take(links) {
      const batch = reading;
      reading = null;
      if (!batch || viewer.isDestroy || viewer.archive || viewer.isSettingMode ||
          viewer.options !== batch.options || batch.options.headers !== batch.headers ||
          viewer.resource !== batch.resource || links !== batch.resource.links ||
          !Array.isArray(links) || links.length !== batch.order.length) return;
      for (let i = 0; i < links.length; i++) {
        if (links[i] !== batch.order[i]) return;
      }
      // Register each URL in the same place as the original loader.
      for (let i = 0; i < links.length; i++) {
        viewer._fileUrls.push(links[i]);
        if (batch.failure && batch.failure.index === i) throw batch.failure.error;
      }
      return batch.result;
    }
  };

  viewer.kitkatPrepareSpine = function () {
    if (complete || typeof viewer.off !== "function" || viewer.isDestroy) return null;
    const spine = viewer.spine;
    const items = spine && spine.items;
    const options = viewer.options;
    if (!Array.isArray(items) || items.length < 6 || !options || options.preload ||
        viewer.archive || !viewer.layout || !viewer.layout.isPageMode || viewer.layout.isFixed ||
        !items.every(item => item && typeof item._init === "function" && typeof item._render === "function" &&
          !item.ready && !item.load && item.DOM && item.DOM.html && Object.isExtensible(item))) return null;

    let index = 0;
    const href = options.href;
    if (href) {
      try {
        const cfi = viewer.epubCfi;
        const target = href === "lastpage" ? items[items.length - 1] :
          spine.get(cfi.isCfiStr(href) ? cfi.parse(href).chapterIndex : href);
        index = items.indexOf(target);
      } catch (_) { return null; }
      if (index < 0) return null;
    }
    // Do not start another expensive parse or layout while handling input.
    // Keep the visible area responsive and bound the delay even on repeated taps.
    function interaction() {
      quietUntil = Date.now() + (saved && saved.active() ? 220 : quietMs);
    }
    function yieldToInput(i, deadline) {
      if (!complete || viewer.isDestroy || !viewer.locations || Math.abs(i - viewer.locations.index) <= 1) return;
      const remaining = Math.min(quietUntil, deadline) - Date.now();
      if (remaining > 0) return delay(remaining).then(() => yieldToInput(i, deadline));
    }

    // Only skip the library's rebuilding of a rule when the CSSOM reports
    // the exact expected selector. Leave lists, special cases and fonts alone.
    let fast = 0;
    viewer.kitkatScope = function (rule, name) {
      if (rule.type !== 1 || rule.originalSelectorText) return false;
      const selector = rule.selectorText;
      if (!selector || selector.indexOf(",") !== -1 || selector.indexOf('[role="dialog"]') !== -1) return false;
      const prefix = ".epub-scope-" + name;
      if (selector.indexOf(prefix) !== -1) return false;
      const next = selector === "html" || selector === "body" ? prefix : prefix + " " + selector;
      rule.selectorText = next;
      if (rule.selectorText === next) { fast++; return true; }
      rule.selectorText = selector;
      return false;
    };
    saved = savedSpine && savedSpine(viewer, items, index, waitForImage, warmFonts,
      finish.beforeOpening, finish.interacting);
    const starts = [];
    let rendered = 0;
    if (finish.rendered) finish.rendered(0, items.length);
    let failed = false;
    const restore = [];
    // TOC lookups revisit the same hrefs. Keep only the second path
    // segment for each slot, never a search result. The first match can
    // be a partial href even when a later item has an exact idref.
    if (Object.isExtensible(spine) && !("kitkatFind" in spine)) {
      const paths = [], parts = [];
      const split = String.prototype.split;
      function lookup(target) {
        const length = items.length;
        for (let i = 0; i < length; i++) {
          const item = items[i], path = item.href, id = item.idref;
          if (path === target || id === target) return item;
          if (typeof path !== "string" || String.prototype.split !== split) {
            if (path.split("/")[1] === target) return item;
            continue;
          }
          if (paths[i] !== path) {
            parts[i] = path.split("/")[1];
            paths[i] = path;
          }
          if (parts[i] === target) return item;
        }
      }
      lookup.owner = spine;
      lookup.items = items;
      spine.kitkatFind = lookup;
      restore.push(() => {
        if (spine.kitkatFind === lookup) delete spine.kitkatFind;
      });
    }
    const restoreStyles = installStyles && installStyles(viewer, viewer.kitkatScope);
    if (restoreStyles) restore.push(restoreStyles);
    // _render awaits _appendContents before measuring column widths.
    // An input event can arrive during the asynchronous DOM/image work.
    // Share the same chapter deadline and preserve the original result.
    function yieldBeforeMeasure(item, i, deadline) {
      const append = item._appendContents;
      if (typeof append !== "function") return;
      const own = Object.prototype.hasOwnProperty.call(item, "_appendContents");
      function undo() {
        if (item._appendContents !== wrapper) return;
        if (own) item._appendContents = append;
        else delete item._appendContents;
      }
      function wrapper() {
        undo();
        return append.apply(this, arguments).then(value => {
          if (viewer.isDestroy || !complete) throw new Error("Viewer closed");
          const wait = yieldToInput(i, deadline);
          if (!wait) return value;
          return wait.then(() => {
            if (viewer.isDestroy || !complete) throw new Error("Viewer closed");
            return value;
          });
        });
      }
      item._appendContents = wrapper;
      restore.push(undo);
    }
    complete = () => {
      const success = !failed && rendered === items.length;
      if (saved) finish.measuredRow = saved.close(success);
      delete viewer.kitkatScope;
      for (const reset of restore) reset();
      for (const name of gestures) viewer.off(name, interaction);
      console.info("KitKat EPUB chapters " + [items.length, rendered, fast].join(" "));
      return success;
    };
    if (prepareJSON) prepareJSON(viewer);
    const initial = [];
    items.forEach((item, i) => {
      const original = item._render;
      const own = Object.prototype.hasOwnProperty.call(item, "_render");
      let pending;
      let init;
      if (Math.abs(i - index) <= 1) {
        init = Promise.resolve(item._init());
        initial.push(init);
      }
      // Both read-ahead and the viewer join the same render promise.
      function render(layout, speculative) {
        if (pending) return pending;
        const active = saved && saved.active();
        const deadline = Date.now() + (active ? 330 : maxDelayMs);
        // Give the WebView an input turn between distant chapters. Never
        // delay the opening chapter or its immediate neighbours.
        const start = init || active ? Promise.resolve() : delay(50);
        pending = start.then(() => yieldToInput(i, deadline)).then(() => {
          if (viewer.isDestroy || !complete) throw new Error("Viewer closed");
          return init || (saved ? saved.load(i) : item._init());
        }).then(() => yieldToInput(i, deadline)).then(() => {
          if (viewer.isDestroy || !complete) throw new Error("Viewer closed");
          // An initial XML read can now serve a speculative neighbour.
          // Recheck input and closure when its images finish loading.
          if (!init || speculative) yieldBeforeMeasure(item, i, deadline);
          const run = () => original.call(item, layout);
          if (saved) return saved.render(item, run, j => starts[j](layout, true));
          return run();
        }).then(value => {
          rendered++;
          if (finish.rendered) finish.rendered(rendered, items.length);
          if (saved) saved.rendered(rendered === items.length, item);
          reset();
          return value;
        }, err => {
          failed = true;
          throw err;
        });
        return pending;
      }
      function reset() {
        if (item._render !== render) return;
        if (own) item._render = original;
        else delete item._render;
      }
      starts[i] = render;
      item._render = render;
      restore.push(reset);
    });
    for (const name of gestures) viewer.on(name, interaction);
    return Promise.all(initial);
  };

  viewer.kitkatPrepareSpine.styles = styles;

  // The reader emits load from finally, even after a chapter request failed.
  function finish() {
    reading = null;
    delete viewer.kitkatPrepareSpine;
    if (complete) ready = complete();
    complete = null;
    return ready;
  }
  finish.resizeRow = () => { if (saved) saved.resizeRow(); };
  finish.hasSavedPlan = () => !!complete && !!saved && saved.active();
  finish.interacting = () => !!complete && Date.now() < quietUntil;
  return finish;
};
