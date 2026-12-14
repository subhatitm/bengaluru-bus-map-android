const { test } = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');
function script(name, globals={}) {
  return vm.runInNewContext(readFileSync(join(__dirname,'../../../project/res/raw',name+'.js'),'utf8')+'\n;'+
    (name==='satellite'?'installSatellite':'departureSnapshot'), globals);
}
test('live vehicle telemetry with zero delay outranks a matching timetable, including across midnight',()=>{
  const normalize=script('departures');
  const fetched=Date.parse('2026-12-14T23:59:10+05:30');
  const row={at:'00:05', route:'258', towards:'Kempegowda Bus Station'};
  const data={system:'bengaluru',stop:{}, live:{buses:[{...row,delay_min:0}]},
    timetable:{departures:[row,{...row,at:'00:06'}]}};
  const result=normalize(data,fetched);
  assert.equal(result.rows.length,2);
  assert.equal(result.rows[0].live,true);
  assert.equal(result.rows[1].live,false);
  assert.equal(result.rows[0].eta,Date.parse('2026-12-15T00:05:00+05:30'));
  assert.throws(()=>normalize({system:'bengaluru',stop:{}},fetched));
  assert.throws(()=>normalize({...data,live:{buses:[{}]},timetable:{}},fetched));
});
test('late style loads and satellite responses cannot reinstall a removed overlay',()=>{
  let style,handler,click;
  const storage=new Map([['busmapSatellite','1']]);
  const el={dataset:{},classList:{toggle(){}},setAttribute(){},addEventListener:(e,cb)=>click=cb};
  const menu={querySelector:()=>null,insertBefore(){}};
  const install=script('satellite',{document:{getElementById:()=>menu,createElement:()=>el},
    localStorage:{getItem:key=>storage.get(key),setItem:(key,v)=>storage.set(key,v)}});
  const sources=new Set(['street']), layers=new Set(['street']);
  const map={isStyleLoaded:()=>!!style,getStyle:()=>style,on:(event,cb)=>handler=cb,getLayer:k=>layers.has(k),
    getSource:k=>sources.has(k),removeLayer:k=>layers.delete(k),removeSource:k=>sources.delete(k),
    addSource:k=>sources.add(k),addLayer:l=>layers.add(l.id)};
  install(map); click();
  style={layers:[{id:'street',type:'raster'}]}; handler();
  assert.deepEqual([...layers],['street']);
  click(); assert.equal(sources.size,2); assert.equal(layers.size,2);
  click(); handler(); assert.deepEqual([...layers],['street']); assert.deepEqual([...sources],['street']);
});
