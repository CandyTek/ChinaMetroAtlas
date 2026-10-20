const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const script = fs.readFileSync(path.join(__dirname, '../../main/assets/find-map.js'), 'utf8');
function node(properties, selectors = {}) {
    return Object.assign({children: [], getAttribute: () => null,
        querySelector: s => (selectors[s] || [])[0] || null,
        querySelectorAll: s => selectors[s] || []}, properties);
}
function find(id, selectors, extra = {}, selector = '') {
    const document = node({}, selectors);
    document.createElement = () => ({ href: '' });
    return vm.runInNewContext(script.replace('__CONFIG__', JSON.stringify({id, selector})),
        {document, location: {pathname: '/channels/19.html'}, ...extra});
}
function image(src) { return node({src, parentNode: node({tagName: 'DIV'})}); }
let checks = 0;
function check(value, expected) { assert.equal(JSON.stringify(value), JSON.stringify(expected)); checks++; }
check(find('guangzhou', {}), null);
const section = node({}, {'.section_title': [{textContent: '广州地铁线网示意图'}],
    'a.lnk_dl[href]': [{href: 'full-map.png'}]});
check(find('guangzhou', {'.section': [section]}), {type:'download',url:'full-map.png'});
for (const [city, selector] of [['shenzhen','.tablenews img, .viewer_R img'], ['beijing','#xlthtml img, .docs-pictures img'],
    ['chengdu','.lineMap img'], ['chongqing','img.line-main-image'], ['xian','#bigImg']]) {
    check(find(city, {[selector]: [image(city + '.png')]}), {type:'download',url:city+'.png'});
}
check(find('chongqing', {'img.line-main-image':[image('route-map.png')],
    '.hero-slide img[alt*="线网"]':[image('poster.jpg')],
    'img.line-main-image, .hero-slide img[alt*="线网"]':[image('poster.jpg'),image('route-map.png')]}),
    {type:'download',url:'route-map.png'});
check(find('chongqing', {'.hero-slide img[alt*="线网"]':[image('poster.jpg')]}), null);
const article = (date, href) => ({href, parentNode: {textContent: date}});
check(find('tianjin', {'.rcyj li a[href*="/contents/19/"]': [article('2025-02-01','old.html'), article('2026-10-01','new.html'), article('2024-01-01','older.html')]}),
    {type:'navigate',url:'new.html'});
check(find('tianjin', {'.document-content img':[image('latest.png')]}), {type:'download',url:'latest.png'});
check(find('wuhan', {'[id]':[{__vue__:{$children:[{metroLineDownloadUrl:'wuhan.png'}]}}]}), {type:'download',url:'wuhan.png'});
check(find('wuhan', {'iframe[src*="index-subway-line"]':[{src:'frame.html'}]}), {type:'navigate',url:'frame.html'});
for (const [city,selector] of [['hangzhou','svg.subway-content'], ['zhengzhou','div#station-ele'], ['ningbo','div.mian.por']]) {
    check(find(city,{[selector]:[node({children:[{}],getBoundingClientRect:()=>({width:1000})})]}, {}, selector), {type:'capture',selector});
}
check(find('hefei', {}), null);
check(find('hangzhou', {'iframe[src*="subway"], iframe[src*="map"], iframe[src*="line"]':[{src:'https://www.hzmetro.com/subway-map.html'}]}, {}, 'svg.subway-content'),
    {type:'navigate',url:'https://www.hzmetro.com/subway-map.html'});
console.log(`City extraction: ${checks} checks passed`);
