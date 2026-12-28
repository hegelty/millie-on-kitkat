// Install only on the reflowable single-column reader. Keep DOM nodes for
// at most the last requested chapter. No CFI strings or rectangles are cached.
module.exports = function accelerateTurns(viewer, doc, active) {
  const {epubCfi, locations, spine} = viewer;
  // The bundled reader walks a text node one UTF-16 unit at a time to
  // locate the first and last visible characters. Reject a whole run only
  // when every live fragment is outside the edge being tested. A text
  // node can cross several columns and a bidi run need not be monotone.
  // Plain text and punctuation can be laid out right-to-left. The
  // paragraph direction can come from outside an inline span.
  function leftToRight(parent) {
    while (parent && parent.nodeType === 1) {
      const style = doc.defaultView.getComputedStyle(parent);
      if (style.direction !== "ltr") return false;
      if (style.display !== "inline") return true;
      parent = parent.parentNode;
    }
    return false;
  }
  function textEdge(key, reverse) {
    const original = locations[key];
    if (typeof original !== "function") return;
    locations[key] = function (node) {
      if (this !== locations || !node || node.nodeType !== 3 || node.length < 32 ||
          node.ownerDocument !== doc || !active() || !viewer.layout.isPageMode ||
          viewer.epubWindow !== doc.defaultView || !(window.innerWidth > 0)) {
        return original.apply(this, arguments);
      }
      try {
        const range = doc.createRange();
        const limit = node.length, width = window.innerWidth;
        let at = reverse ? limit : 0;
        let count = 1, checkedDirection = false;
        while (at !== (reverse ? 0 : limit)) {
          const start = reverse ? Math.max(0, at - count) : at;
          const end = reverse ? at : Math.min(limit, at + count);
          range.setStart(node, start);
          range.setEnd(node, end);
          if (end - start === 1) {
            const box = range.getBoundingClientRect();
            if ((box.width || box.height) && (reverse ? box.left < width : box.left >= 0)) return range;
          } else {
            // KitKat may place every fragment of a range outside even
            // when an individual character is visible, including Thai
            // clusters and RTL runs. Group only simple LTR text, after
            // giving the common first-character hit a chance to return.
            if (!checkedDirection) {
              if (/[^\t\n\r\x20-\x7e\u00a0\u2010-\u2027\u3000-\u3029\u3030-\u303f\u3131-\u318e\u4e00-\u9fff\uac00-\ud7a3]/.test(node.data)) break;
              if (!leftToRight(node.parentNode)) break;
              checkedDirection = true;
            }
            const rects = range.getClientRects();
            let outside = rects.length > 0;
            for (let j = 0; outside && j < rects.length; j++) {
              const box = rects[j];
              outside = reverse ? box.left >= width : box.right < 0;
            }
            if (!outside) {
              count >>>= 1;
              continue;
            }
          }
          at = reverse ? start : end;
          count = Math.min(64, count * 2);
        }
      } catch (_) { /* Detached nodes and unsupported ranges use the reader. */ }
      // In particular, the reader returns a specific final range on a miss.
      return original.apply(this, arguments);
    };
  }
  if (typeof kkBundled2143 !== "undefined" && kkBundled2143) {
    textEdge("_getRangeInViewport", false);
    textEdge("_getRangeInViewportFromEnd", true);
  }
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
  // The viewer can clear isSaved after the opening layout completes.
  const savedAtInstall = !!viewer.isSaved;
  let observedBlocks, orderedBlocks;
  if (Observer && epubCfi && typeof epubCfi.getChildNodes === "function") {
    const collect = epubCfi.getChildNodes;
    let root, nodes, blocks;
    function invalidate() { nodes = blocks = null; }
    const observer = new Observer(invalidate);
    function watch(node) {
      if (!node || !active() || !spine.items.some(item => item.DOM.contents === node)) return false;
      if (root !== node) {
        observer.disconnect();
        root = node;
        invalidate();
        observer.observe(root, {childList: true, subtree: true, characterData: true,
          attributes: true, attributeFilter: ["class"]});
      }
      // A highlight or whitespace edit can be followed by another lookup
      // in the very same task, before the observer callback.
      if (observer.takeRecords().length) invalidate();
      return true;
    }
    // The two viewport scans start with direct children. The CFI index
    // uses descendants too, so its list cannot stand in for this one.
    if (Object.isExtensible(locations) && !("kitkatBlocks" in locations)) {
      // Capture only the NodeList copier. The style scope is removed when
      // pagination ends, but later chapters need fresh snapshots as well.
      const copy = viewer.kitkatScope && viewer.kitkatScope.nodes;
      locations.kitkatBlocks = function (node, snapshot) {
        if (this !== locations || !watch(node)) return snapshot();
        if (!blocks) blocks = {root, list: typeof copy === "function" ? snapshot(copy) : snapshot()};
        return blocks.list.slice();
      };
      // The reverse filter can prove that the entire observed list is a
      // contiguous run of elements and whitespace starting at firstChild.
      // Only lend that proof to the forward walk, never a page boundary.
      orderedBlocks = function (node, list) {
        if (!blocks || !blocks.ordered || node !== root || list.length !== blocks.list.length) return;
        if (observer.takeRecords().length) invalidate();
        else return blocks.list;
      };
      observedBlocks = function (list) {
        const item = spine.items[locations.index];
        if (!blocks || !item || !item.DOM || item.DOM.contents !== root ||
            blocks.list.length !== list.length) return;
        // The returned copy is mutable. Even a same-length reordering or
        // substitution must not borrow the chapter's whitespace decisions.
        for (let i = 0; i < list.length; i++) {
          if (list[i] !== blocks.list[i]) return;
        }
        if (observer.takeRecords().length) invalidate();
        return blocks;
      };
    }
    let collecting = false;
    epubCfi.getChildNodes = function (node) {
      if (collecting || this !== epubCfi || arguments.length !== 1 || !watch(node)) {
        return collect.apply(this, arguments);
      }
      if (!nodes) {
        collecting = true;
        try { nodes = collect.call(this, root); }
        finally { collecting = false; }
      }
      return nodes && nodes.slice();
    };
  }

  const find = locations._getElementInViewport;
  if (typeof find !== "function") return;

  // _getEpubCFI tests the left edge of the LAST client rect. Match the
  // complete callback, including the scroll branch, across minifier renames.
  // A different downloaded reader keeps its own search.
  const forwardPredicate = /^function\s*\(([\w$]+)\)\s*\{\s*var\s+([\w$]+)\s*=\s*\1\.getClientRects\(\),\s*([\w$]+)\s*=\s*\2\[\2\.length\s*-\s*1\];\s*return[ \t]+\3\s*&&\s*\([\w$]+\.layout\.isPageMode\s*\?\s*\3\.left\s*>=\s*0\s*:\s*\3\.height\s*\+\s*\3\.top\s*>=\s*0\);?\s*\}$/;
  const reversePredicate = /^function\s*\(([\w$]+)\)\s*\{\s*var\s+([\w$]+)\s*=\s*\1\.getBoundingClientRect\(\),\s*([\w$]+)\s*=\s*\2\.left,\s*([\w$]+)\s*=\s*\2\.top,\s*([\w$]+)\s*=\s*\2\.height;\s*return\s+[\w$]+\.layout\.isPageMode\s*\?\s*\3\s*<\s*window\.innerWidth\s*:\s*\5\s*\+\s*\4\s*<\s*window\.innerHeight;?\s*\}$/;
  function beforeViewport(list, test) {
    const viewport = viewer.DOM && viewer.DOM.viewport;
    const item = spine && spine.items && spine.items[locations.index];
    const root = item && item.DOM && item.DOM.contents;
    const win = doc.defaultView;
    if (!root || list[0] !== root.firstChild || viewer.epubDocument !== doc ||
        viewer.epubWindow !== win || !viewport || viewer.layout.divisor !== 1 || viewer.layout.isFixed ||
        !forwardPredicate.test(Function.prototype.toString.call(test)) ||
        !viewport.contains(root) || !doc.documentElement.contains(viewport) ||
        !(viewer.layout.width > 0) || win.innerWidth !== viewer.layout.width ||
        win.getComputedStyle(viewport).direction !== "ltr") return 0;

    const ordered = orderedBlocks && orderedBlocks(root, list);
    const start = beforeGroups(root, list, ordered);
    // A getter or a nested lookup could have changed the document mid-walk.
    return start && ordered && orderedBlocks(root, list) !== ordered ? 0 : start;
  }

  function beforeGroups(root, list, ordered) {
    // A single range can cover a run only in DOM order. Stop at filtered
    // siblings, mixed text or a partial block. Re-read after every reflow.
    const range = doc.createRange(), size = 32;
    let start = 0, next = ordered ? null : root.firstChild;
    for (; start + size <= list.length; start += size) {
      const end = start + size;
      for (let i = start; i < end; i++) {
        const node = list[i];
        if (ordered) {
          // Compare only the prefix actually visited. A reordered copy
          // must stop at the first uncertain group, just like a DOM gap.
          if (node !== ordered[i]) return start;
          continue;
        }
        if (!node || node !== next || (node.nodeType !== 1 &&
            !(node.nodeType === 3 && !/\S/.test(node.nodeValue)))) return start;
        next = node.nextSibling;
      }
      range.setStartBefore(list[start]);
      range.setEndAfter(list[end - 1]);
      const box = range.getBoundingClientRect();
      if (!(box.width > 0 && box.height > 0 && box.right < 0 && box.left < box.right &&
            Number.isFinite(box.width) && Number.isFinite(box.height) && Number.isFinite(box.left))) return start;
      // Empty fragments can be absent from the bounding union but still
      // satisfy the reader's predicate. Check them in the same bounded run.
      const rects = range.getClientRects();
      if (!rects.length) return start;
      for (let j = rects.length - 1; j >= 0; j--) {
        if (!(rects[j].left < 0)) return start;
      }
    }
    return start;
  }

  locations._getElementInViewport = function (list, test, reverse) {
    const fallback = () => find.apply(this, arguments);
    if (this !== locations || !Array.isArray(list) || list.length < 64 || list.constructor !== Array || !active() ||
        !viewer.layout.isPageMode || typeof test !== "function" ||
        (typeof Symbol !== "undefined" && Symbol.iterator &&
         list[Symbol.iterator] !== Array.prototype[Symbol.iterator])) return fallback();
    if (reverse !== true) {
      if (arguments.length !== 2 && !(arguments.length === 3 && reverse === false)) return fallback();
      let start;
      try { start = beforeViewport(list, test); }
      catch (_) { return fallback(); }
      if (!start) return fallback();
      const tail = Array.prototype.slice.call(list, start);
      return arguments.length === 2 ? find.call(this, tail, test) : find.call(this, tail, test, false);
    }

    // Cache only direct children covered by the same observer, including
    // the text nodes omitted from the reverse search.
    if (list.slice !== Array.prototype.slice) return fallback();
    let chapter = observedBlocks && observedBlocks(list);
    const cached = chapter && chapter.elements;
    let blocks = cached || list;
    if (!cached) {
      let ordered = savedAtInstall && !!chapter;
      for (let i = 0; i < list.length; i++) {
        const node = list[i];
        if (!node) return fallback();
        // A mutable input can even change between the two passes.
        if (chapter && node !== chapter.list[i]) {
          chapter = null;
          ordered = false;
        }
        // Following real siblings from firstChild also proves parentage.
        // After a filtered sibling, retain the original direct-child test.
        if (ordered) {
          try { ordered = node === (i ? chapter.list[i - 1].nextSibling : chapter.root.firstChild); }
          catch (_) { ordered = false; }
        }
        if (chapter && !ordered && node.parentNode !== chapter.root) chapter = null;
        const type = node.nodeType;
        if (type === 3 && !/\S/.test(node.nodeValue)) {
          if (blocks === list) blocks = list.slice(0, i);
          continue;
        }
        if (type !== 1) return fallback();
        if (blocks !== list) blocks.push(node);
      }
      if (blocks.length < 32) return fallback();
      if (chapter) {
        chapter.elements = blocks === list ? chapter.list : blocks;
        chapter.ordered = ordered;
      }
    }
    // A zero-size paragraph or a split column can disqualify the binary
    // boundary. Keep the suffix proof independent of that boundary. The
    // original search must still inspect the ambiguous block and recurse
    // into its children in the reader's order.
    function prefix(length) {
      // The reader reverses its argument in place. Never truncate or
      // reverse either the observed nodes or the caller's list.
      const copy = chapter || blocks === list ? blocks.slice(0, length) : blocks;
      copy.length = length;
      return find.call(locations, copy, test, true);
    }
    function suffixStart(end) {
      const width = viewer.layout.width;
      const root = spine && spine.items && spine.items[locations.index];
      if (!root || !root.DOM || root.DOM.contents !== (chapter ? chapter.root : blocks[0].parentNode) || !width ||
          !viewer.epubWindow || viewer.epubWindow.innerWidth !== width ||
          typeof window === "undefined" || window.innerWidth !== width ||
          !reversePredicate.test(Function.prototype.toString.call(test))) return blocks.length;
      let probe;
      while (end > 1) {
        const node = blocks[end - 1];
        if (!chapter && node.parentNode !== root.DOM.contents) break;
        const box = node.getBoundingClientRect();
        if (!(box.left >= width)) break;
        if (!(box.width > 0 && box.height > 0)) {
          // An empty element's own box may disagree with selectNode.
          // Only skip it if the reader's live range also misses.
          if (!cached || !(box.width === 0 || box.height === 0)) break;
          if (!probe) probe = doc.createRange();
          probe.selectNode(node);
          if (!(probe.getBoundingClientRect().left >= width)) break;
        }
        end--;
      }
      return end;
    }
    function uncertain(limit = blocks.length) {
      const end = suffixStart(limit);
      return end === blocks.length ? fallback() : prefix(end);
    }
    // A binary search still has to prove the entire suffix. On a repeat
    // lookup do that once, live, and keep the first outside block for the
    // reader's Range check just as at a successful binary boundary.
    if (cached) {
      let end;
      try { end = suffixStart(blocks.length); }
      catch (_) { return fallback(); }
      return end === blocks.length ? fallback() : prefix(end + 1);
    }
    const range = doc.createRange();
    let lo = 0, hi = blocks.length;
    while (lo < hi) {
      const mid = (lo + hi) >>> 1;
      range.selectNode(blocks[mid]);
      const box = range.getBoundingClientRect();
      if (!box.width || !box.height) return uncertain();
      if (test(range)) lo = mid + 1;
      else hi = mid;
    }
    if (!lo || lo === blocks.length) return uncertain();
    // Reject unordered or out-of-flow boundaries and unknown predicates.
    const prev = blocks[lo - 1], next = blocks[lo];
    const a = prev.getBoundingClientRect(), b = next.getBoundingClientRect();
    if (prev.parentNode !== next.parentNode || !(a.left < viewer.layout.width && b.left >= viewer.layout.width) ||
        doc.defaultView.getComputedStyle(prev).position === "absolute" ||
        doc.defaultView.getComputedStyle(next).position === "absolute") return uncertain();
    // A later float or positioned paragraph can break DOM order. Check
    // skipped element boxes directly, without building a Range per block.
    for (let i = blocks.length - 1; i > lo; --i) {
      if (!(blocks[i].getBoundingClientRect().left >= viewer.layout.width)) return uncertain(i + 1);
    }
    return prefix(lo + 1);
  };
};
