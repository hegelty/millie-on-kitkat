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
  let selection, computed, Observer, clock = Date;
  try {
    if (win.innerWidth !== layout.width) return;
    selection = win.getSelection();
    computed = win.getComputedStyle(viewport);
    Observer = win.MutationObserver;
    // The system time can be corrected while a book is open.
    if (win.performance && typeof win.performance.now === "function") clock = win.performance;
  } catch (_) { return; }
  if (!selection || !computed || !Observer) return;
  let restore, pending, prepared = false, relocating = false;
  function cancel() {
    if (restore) restore();
  }
  function finish() {
    const check = pending;
    cancel();
    const page = check && check() || 0;
    if (page) prepared = true;
    return page;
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
    // Content may block this pair of pages only. Return 0 so the next
    // confirmed navigation can try again. Returning false stops previews
    // for the rest of the book, including plain pages after a single link.
    const roots = across ? [contents, neighbour.DOM.contents] : [contents];
    for (const root of roots) {
      const nodes = root.querySelectorAll(
        'a[href],img,svg,video,audio,object,iframe,canvas,button,input,select,textarea,' +
        '[contenteditable],[onclick],[role],mark,.epub-ignore');
      if (nodes.length > 128) return 0;
      for (let i = 0; i < nodes.length; i++) {
        const node = nodes[i], rect = node.getBoundingClientRect();
        if (rect.right <= Math.min(0, delta * w) || rect.left >= Math.max(w, (1 + delta) * w)) continue;
        // A fully loaded image can be painted, but never predict a tap on it.
        if (!across || node.nodeName !== "IMG" || !node.complete || !node.naturalWidth ||
            node.hasAttribute("usemap") || node.hasAttribute("ismap") ||
            node.hasAttribute("onclick") || node.hasAttribute("role")) return 0;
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
  // A turn without a kept frame is captured only after the reader's live
  // offset has reached its destination. A returned command or a repaint does
  // not prove that. This part neither scrolls nor paints.
  let turn, arrival, rest;
  function arrive(poll) {
    if (!turn) return;
    try {
      if (!active()) { turn.at = undefined; return; }
      const left = viewer.scrollLeft();
      // A late poll can observe an old move. Only a move event should
      // extend the wait for the commands queued behind it.
      if (!poll && left !== turn.seen) {
        turn.seen = left;
        turn.since = clock.now();
      }
      if (turn.path && turn.path[0] === left) turn.path.shift();
      if (turn.hold || (turn.path && turn.path.length) || left !== turn.to) turn.at = undefined;
      else if (turn.at === undefined) settle();
    } catch (_) { turn = null; }
  }
  // A CFI scan right after the move also holds up the frame that shows it.
  // Only a timer that runs close to its due time shows a free renderer.
  function settle() {
    const t = turn, at = t.at = clock.now();
    t.idle = false;
    clearTimeout(rest);
    rest = setTimeout(() => {
      if (turn !== t || t.at !== at) return;
      if (clock.now() - at < 140) t.idle = true;
      else settle();
    }, 95);
  }
  function watch() {
    clearTimeout(arrival);
    arrival = setTimeout(arrive, 0);
  }
  // Runs in the same script as the reader's command, just before it. Never
  // throw here: that would lose the turn. page is the destination counted
  // from the last confirmed column over every command since, or 0. Turns shown
  // from a kept frame are not announced here, so only page can reveal that
  // one of them has yet to move.
  function expect(delta, page) {
    const last = turn, available = prepared;
    prepared = false;
    turn = null;
    try {
      const w = layout.width, left = viewer.scrollLeft(), now = clock.now();
      // A later turn can pass its final column before changing direction
      // twice. Require earlier destinations in order. A missed event can
      // postpone a capture but never blocks the reader's own commands.
      // The count also runs past either end of the book, where nothing moves.
      // over is that excess. The caller drops it when a turn is confirmed.
      let over = last ? last.over : 0;
      const planned = page ? (page - 1) * w - over : NaN;
      const clamp = x => Math.min(Math.max(x, 0), (viewer.locations.totalPage - 1) * w);
      let path = last && last.path;
      if (path && path[0] === left) path.shift();
      const behind = last && (left !== last.to || (path && path.length));
      let to = left + delta * w, hold;
      // Only discard a missing arrival after a pause in both the commands
      // and the observed movement. Fast input can continue for much longer.
      const restart = behind && now - last.since >= 4500;
      if (restart) { path = null; over = 0; }
      // A new count can also reveal a buffered turn made *after* the pause.
      // Wait for that move even though an old command can now be discarded.
      const counted = page && planned !== to;
      const previous = behind && !restart;
      if (previous || (counted && (!restart || (available && page !== last.page + delta)))) {
        // Even when the last turn has arrived, a kept frame may since have
        // been shown for a turn that has yet to move.
        const prior = planned - delta * w;
        // Bound memory when the renderer stops reporting intermediate moves.
        // NaN cannot match a scroll offset. The reader still turns normally.
        if (!page || (previous && last.to !== prior) || (path && path.length >= 32)) to = NaN;
        else {
          // A command past an end adds no column to pass on the way.
          if (clamp(planned) !== prior) {
            if (!path) path = [];
            path.push(prior);
          }
          hold = planned === left;
          to = planned;
        }
      }
      // A buffered turn followed by its reverse may still be queued.
      // At an end, counting past the book gives no evidence of arrival.
      if (available && !(page >= 1 && page <= viewer.locations.totalPage)) {
        to = NaN;
        path = null;
      }
      const target = clamp(to);
      over += to - target;
      to = target;
      if (!active() || to % w) return;
      turn = {to, since: now, path, hold, over, page, seen: left};
      watch();
    } catch (_) { turn = null; }
  }
  // Positive: the column reached, settled long enough to be presented.
  // Negative: reached, with this many milliseconds left. Zero: not reached.
  // Always whole numbers. The caller ends the previews on anything else.
  function opened() {
    arrive(true);
    if (!turn || turn.at === undefined) return 0;
    if (!turn.idle && clock.now() - turn.at >= 190) settle();
    const left = Math.ceil(190 - (clock.now() - turn.at));
    if (left > 0) return -Math.min(190, left);
    const page = turn.to / layout.width + 1;
    turn = null;
    return page;
  }
  viewer.kitkatPreview = {begin, finish, cancel, expect, opened, busy: () => !!restore};
  viewer.on("relocate", () => {
    relocating = true;
    cancel();
    if (turn) watch();
  });
  viewer.on("relocated", () => { relocating = false; });
  for (const event of ["touchstart", "resize", "destroy"]) viewer.on(event, cancel);
};
