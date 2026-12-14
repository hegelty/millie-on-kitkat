// Inlined into _initEvent by epub-es5.cjs. Each progress callback sends the
// full TOC and metadata across the synchronous KitKat JavaScript bridge.
module.exports = function bindPagination(app, finishChapters, position) {
  const viewer = app.viewer;
  const settle = position && position(viewer, finishChapters);
  const start = Date.now();
  let started;
  let reports = 0;
  let bridgeTime = 0;
  let loading = true;
  let failed = false;
  let pending = 0;
  let first = true;
  let lastLocation, lastBook;
  let duplicate = false;

  // Compare the exact serialized arguments already prepared for the bridge.
  // These values belong to this load only. Never log or persist them.
  function changed(location, book) {
    duplicate = location === lastLocation && book === lastBook;
    lastLocation = location;
    lastBook = book;
    return !duplicate;
  }

  function report() {
    const before = Date.now();
    duplicate = false;
    app.onProgress(loading ? changed : undefined);
    bridgeTime += Date.now() - before;
    if (!duplicate) reports++;
  }

  viewer.on("started", function () {
    if (loading && started === undefined) started = Date.now() - start;
  });
  viewer.on("load", function () {
    if (app.viewer !== viewer) return;
    if (!loading) return;
    if (finishChapters && !finishChapters()) {
      if (settle) settle(false);
      failed = true;
      loading = false;
      lastLocation = lastBook = undefined;
      document.title = "kitkat-epub-load-failed";
      return;
    }
    loading = false;
    lastLocation = lastBook = undefined;
    // A failed container load can also emit "load" from finally.
    if (settle) settle(!!viewer.package && !!viewer.locations);
    if ((pending || duplicate) && viewer.package && viewer.locations) {
      pending = 0;
      report();
    }
    app.onLoad();
    if (started !== undefined && viewer.package && viewer.locations) {
      // Only counts and elapsed milliseconds. No URL, CFI, title or text.
      console.info("KitKat EPUB layout " + [started, Date.now() - start, reports, bridgeTime].join(" "));
    }
  });
  viewer.on("progress", function () {
    if (app.viewer !== viewer) return;
    // Report the first chapter immediately, then approximately six updates
    // per book. Short books and progress after initial layout are unchanged.
    if (failed) return;
    if (!loading) return app.onProgress();
    const count = viewer.spine && viewer.spine.length;
    const stride = count > 0 ? Math.ceil(count / 6) : 1;
    // A real page turn has its own location notification. Keep the latest
    // background report pending until input settles or load flushes it.
    if (!first && finishChapters && finishChapters.hasSavedPlan && finishChapters.hasSavedPlan()) {
      pending++;
      return;
    }
    if (!first && (++pending < stride || (finishChapters && finishChapters.interacting()))) return;
    first = false;
    pending = 0;
    report();
  });
};
