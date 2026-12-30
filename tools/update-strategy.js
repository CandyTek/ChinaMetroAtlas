// GitHub Actions passes the selected city and its JSON change as data, never shell code.
const fs = require('node:fs');
const path = require('node:path');
const {isDeepStrictEqual} = require('node:util');

function inputPatch(env) {
    const patch = JSON.parse(env.PATCH_JSON?.trim() || '{}');
    if (!patch || typeof patch !== 'object' || Array.isArray(patch)) throw Error('请填写一个 JSON 对象');
    const mode = /\(([a-z]+)\)$/.exec(env.MODE || '');
    const form = {mode: mode?.[1], sourceUrl: env.SOURCE_URL?.trim(), selector: env.SELECTOR?.trim()};
    for (const [key, value] of Object.entries(form)) {
        if (!value) continue;
        if (Object.hasOwn(patch, key) && patch[key] !== value) throw Error(key + ' 与表单中的值冲突');
        patch[key] = value;
    }
    return patch;
}

function update(catalog, selection, patch) {
    if (!patch || typeof patch !== 'object' || Array.isArray(patch)) throw Error('请填写一个 JSON 对象');
    const selected = /\(([a-z][a-z0-9_]{0,31})\)$/.exec(selection);
    const id = selected ? selected[1] : patch.id;
    if (typeof id !== 'string' || !/^[a-z][a-z0-9_]{0,31}$/.test(id)) throw Error('需要合法的城市 id');
    if (Object.hasOwn(patch, 'id') && patch.id !== id) throw Error('不能修改所选城市的 id');
    const index = catalog.cities.findIndex(c => c.id === id);
    if (selected && index < 0) throw Error('所选城市不存在');
    const old = catalog.cities[index];
    // Changing modes starts with common fields, so stale site-specific selectors cannot survive.
    const base = old && patch.mode && patch.mode !== old.mode
        ? {id, label: old.label, sourceUrl: old.sourceUrl, ...(old.homeUrl && {homeUrl: old.homeUrl})} : old;
    const city = {...base, ...patch, id};
    for (const key of Object.keys(city)) if (city[key] === null) delete city[key];
    if (isDeepStrictEqual(old, city)) throw Error('规则没有变化');
    const cities = catalog.cities.slice();
    cities[index < 0 ? cities.length : index] = city;
    return {...catalog, version: catalog.version + 1, cities};
}

if (require.main === module) {
    const file = path.join(__dirname, '../sample/src/main/assets/map-strategies.json');
    const before = JSON.parse(fs.readFileSync(file, 'utf8'));
    const after = update(before, process.env.CITY, inputPatch(process.env));
    fs.writeFileSync(file, JSON.stringify(after, null, 2) + '\n');
    console.log('规则版本', before.version, '→', after.version);
}

module.exports = update;
module.exports.inputPatch = inputPatch;
