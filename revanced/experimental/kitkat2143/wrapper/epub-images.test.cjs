const assert = require("node:assert/strict");
const test = require("node:test");
const waitForImage = require("./epub-images.cjs");

function image() {
  const handlers = new Map();
  return {
    handlers, complete: false, naturalWidth: 0,
    getAttribute: () => "image.png", hasAttribute: () => false,
    addEventListener(name, fn) { handlers.set(name, fn); },
    removeEventListener(name, fn) { if (handlers.get(name) === fn) handlers.delete(name); }
  };
}

test("resolve from the existing DOM image and release both listeners", async () => {
  for (const type of ["load", "error"]) {
    const img = image();
    const pending = waitForImage(img);
    assert.equal(img.handlers.size, 2);
    img.handlers.get(type)({type});
    if (type === "load") await pending;
    else await assert.rejects(pending);
    assert.equal(img.handlers.size, 0);
  }
});

test("respect completed images, including failures, and leave alternative sources alone", async () => {
  const img = image();
  img.complete = true;
  await assert.rejects(waitForImage(img));
  img.naturalWidth = 30;
  await waitForImage(img);
  assert.equal(img.handlers.size, 0);
  img.hasAttribute = () => true;
  assert.equal(waitForImage(img), undefined);
  img.hasAttribute = () => false;
  img.getAttribute = () => null;
  assert.equal(waitForImage(img), undefined);
});
