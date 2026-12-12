// Inlined before core-js in the ES5 viewer. Keep this function ES5-compatible.
module.exports = function bookSerializer(stringify) {
  return function (book) {
    // KitKat can emit isolated UTF-16 surrogates literally. Preserve the
    // well-formed JSON behavior of the polyfill without parsing every string.
    return stringify(book).replace(/[\uD800-\uDBFF][\uDC00-\uDFFF]|[\uD800-\uDFFF]/g, function (match) {
      return match.length === 2 ? match : "\\u" + match.charCodeAt(0).toString(16);
    });
  };
};
