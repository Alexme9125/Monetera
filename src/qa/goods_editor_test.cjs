// Run from the repository root with node --test src/qa/goods_editor_test.cjs
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const html = fs.readFileSync(path.join(__dirname, '../../docs/goods-editor.html'), 'utf8');
const scripts = [...html.matchAll(/<script[^>]*>([\s\S]*?)<\/script>/g)].map(m => m[1]);
const codec = new Function(scripts[0] + '\nreturn Codec;')();
const read = (obj, key, kind='goods') => codec.read(obj, kind, key);
const issues = (rows, kind='goods') => codec.validate(kind, {meta:{}, rows});
const errors = (rows, kind) => issues(rows, kind).filter(i => i.level === 'error');

test('offline editor contains only local logic and does not seed example data', () => {
    assert.equal(scripts.length, 2);
    assert.doesNotThrow(() => new Function(scripts.join('\n')));
    assert.doesNotMatch(html, /<(?:script|link|img|iframe)\b[^>]*\b(?:src|href)=|fetch\s*\(|XMLHttpRequest/i);
    for (const key of ['goods','rules']) {
        assert.deepEqual(JSON.parse(codec.output(key, {meta:{},rows:[]})), {replace:false,[key]:[]});
    }
});

test('preserves the long schema, metadata, removal rows, and nested unknown fields', () => {
    const source = {
        replace:false, _comment:'keep', metadata:{test:true}, goods:[
            {itemId:'example:salt', basePrice:3, optionalTag:'#c:dusts/salt', longTerm:true, weeklyLimit:32,
                isBuyableByVillage:true, isSellableByVillage:false, harvestSeasons:['ALL'],
                whenModLoaded:{example:{basePrice:5}}, extra:[{x:'<test>'}]},
            {id:'old:entry', remove:true}
        ]
    };
    const doc = codec.parse(JSON.stringify(source), 'rules');
    assert.equal(doc.kind,'goods');
    assert.deepEqual(JSON.parse(codec.output(doc.kind,doc)), source);
    assert.deepEqual(errors(doc.rows), []);
    const item = doc.rows[0];
    codec.update(item,'goods','price',7);
    codec.update(item,'goods','direction','both');
    codec.update(item,'goods','mod','compat');
    assert.equal(item.basePrice,7);
    assert.equal(item.isSellableByVillage,true);
    assert.equal(item.requiredModId,'compat');
    assert.ok(!('price' in item || 'direction' in item));
    assert.deepEqual(item.whenModLoaded, source.goods[0].whenModLoaded);
});

test('partial legacy flags remain readable after changing direction', () => {
    const item = {item:'example:salt',sellable:true,price:5};
    assert.equal(read(item,'direction'),'sell');
    codec.update(item,'goods','direction','buy');
    assert.equal(read(item,'direction'),'buy');
    assert.equal(item.sellable,false);
    assert.equal(item.isBuyableByVillage,true);
    assert.equal(read({tag:'#c:dusts/tin'},'direction','rules'),'buy');
    assert.equal(read({ruleId:'example:tin'},'id','rules'),'example:tin');
});

test('JSON arrays, single records, JSON lines and spreadsheet rows keep the correct destination', () => {
    const a = codec.parse('example:flour\t5\tbuy\t#c:flours/wheat\nexample:iron_ingot,6,both','goods');
    assert.deepEqual(a.rows[0], {item:'example:flour',price:5,direction:'buy',tag:'#c:flours/wheat'});
    const b = codec.parse('example:tin #c:ingots/tin 6 buy','rules');
    assert.deepEqual(b.rows[0],{id:'example:tin',tag:'#c:ingots/tin',price:6,direction:'buy'});
    const c = codec.parse(JSON.stringify(b.rows), 'goods');
    assert.equal(c.kind,'rules');
    assert.deepEqual(c.rows,b.rows);
    assert.deepEqual(codec.parse(JSON.stringify(a.rows[0]),'rules').rows,[a.rows[0]]);
    assert.deepEqual(codec.parse(a.rows.map(x => JSON.stringify(x)).join('\n'),'goods').rows,a.rows);
});

test('malformed input and metadata conflicts cannot silently discard existing data', () => {
    const existing = codec.parse('{"replace":false,"goods":[{"item":"example:a","price":1}]}','goods');
    const incoming = codec.parse('{"replace":true,"goods":[{"item":"example:b","price":7}]}','goods');
    for (const raw of ['{"goods":42}', '{"goods":[],"rules":[]}', '{"goods":[null]}',
        '{"goods":[{"price":1,"price":7}]}','{"goods":[{"item":"x:y","price":99999999999999999}]}',
        '[{"item":"x:y"},{"tag":"#c:ingots/tin"}]', '{"replace":1,"rules":[]}', '{"bad":', 'abc 42']) {
        assert.throws(() => codec.parse(raw,'goods'));
    }
    assert.throws(() => codec.merge(existing,incoming,false));
    assert.equal(existing.rows[0].item,'example:a');
    assert.equal(codec.merge(existing,incoming,true).rows[0].item,'example:b');
});

test('conflicting aliases, invalid directions, levels and impossible integer fields stop export', () => {
    const valid = {item:'example:flour',price:5,direction:'buy'};
    for (const bad of [{price:-1},{price:1.5},{item:'BadName'},{price:'5'},{price:4,basePrice:7},
        {direction:'wrong'},{sellable:true},{minLevel:4,maxLevel:1},{weeklyLimit:0},
        {industrialTierRequired:'TIER_8'},{longTerm:1},{baseMinQty:12,baseMaxQty:5},{seasons:'winter'}]) {
        assert.ok(errors([{...valid,...bad}]).length>0, JSON.stringify(bad));
    }
    assert.ok(errors([valid,valid]).length>0);
});

test('narrow common tags, vanilla wood and customized groups have distinct defaults', () => {
    for (const tag of ['#ingots/tin','#forge:flours/wheat','#c:foods/bread','#minecraft:logs',
        '#minecraft:planks','#minecraft:oak_logs','#example:fruit']) assert.equal(codec.compatible(tag),true,tag);
    for (const tag of ['#forge:ingots','#gems','#c:foods','#c:foods/meal','#c:tools/wrench',
        '#minecraft:tools','#c:dusts/tiny']) assert.equal(codec.compatible(tag),false,tag);
    const rules=[{tag:'#c:ingots',price:5,weeklyLimit:30,longTerm:true}];
    assert.equal(errors(rules,'rules').length,0);
    assert.ok(issues(rules,'rules').some(e=>e.level==='warn'));
});

test('same-item and 9-to-1 inversion checks are advisory in both directions', () => {
    const row=(id,item,price,direction)=>({id:'example:'+id,item:'example:'+item,price,direction});
    for (const pair of [
        [row('a','iron_ingot',6,'sell'),row('b','iron_ingot',9,'buy')],
        [row('a','tin_nugget',2,'sell'),row('b','tin_ingot',27,'buy')],
        [row('a','tin_block',12,'sell'),row('b','tin_ingot',2,'buy')]
    ]) {
        assert.ok(issues(pair).some(e=>e.message.includes('倒挂')));
        assert.deepEqual(errors(pair),[]);
    }
    const tags=[{id:'example:a',tag:'#forge:ingots/tin',price:3,direction:'sell'},
        {id:'example:b',tag:'#c:ingots/tin',price:6,direction:'buy'}];
    assert.ok(issues(tags,'rules').some(e=>e.message.includes('倒挂')));
});

test('legacy defaults and both forms of a removal directive survive a round trip', () => {
    const source = {replace:false, goods:[{itemId:'example:flour'},{ruleId:'example:obsolete',disabled:true}]};
    const d = codec.parse(JSON.stringify(source), 'goods');
    assert.deepEqual(errors(d.rows), []);
    assert.ok(issues(d.rows).some(x=>x.message.includes('10 UC')));
    assert.equal(read(d.rows[1],'id'),'example:obsolete');
    assert.deepEqual(JSON.parse(codec.output('goods',d)),source);
    assert.ok(errors([{item:'example:flour',direction:'buy'}]).some(x=>x.field==='price'));
});
