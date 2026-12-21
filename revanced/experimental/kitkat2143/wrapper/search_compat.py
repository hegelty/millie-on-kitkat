"""Patch the 2.14.3.0 search bundle. CLI reads a file or stdin and writes stdout."""

import sys
from hashlib import sha256
from pathlib import Path


ASSET_PATH = "assets/searchPage/live/assets/index-legacy.js"
SOURCE_SHA256 = "62c747593c8e672dfa51664917319ccc8438bf419909b3252143999ac8457fda"
PATCHED_SHA256 = "e903175eb42ab7167ae66330e9d88821b2adbf1c30f7a173a4c6a5b3765fbc2f"

# A fresh object distinguishes even two identical requests. Keep it off Vue's
# serialized $data. Without the thumbnail wipe we can commit in one turn,
# with no queued $nextTick write that could outlive a clear or a newer search.
_SET_DATA = (
    b'setData:function(reset){var t=this,q=t.inputValue,s=t.currentSort.value,'
    b'id=t._kkSearch={};if(reset){t.currentPage=1;t.list={}}var p=t.currentPage;'
    b'return t.getData().then(function(d){'
    b'if(!d||t._kkSearch!==id||t.inputValue!==q||t.currentSort.value!==s||t.currentPage!==p)return;'
    b't.total=d.total;t.totalPage=Math.ceil(t.total/10);t.books=t.list[p]=d.list;'
    b't.setPagination();return id})}'
)


def patch_search_asset(source: bytes) -> bytes:
    """Return patched bytes or raise ValueError on drift or a second application."""
    if sha256(source).hexdigest() != SOURCE_SHA256:
        raise ValueError(f"{ASSET_PATH}: unexpected input SHA-256")

    # Keep the real request builder, response conversion and navigation logic.
    # The two generator continuations also need to ignore superseded requests.
    start = b'setData:function(){'
    end = b',getData:function(){'
    if source.count(start) != 1 or source.count(end) != 1:
        raise ValueError(f"{ASSET_PATH}: ambiguous setData boundaries")
    begin = source.index(start)
    result = source[:begin] + _SET_DATA + source[source.index(end, begin):]
    for old, new in (
        # KitKat's WebView does not inherit the native TextView Hangul fallback.
        # The page and the bundled font are in the same Android assets tree.
        (b'body{min-width:320px;line-height:1;',
         b'@font-face{font-family:KitKatHangul;src:url(../../fonts/notokr-regular.ttf)}'
         b'body{min-width:320px;line-height:1;'),
        (b'Malgun Gothic,sans-serif', b'Malgun Gothic,KitKatHangul,sans-serif'),
        (b'font-family:SpoqaHanSansNeoNovel!important',
         b'font-family:SpoqaHanSansNeoNovel,KitKatHangul!important'),
        (b'n.n=1,e.setData();', b'n.n=1,e.setData(!0);'),  # sort
        (b't.setData();case 1:t.isSearchState=!0,t.currentPage=1',
         b't.setData(!0);case 1:if(!e.v||e.v!==t._kkSearch)return e.a(2);t.isSearchState=!0'),
        (b'case 2:t.isSearchState=!1;', b'case 2:t.onClear();'),
        (b'onClear:function(){this.total=0,this.list=[]',
         b'onClear:function(){this._kkSearch=null,this.totalPage=this.total=0,this.list={}'),
        (b'case 7:document.scrollingElement.scrollTop=',
         b'case 7:if(n.v&&n.v===e._kkSearch&&e.$refs.content)'
         b'(document.scrollingElement||document.documentElement||document.body).scrollTop='),
    ):
        if result.count(old) != 1:
            raise ValueError(f"{ASSET_PATH}: expected one {old!r}")
        result = result.replace(old, new, 1)
    if sha256(result).hexdigest() != PATCHED_SHA256:
        raise ValueError(f"{ASSET_PATH}: unexpected output SHA-256")
    return result


if __name__ == "__main__":
    if len(sys.argv) > 2:
        sys.exit("usage: search_compat.py [index-legacy.js]")
    try:
        data = Path(sys.argv[1]).read_bytes() if len(sys.argv) == 2 else sys.stdin.buffer.read()
        sys.stdout.buffer.write(patch_search_asset(data))
    except (OSError, ValueError) as exc:
        sys.exit(str(exc))
