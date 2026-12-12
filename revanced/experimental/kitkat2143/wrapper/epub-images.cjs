// The chapter already inserted its <img>. Wait for that element instead of
// constructing another Image in the outer document for the same URL.
module.exports = function waitForImage(image) {
  if (!image.getAttribute("src") || image.hasAttribute("srcset") ||
      !image.addEventListener || !image.removeEventListener || !("complete" in image)) return;
  return new Promise((resolve, reject) => {
    function finish(event) {
      image.removeEventListener("load", finish);
      image.removeEventListener("error", finish);
      if (event ? event.type === "load" : image.naturalWidth) resolve();
      else reject(); // The original reader handles failed images.
    }
    if (image.complete) finish();
    else {
      image.addEventListener("load", finish);
      image.addEventListener("error", finish);
    }
  });
};
