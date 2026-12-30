const {test} = require('node:test');
const assert = require('node:assert/strict');
const update = require('./update-strategy');
const {inputPatch} = update;
const catalog = {version:1, cities:[
    {id:'a', label:'A', mode:'page', sourceUrl:'https://example.com', selector:'#old'},
    {id:'b', label:'B', mode:'manual', sourceUrl:'https://example.org'}
]};

test('a patch only changes the selected city and increments the version', () => {
    const next = update(catalog, 'A (a)', {selector:'#new'});
    assert.equal(next.version, 2);
    assert.equal(next.cities[0].selector, '#new');
    assert.equal(catalog.cities[0].selector, '#old');
    assert.deepEqual(next.cities[1], catalog.cities[1]);
});
test('mode changes discard incompatible fields and additions preserve the original IDs', () => {
    const next = update(catalog, 'A (a)', {mode:'manual'});
    assert.deepEqual(next.cities[0], {id:'a', label:'A', mode:'manual', sourceUrl:'https://example.com'});
    const added = update(next, '其他', {id:'c', label:'C', mode:'manual', sourceUrl:'https://example.cn'});
    assert.deepEqual(added.cities.map(c => c.id), ['a','b','c']);
});
test('reject ambiguous targets and empty changes', () => {
    for (const change of [{id:'b'}, {}, {selector:'#old'}, [], null]) {
        assert.throws(() => update(catalog, 'A (a)', change));
    }
    assert.throws(() => update(catalog, '其他', {id:'../a'}));
});

test('the form accepts a plain URL, a choice or JSON and rejects conflicts', () => {
    assert.deepEqual(inputPatch({SOURCE_URL:' https://example.org/new.png ', MODE:'保持不变'}),
        {sourceUrl:'https://example.org/new.png'});
    assert.deepEqual(inputPatch({SELECTOR:'svg.map', MODE:'渲染地图 (render)', PATCH_JSON:'{"renderer":"svg"}'}),
        {mode:'render', selector:'svg.map', renderer:'svg'});
    assert.throws(() => inputPatch({MODE:'图片直链 (direct)', PATCH_JSON:'{"mode":"manual"}'}));
    assert.throws(() => inputPatch({PATCH_JSON:'[]'}));
    const next = update(catalog, 'A (a)', inputPatch({MODE:'图片直链 (direct)', SOURCE_URL:'https://example.org/a.jpg'}));
    assert.deepEqual(next.cities[0], {id:'a', label:'A', mode:'direct', sourceUrl:'https://example.org/a.jpg'});
});
