// Run with Node 20+ and a local Chromium installation. No network or npm packages required.
import {readFileSync,writeFileSync,mkdirSync,existsSync} from 'node:fs'
import {resolve} from 'node:path'
import {pathToFileURL} from 'node:url'
import {execFileSync} from 'node:child_process'
import assert from 'node:assert/strict'

const browser = [process.env.CHROME, 'C:/Program Files/Google/Chrome/Application/chrome.exe',
    'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe','/usr/bin/chromium'].find(p=>p && existsSync(p))
assert(browser,'Set CHROME to the Chromium executable')
const assets='app/src/commonMain/assets/'
const script=readFileSync(assets+'extract.js','utf8').trim().replace('(document, location.href)','(document, "https://demo.invalid/leaf/1")')
const fixtures = ['1','2','3','4','index'].map(id=>readFileSync(assets+'sample/'+id+'.html','utf8'))
const body='<p>暮色已近，渡口上站着一个人。他把信装进了口袋，抬起头来。</p><p>“我说的是广告，并不是书里的那个人。”他说。</p>'
fixtures.push(
    '<h1>第一回</h1><main>'+body+'<pre>江河万里\n落日归舟</pre><a href="/leaf/2">下一回▶</a></main>',
    '<h1>第一章</h1><div class="paywall">'+body+'</div>',
    '<h1>第一章</h1><article>'+body+'<p hidden>不可见内容</p><nav><a href="/leaf/2">下一章</a><a href="/leaf/3">下一章</a></nav></article>',
    '<h1>第一章</h1><article id="story"></article><script>document.getElementById("story").innerHTML='+JSON.stringify(body)+'</script>',
    '<h1>第一章</h1><div style="display:none"><input type=password><article>'+body.repeat(12)+'</article></div><article>'+body+'<p>“请收藏本站网址”，这是那张纸上的原话。</p></article>',
    '<h1>第十二回</h1><div id="content">第一句，月亮升起来了。<br>第二句，雨落在河面上。<br>第三句，江面上空空如也。</div><a href="javascript:void(0)">下一回</a>',
    '<h1>第三章</h1><article>'+body+'<p>请先登录后阅读</p></article>'
)
// A common reader template repeats the next label over the previous link.
function dualBar(previous, next) {
    const index = '/novel/'
    return '<ol class="breadcrumb"><li><a href="/">站名</a></li><li><a href="/novel/">渡口来信</a></li></ol>'+
        '<h1>第二章</h1><div class="readpage"><a rel="prev" href="'+previous+'">下一章</a>'+
        '<a rel="index" href="'+index+'">目录</a><a rel="next" href="'+next+'">下一章</a></div>'+
        '<div class="content"><div id="chapter">'+body+'</div></div>'+
        '<div class="readpage"><a rel="prev" href="'+previous+'">上一章</a>'+
        '<a rel="index" href="'+index+'">目录</a><a rel="next" href="https://demo.invalid'+next+'">下一章</a></div>'
}
fixtures.push(dualBar('/novel/','/novel/b.html'),dualBar('/novel/a.html','/novel/c.html'),
    dualBar('/novel/b.html','/novel/'),
    dualBar('/novel/a.html','/novel/c.html')+'<a rel="next" href="/novel/d.html">下一章</a>',
    '<h1>第一章</h1><article>'+body+'</article><a rel="next" href="/novel/p2">下一页</a><a href="/novel/c">下一章</a>')
fixtures.push('<title>渡口来信_第68章_书站</title><p class="style_h1">第68章 归来(2/2)</p>'+
    '<div class="text_info"><i class="iconshu"></i><a href="/b/203/">渡口来信</a></div>'+
    '<article id="article">'+body+'</article><a href="/b/203/">章节目录</a>'+
    '<a id="next_url" href="/b/203/145320.html">下一章<i></i></a>')
const mobile='https://m.biqvge99.cc/book/12588526/'
const parts=['607176078_2','607176078_3','607176078_4','607063350']
for(const next of parts.slice(1)) {
    fixtures.push('<span class="title">第一百七十七章 渡口_渡口来信</span>'+
        '<div id="chaptercontent">'+body+'<br>（本章未完，请翻页）<p class="readinline">加入书签</p></div>'+
        '<a href="/book/12588526/">目录</a><a id="pb_next" href="/book/12588526/'+next+'.html">下一章</a>')
}
const xsw='https://m.xsw.tw/1742854/'
const xswStart=fixtures.length
const xswBar=next=>'<a id="pb_prev" href="/1742854/255023298.html">上一章</a>'+
    '<a id="pb_mulu" href="/1742854/page-1.html">目錄</a>'+
    '<a id="pb_next" href="/1742854/'+next+'">下一章</a>'
