const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const script = fs.readFileSync(path.join(__dirname, '../../main/assets/find-map.js'), 'utf8');
const catalog = JSON.parse(fs.readFileSync(path.join(__dirname, '../../main/assets/map-strategies-v2.json'), 'utf8'));
function node(properties, selectors = {}) {
    return Object.assign({children: [], getAttribute: () => null,
        querySelector: s => (selectors[s] || [])[0] || null,
        querySelectorAll: s => selectors[s] || []}, properties);
}
function find(config, selectors, extra = {}) {
    const document = node({}, selectors);
    document.createElement = () => ({ href: '' });
    return vm.runInNewContext(script.replace('__CONFIG__', () => JSON.stringify(config)),
        {document, location: {pathname: '/channels/19.html'}, ...extra});
}
function image(src) { return node({src, parentNode: node({tagName: 'DIV'})}); }
let checks = 0;
function check(value, expected) { assert.equal(JSON.stringify(value), JSON.stringify(expected)); checks++; }
// Live rules can change on GitHub without a JavaScript release. Keep regression
// fixtures for previous website layouts separate from current catalog checks.
for (const city of catalog.cities) {
    check(find(city, {}), null);
    if (city.backup) check(find(city.backup, {}), null);
}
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

// The first content image can be wrapped in an unrelated link. Do not pick a timetable instead.
const changsha = {mode:'page', selector:'.xwyyt img', imageSource:'first'};
const wrapped = node({src:'map.png', parentNode:{tagName:'A',href:'wrong.jpg'}});
check(find(changsha, {'.xwyyt img':[wrapped, image('timetable.png')]}), {type:'download',url:'map.png'});
check(find(changsha, {'.xwyyt img':[image('data:image/png;base64,...'),image('timetable.png')]}), null);
const qingdao = {mode:'direct', selector:'#viewer > img'};
check(find(qingdao, {'#viewer > img':[wrapped], img:[image('line1.png')]}), {type:'download',url:'map.png'});
check(find({mode:'direct'}, {img:[wrapped]}), null);

const jinan = {mode:'article', articles:'h2 a', keywords:'线路图,线网图', selector:'.show_text img', imageSource:'first'};
const headlines = [
    {textContent:'停运通知',href:'notice',parentNode:{textContent:'2026-12-31'}},
    {textContent:'地铁线网图',href:'previous',parentNode:{textContent:'2025-9-9'}},
    {textContent:'运营线路图及首末班车时刻表',href:'current',parentNode:{parentNode:{textContent:'2026年12月5日'}}}
];
check(find(jinan, {'h2 a':headlines}), {type:'navigate',url:'current'});
check(find(jinan, {'h2 a':headlines.slice(0,1),img:[image('ad.jpg')]}), null);
check(find(jinan, {'.show_text img':[wrapped,image('hours.png')]}), {type:'download',url:'map.png'});
check(find(jinan, {'.show_text img':[image(''),image('hours.png')]}), null);
check(find(jinan, {'h2 a':headlines,'.show_text img':[wrapped]}, {location:{href:'current'}}),
    {type:'download', url:'map.png'});

const alternative = {mode:'embedded', readySelector:'svg#subway-svg text', exportButton:'#subway_download'};
const roleButton = node({tagName:'DIV',textContent:'下载',getAttribute:k => k==='role'?'button':null});
check(find(alternative, {'#subway_download':[roleButton]}), null);
check(find(alternative, {'#subway_download':[roleButton],'svg#subway-svg text':[{}]}),
    {type:'export',selector:'#subway_download'});
check(find(alternative, {'#subway_download':[node({tagName:'DIV',textContent:'下载'})],'svg#subway-svg text':[{}]}), null);
check(find(alternative, {'#subway_download':[node({tagName:'BUTTON',textContent:'登录'})],'svg#subway-svg text':[{}]}), null);
// Keep the older network heuristic covered. The current Changchun rule uses real DOM tests.
const network = {mode:'page', selector:'img', imageSource:'network'};
const large = (src,props={}) => node({src,naturalWidth:2500,naturalHeight:1800,...props});
const unrelated = [large('banner.jpg'),large('news.jpg'),large('logo.jpg'),large('ad.jpg',{alt:'海报'}),image('icon.png')];
check(find(network, {img:unrelated}), null);
check(find(network, {img:[...unrelated,large('a.jpg'),large('b.jpg')]}), null);
check(find(network, {img:[...unrelated,large('a.jpg'),large('a.jpg')]}), {type:'download',url:'a.jpg'});
check(find(network, {img:[large('a.jpg'),node({src:'b.jpg',complete:false})]}), null);
check(find(network, {img:[...unrelated,large('a.jpg'),node({src:'b.jpg',alt:'长春轨道交通线网图'})]}),
    {type:'download',url:'b.jpg'});
check(find(network, {img:[large('a.jpg'),node({src:'c.jpg',parentNode:{textContent:'线路图'}})]}),
    {type:'download',url:'c.jpg'});
check(find(network, {img:[node({src:'thumb.jpg',getAttribute:a=>a==='data-original'?'xlt.png':null})]}),
    {type:'download',url:'xlt.png'});

const dalian = {mode:'render', renderer:'svg', selector:'svg#zoomable', frame:'iframe#ditie', readySelector:'text'};
const svg = {children:[{}],getBoundingClientRect:()=>({width:750})};
check(find(dalian, {'iframe#ditie':[{src:'https://example.org/map/#/'}]}), {type:'navigate',url:'https://example.org/map/#/'});
check(find(dalian, {'svg#zoomable':[node(svg)]}), null);
check(find(dalian, {'svg#zoomable':[node(svg, {text:[{}]})]}), {type:'capture',selector:'svg#zoomable'});
const shenyang = {mode:'render', renderer:'canvas', menuText:'行程查询', menuSelector:'nav a',
    frame:'iframe.trip', selector:'.canvas-container > canvas'};
let clicks=0;
const menu = (textContent, href) => node({textContent, tagName:'A', getAttribute:()=>href,click:()=>{clicks++;}});
const menuDocument = node({}, {'nav a':[menu('其他栏目','#'),menu('行程查询','javascript:unrelated()'),
    menu(' 行程查询 ','javascript:void(0);')]});
check(find(shenyang, {}, {document:menuDocument}), null);
check(find(shenyang, {}, {document:menuDocument}), null);
check(clicks, 1);
check(find(shenyang, {'iframe.trip':[{src:'trip.html'}]}), {type:'navigate',url:'trip.html'});
check(find(shenyang, {[shenyang.selector]:[node({tagName:'CANVAS',getBoundingClientRect:()=>({width:1080})})]}),
    {type:'capture',selector:shenyang.selector});
const fuzhou = {mode:'render', renderer:'labels', selector:'.mid-2', labels:'.label-text'};
check(find(fuzhou, {'.mid-2':[node({})]}), null);
check(find(fuzhou, {'.mid-2':[node({}, {'.label-text':[{}]})]}), {type:'capture',selector:'.mid-2'});
console.log(`City extraction: ${checks} checks passed`);
