const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const script = fs.readFileSync(path.join(__dirname, '../../main/assets/find-map.js'), 'utf8');
const catalog = JSON.parse(fs.readFileSync(path.join(__dirname, '../../main/assets/map-strategies.json'), 'utf8'));
function node(properties, selectors = {}) {
    return Object.assign({children: [], getAttribute: () => null,
        querySelector: s => (selectors[s] || [])[0] || null,
        querySelectorAll: s => selectors[s] || []}, properties);
}
function find(config, selectors, extra = {}) {
    const document = node({}, selectors);
    document.createElement = () => ({ href: '' });
    return vm.runInNewContext(script.replace('__CONFIG__', JSON.stringify(config)),
        {document, location: {pathname: '/channels/19.html'}, ...extra});
}
function image(src) { return node({src, parentNode: node({tagName: 'DIV'})}); }
let checks = 0;
function check(value, expected) { assert.equal(JSON.stringify(value), JSON.stringify(expected)); checks++; }
// Live rules can change on GitHub without a JavaScript release. Keep regression
// fixtures for previous website layouts separate from current catalog checks.
for (const city of catalog.cities) check(find(city, {}), null);
const guangzhou = {mode:'page', section:'.section', heading:'.section_title', keywords:'线网,线路',
    link:'a.lnk_dl[href]', selector:'img'};
const chongqing = {mode:'page', selector:'img.line-main-image'};
const tianjin = {mode:'article', articles:'.rcyj li a[href*="/contents/19/"]', selector:'.document-content img'};
const wuhan = {mode:'embedded', frame:'iframe[src*="whrtMap"], iframe[src*="index-subway-line"]',
    property:'metroLineDownloadUrl', exportButton:'.map-download button'};
const hangzhou = {mode:'render', selector:'svg.subway-content',
    frame:'iframe[src*="subway"], iframe[src*="map"], iframe[src*="line"]'};
check(find(guangzhou, {}), null);
const section = node({}, {'.section_title': [{textContent: '广州地铁线网示意图'}],
    'a.lnk_dl[href]': [{href: 'full-map.png'}]});
check(find(guangzhou, {'.section': [section]}), {type:'download',url:'full-map.png'});
for (const [city, selector] of [['shenzhen','.tablenews img, .viewer_R img'], ['beijing','#xlthtml img, .docs-pictures img'],
    ['chengdu','.lineMap img'], ['chongqing','img.line-main-image'], ['xian','#bigImg']]) {
    check(find({mode: city === 'xian' ? 'api' : 'page', selector}, {[selector]: [image(city + '.png')]}), {type:'download',url:city+'.png'});
}
check(find(chongqing, {'img.line-main-image':[image('route-map.png')],
    '.hero-slide img[alt*="线网"]':[image('poster.jpg')],
    'img.line-main-image, .hero-slide img[alt*="线网"]':[image('poster.jpg'),image('route-map.png')]}),
    {type:'download',url:'route-map.png'});
check(find(chongqing, {'.hero-slide img[alt*="线网"]':[image('poster.jpg')]}), null);
const article = (date, href) => ({href, parentNode: {textContent: date}});
check(find(tianjin, {'.rcyj li a[href*="/contents/19/"]': [article('2025-02-01','old.html'), article('2026-10-01','new.html'), article('2024-01-01','older.html')]}),
    {type:'navigate',url:'new.html'});
check(find(tianjin, {'.document-content img':[image('latest.png')]}), {type:'download',url:'latest.png'});
check(find(wuhan, {'[id]':[{__vue__:{$children:[{metroLineDownloadUrl:'wuhan.png'}]}}]}), {type:'download',url:'wuhan.png'});
check(find(wuhan, {'iframe[src*="whrtMap"], iframe[src*="index-subway-line"]':[{src:'frame.html'}]}), {type:'navigate',url:'frame.html'});
check(find(wuhan, {'.map-download button':[node({tagName:'BUTTON',title:'下载完整线网图 PNG'})]}), {type:'export',selector:'.map-download button'});
check(find(wuhan, {'.map-download button':[node({tagName:'BUTTON',title:'下载完整线网图 PNG',disabled:true})]}), null);
for (const selector of ['svg.subway-content', 'div#station-ele', 'div.mian.por']) {
    check(find({mode:"render",selector},{[selector]:[node({children:[{}],getBoundingClientRect:()=>({width:1000})})]}), {type:'capture',selector});
}
check(find({mode:'manual', selector:'img'}, {img:[image('manual.png')]}), null);
check(find(hangzhou, {'iframe[src*="subway"], iframe[src*="map"], iframe[src*="line"]':[{src:'https://www.hzmetro.com/subway-map.html'}]}),
    {type:'navigate',url:'https://www.hzmetro.com/subway-map.html'});
check(find({mode:'page', selector:'.different img'}, {'.different img':[image('v2.png')]}), {type:'download',url:'v2.png'});
check(find({mode:'embedded', property:'latest'}, {'[id]':[{__vue__:{latest:'v2.png'}}]}), {type:'download',url:'v2.png'});
check(find({mode:'article', articles:'article a', selector:'img'}, {'article a':[
    article('2026年1月1日','earlier'),article('2026/12/4','latest'),article('2026-2-01','old')
]}), {type:'navigate',url:'latest'});
console.log(`City extraction: ${checks} checks passed`);
