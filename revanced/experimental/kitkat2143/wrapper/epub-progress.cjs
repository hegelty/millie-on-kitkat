// Inlined into _initEvent by epub-es5.cjs. Each progress callback sends the
// full TOC and metadata across the synchronous KitKat JavaScript bridge.
module.exports = function bindPagination(app) {
  const viewer = app.viewer;
  const start = Date.now();
  let started;
  let reports = 0;
  let bridgeTime = 0;
  let loading = true;
  let pending = 0;
  let first = true;

  function report() {
    const before = Date.now();
    app.onProgress();
    bridgeTime += Date.now() - before;
    reports++;
  }

  viewer.on("started", function () {
    if (loading && started === undefined) started = Date.now() - start;
  });
  viewer.on("load", function () {
    if (app.viewer !== viewer) return;
    loading = false;
    // A failed container load can also emit "load" from finally.
    if (pending && viewer.package && viewer.locations) {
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
    if (!loading) return app.onProgress();
    const count = viewer.spine && viewer.spine.length;
    const stride = count > 0 ? Math.ceil(count / 6) : 1;
    if (!first && ++pending < stride) return;
    first = false;
    pending = 0;
    report();
  });
};
