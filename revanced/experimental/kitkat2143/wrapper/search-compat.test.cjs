// MILLIE_SEARCH_ASSET=/path/to/index-legacy.js node --test search-compat.test.cjs
const assert = require('node:assert/strict');
const { execFileSync } = require('node:child_process');
const { readFileSync } = require('node:fs');
const { resolve } = require('node:path');
const { test } = require('node:test');
const { runInNewContext } = require('node:vm');

const asset = process.env.MILLIE_SEARCH_ASSET;
const skip = !asset && 'set MILLIE_SEARCH_ASSET to the original bundle';
test('KitKat search', { skip, timeout: 10000 }, async t => {
  const patched = execFileSync('python3', ['-B', '-c', `
import sys
from pathlib import Path
from search_compat import patch_search_asset as patch
src = Path(sys.argv[1]).read_bytes()
out = patch(src)
for invalid in (b'?' + src[1:], out):
    try: patch(invalid)
    except ValueError: continue
    raise AssertionError("accepted changed or previously patched search bundle")
sys.stdout.buffer.write(out)
`, resolve(asset)], {
    cwd: __dirname, stdio: ['ignore', 'pipe', 'pipe'], encoding: 'utf8',
    timeout: 5000, killSignal: 'SIGKILL'
  });
  const [, relative] = patched.match(/font-family:KitKatHangul;src:url\(([^)]+)\)/);
  const font = new URL(relative, 'file:///android_asset/searchPage/live/index.html');
  assert.equal(font.pathname, '/android_asset/fonts/notokr-regular.ttf');
  assert.ok(patched.includes('Malgun Gothic,KitKatHangul,sans-serif'));
  await t.test('original', t => exercise(readFileSync(asset, 'utf8'), false, t));
  await t.test('patched', t => exercise(patched, true, t));
});

async function exercise(js, fixed, t) {
  require('acorn').parse(js, { ecmaVersion: 5 });
  // Run only the bundle's async helpers, cover component and Search definition.
  const part = (a, b) => js.slice(js.indexOf(a), js.indexOf(b, js.indexOf(a)));
  let blurs = 0;
  const scroll = {}, document = { scrollingElement: scroll, getElementById: () => ({ blur() { blurs++; } }) };
  const search = runInNewContext(
    part('function r(){/*!', 'function m(t,e){') +
    part('var Cs=', ',_s={},Ss=ks') + ';var Os=Cs;(' +
    part('{name:"Search",beforeRouteLeave:', ',Zs={},Ks=ks') + ')',
    { document, localStorage: { getItem: () => null } });
  const requests = [], ticks = [];
  if (fixed) {
    delete document.scrollingElement;
    document.documentElement = scroll;
  }
  const app = {
    ...search.methods, $route: { query: {} }, $refs: { content: { offsetTop: 200 } },
    config: { apiHost: 'https://reader.invalid' }, $nextTick: queueMicrotask,
    request(options) { return new Promise(resolve => requests.push({ ...options, resolve })); }
  };
  Object.assign(app, search.data.call(app));
  search.created.call(app);
  app.millie.mem_minor = 'Y';

  function reply(done, page, sort = 'popular') {
    assert.equal(requests.length, 1);
    assert.equal(app.currentPage, page);
    const { url, headers, resolve } = requests.shift();
    const query = app.inputValue;
    assert.equal(url, `https://reader.invalid/v3/search/content?searchType=total&keyword=${query}` +
      `&startPage=${page}&limitCount=10&contentCode=245,1000&orderBy=${sort}`);
    assert.equal(headers['Show-Adult-Content'], 'N');
    return async total => {
      const length = Math.min(10, Math.max(0, total - (page - 1) * 10));
      const list = Array.from({ length }, (_, i) => ({
        BOOK_ID: `${query}/${sort}/${page}/${i}`, CONTENT_THUMB_URL: `https://covers.invalid/${page}/${i}.jpg`
      }));
      resolve({ data: { RESP_DATA: { TOTAL: total, LIST: list } } });
      await done;
    };
  }
  function submit(query, page = 1, sort) {
    app.inputValue = query;
    return reply(app.onSubmit(), page, sort);
  }

  await submit('봄')(42);
  await reply(app.goToPage('next'), 2)(42);
  const previous = app.books, page = fixed ? 1 : 2;
  await submit('여름', page)(13);
  assert.equal(app.currentPage, 1);
  assert.equal(app.isSearchState, true);
  assert.equal(app.books[0].bookId, `여름/popular/${page}/0`);
  assert.equal(app.books.length, fixed ? 10 : 3);
  assert.equal(app.list[page], app.books);
  assert.deepEqual(Object.keys(app.list), fixed ? ['1'] : ['1', '2']);
  assert.deepEqual([app.total, app.totalPage, ...app.pages], [13, 2, 1, 2]);
  const imgSrc = search.components.bookComponent.computed.imgSrc;
  const blanks = previous.filter(book => !imgSrc.call({ src: book.contentThumbUrl })).length;
  assert.equal(blanks, fixed ? 0 : 10);
  t.diagnostic(`${Buffer.byteLength(js)} bytes, startPage=${page}, rows=${app.books.length}/${app.total}, blank covers=${blanks}`);

  async function reverse(older, newer) {
    await newer(46);
    const winner = app.books;
    assert.equal(winner[0].bookId, `${app.inputValue}/${app.currentSort.value}/${app.currentPage}/0`);
    scroll.scrollTop = 0;
    await older(32);
    assert.equal(app.books === winner, fixed);
    assert.equal(app.list[app.currentPage], app.books);
    assert.deepEqual([app.total, app.totalPage], fixed ? [46, 5] : [32, 4]);
  }
  await reverse(submit('가을'), submit('겨울'));
  await reverse(submit('겨울'), submit('겨울'));
  await reply(app.goToPage(2), 2)(42);
  await reverse(reply(app.onClickSort('next'), page, 'accuracy'),
                reply(app.onClickSort('next'), page, 'take'));
  assert.equal(app.currentPage, page);
  assert.equal(app.currentSort.value, 'take');
  if (fixed) assert.deepEqual(Object.keys(app.list), ['1']);
  await reverse(reply(app.goToPage(3), 3, 'take'), reply(app.goToPage(2), 2, 'take'));
  assert.equal(app.books[0].bookId, fixed ? '겨울/take/2/0' : '겨울/take/3/0');
  assert.equal(scroll.scrollTop, fixed ? 0 : 83);

  const late = submit('늦은 응답', page, 'take');
  app.onClear();
  const before = blurs;
  await late(26);
  assert.equal(blurs - before, fixed ? 0 : 1);
  assert.equal(app.isSearchState, !fixed);
  assert.equal(Object.keys(app.list).length, fixed ? 0 : 1);
  assert.deepEqual([app.currentPage, app.total, app.totalPage, app.books.length, app.pages.length],
    fixed ? [1, 0, 0, 0, 0] : [1, 26, 3, 10, 3]);
  app.onClear();
  await submit('다시', 1, 'take')(21);
  await submit('결과 없음', 1, 'take')(0);
  assert.deepEqual([app.total, app.books.length, app.pages.length], fixed ? [0, 0, 0] : [21, 0, 3]);
  app.$nextTick = fn => ticks.push(fn);
  await submit('대기', 1, 'take')(18);
  app.onClear();
  ticks.forEach(fn => fn());
  assert.equal(app.books.length, fixed ? 0 : 10);
}
