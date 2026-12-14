// Install only on the reflowable single-column reader. Keep DOM nodes for
// at most the last requested chapter. No CFI strings or rectangles are cached.
module.exports = function accelerateTurns(viewer, doc, active) {
  const {epubCfi, locations, spine} = viewer;
  // moveToPage writes scrollLeft synchronously, but the corresponding
  // scroll event may still be queued behind the previous CFI computation.
  // Bring the reader's own page counter up to date before a second step.
  // Never invent or replay input, or step across an unfinished animation.
  if (typeof locations._relocate === "function" && typeof viewer.scrollLeft === "function") {
    for (const key of ["goToNextPage", "goToPrevPage"]) {
      const turn = viewer[key];
      if (typeof turn !== "function") continue;
      viewer[key] = function () {
        if (this === viewer && active() && viewer.layout.isPageMovable &&
            !(viewer.animations && viewer.animations.turnEffect === "slide")) {
          const page = viewer.scrollLeft() / viewer.layout.width + 1;
          if (page >= 1 && page <= locations.totalPage && Number.isInteger(page) &&
              Math.abs(page - locations.currentPage) === 1) locations._relocate();
        }
        return turn.apply(this, arguments);
      };
    }
  }

  const Observer = doc.defaultView.MutationObserver;
  if (Observer && epubCfi && typeof epubCfi.getChildNodes === "function") {
    const collect = epubCfi.getChildNodes;
    let root, nodes;
    const observer = new Observer(() => { nodes = null; });
    let collecting = false;
    epubCfi.getChildNodes = function (node) {
      if (collecting || !node || this !== epubCfi || arguments.length !== 1 || !active() ||
          !spine.items.some(item => item.DOM.contents === node)) return collect.apply(this, arguments);
      if (root !== node) {
        observer.disconnect();
        root = node;
        nodes = null;
        observer.observe(root, {childList: true, subtree: true, characterData: true,
          attributes: true, attributeFilter: ["class"]});
      }
      // A highlight or whitespace edit can be followed by another lookup
      // in the very same task, before the observer callback.
      if (observer.takeRecords().length) nodes = null;
      if (!nodes) {
        collecting = true;
        try { nodes = collect.call(this, root); }
        finally { collecting = false; }
      }
      return nodes && nodes.slice();
    };
  }

  // The reader searches backwards from the end of the chapter to find
  // the last visible node. Narrow long runs of ordinary paragraphs, then
  // let the reader choose the actual node, character range and CFI.
  const find = locations._getElementInViewport;
  if (typeof find !== "function") return;
  locations._getElementInViewport = function (list, test, reverse) {
    const fallback = () => find.call(this, list, test, reverse);
    if (reverse !== true || !Array.isArray(list) || list.length < 64 || !active() ||
        !viewer.layout.isPageMode || typeof test !== "function") return fallback();
    const blocks = [];
    for (const node of list) {
      if (node.nodeType === 3 && !/\S/.test(node.nodeValue)) continue;
      if (node.nodeType !== 1) return fallback();
      blocks.push(node);
    }
    if (blocks.length < 32) return fallback();
    const range = doc.createRange();
    let lo = 0, hi = blocks.length;
    while (lo < hi) {
      const mid = (lo + hi) >>> 1;
      range.selectNode(blocks[mid]);
      const box = range.getBoundingClientRect();
      if (!box.width || !box.height) return fallback();
      if (test(range)) lo = mid + 1;
      else hi = mid;
    }
    if (!lo || lo === blocks.length) return fallback();
    // Reject unordered or out-of-flow boundaries and unknown predicates.
    const prev = blocks[lo - 1], next = blocks[lo];
    const a = prev.getBoundingClientRect(), b = next.getBoundingClientRect();
    if (prev.parentNode !== next.parentNode || !(a.left < viewer.layout.width && b.left >= viewer.layout.width) ||
        doc.defaultView.getComputedStyle(prev).position === "absolute" ||
        doc.defaultView.getComputedStyle(next).position === "absolute") return fallback();
    // A later float or positioned paragraph can break DOM order. Check
    // skipped element boxes directly, without building a Range per block.
    for (let i = blocks.length - 1; i > lo; --i) {
      if (!(blocks[i].getBoundingClientRect().left >= viewer.layout.width)) return fallback();
    }
    return find.call(this, blocks.slice(0, lo + 1), test, true);
  };
};
