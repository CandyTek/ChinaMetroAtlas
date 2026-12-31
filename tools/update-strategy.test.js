const {test} = require('node:test');
const assert = require('node:assert/strict');
const update = require('./update-strategy');
const {inputPatch} = update;
const catalog = {version:1, cities:[
    {id:'a', label:'A', mileageKm:415, mode:'page', sourceUrl:'https://example.com', selector:'#old'},
    {id:'b', label:'B', mileageKm:217, mode:'manual', sourceUrl:'https://example.org'}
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
    assert.deepEqual(next.cities[0], {id:'a', label:'A', mileageKm:415, mode:'manual', sourceUrl:'https://example.com'});
    const added = update(next, '其他', {id:'c', label:'C', mileageKm:202, mode:'manual', sourceUrl:'https://example.cn'});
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
    assert.deepEqual(next.cities[0], {id:'a', label:'A', mileageKm:415, mode:'direct', sourceUrl:'https://example.org/a.jpg'});
});

test('mileage changes reorder cities and ties keep the published order', () => {
    const next = update(catalog, 'B (b)', inputPatch({MILEAGE_KM:' 935 '}));
    assert.deepEqual(next.cities.map(c => c.id), ['b','a']);
    assert.equal(next.cities[0].mileageKm, 935);
    const tied = update(next, 'B (b)', {mileageKm:415});
    assert.deepEqual(tied.cities.map(c => c.id), ['b','a']);
    const added = update(tied, '其他', {id:'c', label:'C', mileageKm:901,
        mode:'pdf', sourceUrl:'https://example.com/map.pdf'});
    assert.deepEqual(added.cities.map(c => c.id), ['c','b','a']);
    assert.deepEqual(catalog.cities.map(c => c.mileageKm), [415,217]);
});

test('mileage must be a positive integer and agree with the form', () => {
    assert.deepEqual(inputPatch({MILEAGE_KM:'  '}), {});
    assert.deepEqual(inputPatch({MILEAGE_KM:'241',MODE:'PDF 转 WebP (pdf)'}), {mode:'pdf',mileageKm:241});
    for (const invalid of ['0', '-1', '+5', '2.5', '100001', '1e3', '23公里']) {
        assert.throws(() => inputPatch({MILEAGE_KM:invalid}));
    }
    for (const invalid of [0,-9,1.5,100001,'400',null]) {
        assert.throws(() => update(catalog, 'A (a)', {mileageKm:invalid}));
    }
    assert.throws(() => inputPatch({MILEAGE_KM:'305', PATCH_JSON:'{"mileageKm":306}'}));
    assert.throws(() => update(catalog, '其他', {id:'c', label:'C', mode:'manual', sourceUrl:'https://example.cn'}));
});

test('an optional backup survives mileage changes and can be removed independently', () => {
    const backup = {provider:'地图服务',mode:'embedded',sourceUrl:'https://example.org/map',exportButton:'#download'};
    const next = update(catalog, 'A (a)', {backup});
    const moved = update(next, 'A (a)', {mileageKm:202});
    assert.deepEqual(moved.cities[1].backup, backup);
    const removed = update(moved, 'A (a)', {backup:null});
    assert.equal(removed.cities[1].backup, undefined);
    assert.equal(removed.cities[1].selector, '#old');
    assert.equal(removed.cities[1].mileageKm, 202);
});
