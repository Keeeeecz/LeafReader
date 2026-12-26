// Evaluated as an expression in the main frame. Never modify the source document.
(function extract(doc, address) {
  'use strict';
  const all = (node, selector) => Array.from(node.querySelectorAll(selector));
  const clean = s => (s || '').replace(/\s+/g, ' ').trim();
  const text = n => clean(n && n.textContent);
  const chapter = /第\s*[零〇一二两兩三四五六七八九十百千万萬\d]+\s*[章节節回話话卷篇]|序章|番外|楔子|Chapter\s*\d+/i;
  const meta = key => doc.querySelector('meta[property="og:novel:' + key + '"]')?.content || '';
  const blocked = /^(请先|請先|需要|立即)?(登录后阅读|登录查看|登入後閱讀|订阅本章|购买本章|付费解锁|安全验证|人机验证|访问验证|滑动验证|Just a moment)/i;
  if (!doc.body ||
      blocked.test(clean(doc.title))) return null;
  const skip = 'script,style,noscript,template,iframe,nav,footer,aside,button,form,svg,canvas,video,audio,' +
    '[hidden],[aria-hidden=true],.ad,.ads,.advert,.advertisement,.banner,.popup,.toolbar,.comment,.comments,' +
    '#comments,.recommend,.related,.pager,.pagination,.chapter-nav,.breadcrumb,[role=dialog],[id^=ad_],[class^=ad-]';
  const invisible = el => {
    if (el.matches(skip)) return true;
    const style = doc.defaultView?.getComputedStyle(el);
    return style && (style.display === 'none' || style.visibility === 'hidden' || style.position === 'fixed');
  };
  function concealed(el) {
    for (let n=el; n && n !== doc.body; n=n.parentElement) if (invisible(n)) return true;
    return false;
  }
  if (all(doc,'input[type=password],.paywall,.captcha,#captcha').some(el =>
    el.getClientRects().length && !el.closest('[hidden],[aria-hidden=true]'))) return null;
  const source = new URL(address);
  const xsw = source.hostname === 'm.xsw.tw' && source.pathname.match(/^\/(\d+)\/\d+(?:_\d+)?\.html$/);
  const chapterBody = xsw && doc.querySelector('#nr1');
  if (xsw && (!chapterBody || concealed(chapterBody))) return null;
  const headings = all(doc,'h1,h2,h3,.chapter-title,.style_h1,.bookname,.title,caption,th')
    .filter(n => text(n).length < 150 && !n.closest(skip));
  const mobileNovel = new URL(address).hostname === 'm.biqvge99.cc' && doc.querySelector('#chaptercontent');
  const mobileTitle = mobileNovel && text(doc.querySelector('.title')).split('_');
  const title = clean((xsw && text(doc.querySelector('#nr_title'))) || meta('chapter_name') || (mobileTitle && mobileTitle[0]) || text(headings.find(n => chapter.test(text(n)))) ||
    (chapter.test(doc.title) ? doc.title : text(headings[0]) || doc.title)).slice(0,150);
  const crumbs = all(doc,'.breadcrumb a[href]').filter(a => text(a) && text(a) !== title);
  const book = clean((xsw && text(doc.querySelector('#_52mb_h1, h1'))) || meta('book_name') || (mobileTitle && mobileTitle.slice(1).join('_')) || text(doc.querySelector('.book-title,[itemprop=bookName],.text_info .iconshu + a')) ||
    text(crumbs[crumbs.length-1]) ||
    (doc.title.match(/《([^》]+)》/) || [])[1]).slice(0,100);
  const links = {previous:[], nextPage:[], nextChapter:[], toc:[]};
  let endsAtBook = false;
  for (const a of all(doc,'a[href],link[rel~=next i][href]')) {
    if (a.closest('.ad,.ads,.recommend,.related,.comments,[hidden]')) continue;
    const label = (text(a) || a.title || '').replace(/[\s<《》>«»◀▶→←【】\[\]›‹]/g,'');
    let key = /^(下一?页|下一?頁|下页继续|本章下一页|下一页继续阅读)$/.test(label) ? 'nextPage' :
      /^(下一?[章回節节話话篇]|下章阅读|nextchapter)[:：]?/i.test(label) ? 'nextChapter' :
      /^上一?[章回節节話话篇]/.test(label) ? 'previous' :
      /^(返回|章节|章節|回到|小说|全部|查看)?目[錄录]$/.test(label) ? 'toc' : null;
    // Some templates print “下一章” on both buttons. Respect structural direction
    // before deduplicating the top and bottom bars; never turn prev into next.
    const rel = new Set(a.rel.toLowerCase().split(/\s+/));
    if (rel.has('index')) key = 'toc';
    else if (rel.has('prev')) {
      if (rel.has('next') || key === 'nextPage' || key === 'toc' || /^上一?[页頁]/.test(label)) continue;
      key = 'previous';
    } else if (rel.has('next') && !key) key = 'nextChapter';
    if (!key || a.getAttribute('href').trim().startsWith('#')) continue;
    try {
      const u = new URL(a.getAttribute('href'), doc.baseURI.startsWith('https:') ? doc.baseURI : address);
      if (u.protocol !== 'https:' || u.username || u.password || u.href.length > 4096) continue;
      u.hash = '';
      if (xsw) {
        const root = '/' + xsw[1] + '/';
        if (u.origin !== source.origin || !u.pathname.startsWith(root)) continue;
        if (key !== 'toc' && u.pathname === root) {
          if (key === 'nextChapter' && /^pb_next1?$/.test(a.id)) endsAtBook = true;
          continue;
        }
        if (key !== 'toc' && !/^\d+(?:_\d+)?\.html$/.test(u.pathname.slice(root.length))) continue;
      }
      // Some templates call every forward link “下一章”, even the next part of this chapter.
      if (mobileNovel && key === 'nextChapter') {
        const current = new URL(address);
        const part = /^(\/book\/\d+\/\d+)(?:_(\d+))?\.html$/;
        const here = current.pathname.match(part), there = u.pathname.match(part);
        if (here && there && current.origin === u.origin && here[1] === there[1] &&
            Number(there[2]) === Number(here[2] || 1) + 1) key = 'nextPage';
      }
      if (u.href !== address.split('#')[0] && !links[key].includes(u.href)) links[key].push(u.href);
    } catch (_) {}
  }
  // The first/last chapter may point back to the book index as a placeholder.
  for (const key of ['previous','nextPage','nextChapter']) {
    links[key] = links[key].filter(url => !links.toc.includes(url));
  }
  const candidates = new Set(all(doc,'article,main,#content,#chaptercontent,#chapterContent,#booktxt,.content,.chapter-content,.read-content,.book-content,.mw-parser-output,[itemprop=articleBody]'));
  for (const el of all(doc,'p,pre,br').slice(0,1800)) {
    if (el.parentElement && !el.closest(skip)) candidates.add(el.parentElement);
  }
  for (const el of all(doc,'div,section,td').slice(0,1000)) {
    if (el.childElementCount < 4 && text(el).length > 100) candidates.add(el);
  }
  candidates.add(doc.body);
  let best = chapterBody, high = 0;
  for (const el of chapterBody ? [] : candidates) {
    if (el.closest(skip) || concealed(el)) continue;
    // Embedded scripts and invisible templates can be larger than the entire novel.
    const s = clean(el.innerText || el.textContent);
    if (s.length < 32) continue;
    const linked = all(el,'a').reduce((n,a) => n + text(a).length,0);
    const weight = el.matches('article,#content,#chaptercontent,#chapterContent,.read-content,.chapter-content,.book-content,[itemprop=articleBody]') ? 1.5 : 1;
    const score = (s.length - linked * 2 + (s.match(/[。！？，；…]/g)||[]).length * 6) *
      weight * (el === doc.body ? .65 : 1) / (1 + el.querySelectorAll(skip).length * .04);
    if (score > high) { best = el; high = score; }
  }
  if (!best) return null;
  const lines = [], promos = [];
  let buffer = '', anchor = 0, size = 0;
  function flush() {
    const s = clean(buffer);
    buffer = '';
    if (mobileNovel && /^（本章未完，请翻页）$/.test(s)) return;
    if (!s || s === title || /^(上一?[章页頁回]|下一?[章页頁回]|返回目录|目錄|目录|本章完)$/.test(s)) return;
    if (s.length < 130 && /^(?:[（(【\[★\s]*)(?:(?:请|請|点击|下載|下载|记住|收藏|关注|加入).{0,18}(?:客户端|APP|本站|网址|公众号|最新章节|QQ群|無廣告)|最新网址|手机用户请|广告推广|本章未完.{0,8}下一页)/i.test(s))
      promos.push(lines.length);
    lines.push(s);
    size += s.length;
  }
  function visit(el, depth) {
    if (mobileNovel && el.matches('.readinline')) return;
    if (depth > 80 || size > 250000 || lines.length > 5000 || invisible(el)) return;
    if (el.matches('h1,h2,h3') && (text(el) === title || chapter.test(text(el)))) return;
    if (el.matches('a') && /^(?:[◀▶→←\s]*[上下]一?[章回页頁节節]|返回目录|目錄|目录)/.test(text(el))) return;
    const block = el.matches('p,div,pre,br,section,article,li,tr,blockquote,hr,h1,h2,h3');
    if (block) flush();
    if (el.matches('p,pre') && el.getBoundingClientRect().top <= 60) anchor = lines.length;
    for (const n of el.childNodes) {
      if (n.nodeType === 3) {
        const parts = el.matches('pre') ? n.data.split(/\r?\n/) : [n.data];
        parts.forEach((part,i) => { if (i) flush(); buffer += part; });
      } else if (n.nodeType === 1) visit(n,depth+1);
    }
    if (block) flush();
  }
  visit(best,0);
  flush();
  if (size < 32 || size > 250000 || lines.length > 5000 || lines.some(s => blocked.test(s) && s.length < 70)) return null;
  const prose = lines.filter(s => /[。！？…，；,.!?]/.test(s)).length;
  if (!prose || lines.filter(s => chapter.test(s) && s.length < 45).length > Math.max(5, lines.length/2)) return null;
  const likely = (chapter.test(title) || links.nextChapter.length > 0 || links.previous.length > 0)
    && (prose >= 2 || size >= 100);
  return { url: address, title: title || '当前页面', book, lines, promos, anchor, likely,
    atLatest: endsAtBook && !links.nextPage.length && !links.nextChapter.length,
    ...Object.fromEntries(Object.entries(links).map(([k,v]) => [k,v.length === 1 ? v[0] : ''])),
    conflict: links.nextPage.length > 1 || (!links.nextPage.length && links.nextChapter.length > 1) };
})(document, location.href)