for(const next of ['255023301.html','']) {
    const links=xswBar(next)
    fixtures.push('<h1 id="_52mb_h1">星辰大道</h1><div class="content">'+links+
        '<div id="nr_title">第一千零三十章 觀星俱樂部</div><div id="nr1">'+body+'</div>'+
        links+'<div class="recommend">'+body.repeat(10)+'</div></div>')
}
fixtures.push('<h1>星辰大道</h1><p>最新章節預覽</p>'+body.repeat(3))
mkdirSync('.tools',{recursive:true})
const file=resolve('.tools/extract-test.html')
const html=fixtures.map((s,i)=>{
    const url=i>=xswStart ? xsw+(i===xswStart?'255023299':'255023301')+'.html' : mobile+parts[i-18]+'.html'
    const run=i<18 ? script : script.replace('https://demo.invalid/leaf/1',url)
    return '<iframe srcdoc="'+(s+'<script>document.currentScript.remove();parent.results['+i+']='+run+'</script>').replaceAll('&','&amp;').replaceAll('"','&quot;')+'"></iframe>'
}).join('')
writeFileSync(file,'<!doctype html><meta charset=utf-8><script>var results=[];onload=()=>document.body.textContent=encodeURIComponent(JSON.stringify(results))</script><body>'+html)
const output=execFileSync(browser,['--headless','--disable-background-networking','--disable-gpu',
  '--user-data-dir='+resolve('.tools/test-browser'),'--dump-dom',pathToFileURL(file).href],{encoding:'utf8',timeout:30000,windowsHide:true})
const results=JSON.parse(decodeURIComponent(output.match(/<body>([^<]+)<\/body>/)[1]))
assert.equal(results.length,fixtures.length)
for (const p of results.slice(0,4)) {
    assert(p.likely)
    assert.equal(p.book,'渡口来信')
    assert.equal(p.lines.length,9,JSON.stringify(p.lines))
    assert.equal(p.promos.length,1)
    assert(!p.lines.join('').includes('示例广告'))
}
assert(results[0].nextPage.endsWith('/2') && results[0].nextChapter.endsWith('/3'))
assert.equal(results[3].nextChapter,'')
assert.equal(results[4],null)
assert(results[5].lines.includes('江河万里') && results[5].nextChapter.endsWith('/2'))
assert.equal(results[5].promos.length,0)
assert.equal(results[6],null)
assert(results[7].conflict && !results[7].lines.includes('不可见内容'))
assert(results[8].likely)
assert.equal(results[9].lines.length,3)
assert.equal(results[9].promos.length,0)
assert.equal(results[10].lines.length,3)
assert.equal(results[10].nextChapter,'')
assert.equal(results[11],null)
const [first,middle,last,ambiguous,paged]=results.slice(12)
assert.equal(first.previous,'')
assert.equal(first.nextChapter,'https://demo.invalid/novel/b.html')
assert.equal(middle.previous,'https://demo.invalid/novel/a.html')
assert.equal(middle.nextChapter,'https://demo.invalid/novel/c.html')
assert.equal(middle.book,'渡口来信')
assert.equal(middle.conflict,false)
assert.equal(last.nextChapter,'')
assert.equal(ambiguous.conflict,true)
assert.equal(ambiguous.nextChapter,'')
assert.equal(paged.nextPage,'https://demo.invalid/novel/p2')
assert.equal(paged.nextChapter,'https://demo.invalid/novel/c')
assert.equal(results[17].title,'第68章 归来(2/2)')
assert.equal(results[17].book,'渡口来信')
assert.equal(results[17].nextChapter,'https://demo.invalid/b/203/145320.html')
for(const [i,p] of results.slice(18,xswStart).entries()) {
    assert.equal(p.book,'渡口来信')
    assert.equal(p.title,'第一百七十七章 渡口')
    assert.equal(p.lines.length,2)
    assert.equal(p.nextPage,i<2 ? mobile+parts[i+1]+'.html':'')
    assert.equal(p.nextChapter,i===2 ? mobile+parts[3]+'.html':'')
}
const [prior,latest,empty]=results.slice(xswStart)
assert.equal(prior.nextChapter,xsw+'255023301.html')
assert.equal(prior.atLatest,false)
assert.equal(latest.title,'第一千零三十章 觀星俱樂部')
assert.equal(latest.book,'星辰大道')
assert.equal(latest.lines.length,2)
assert.equal(latest.nextChapter,'')
assert.equal(latest.atLatest,true)
assert.equal(latest.toc,xsw+'page-1.html')
assert.equal(empty,null)
console.log('PASS: '+results.length+' browser fixtures')
