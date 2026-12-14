// Run from any directory with node --test src/test/js/map_tracking.test.cjs.
const { test } = require('node:test');
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { join } = require('node:path');
const vm = require('node:vm');
const script = readFileSync(join(__dirname, '../../../project/res/raw/map_tracking.js'), 'utf8');

class Element {
  dataset = {}; style = {}; events = {}; firstChild = {style:{}};
  addEventListener(event, callback) { this.events[event] = callback; }
  removeEventListener(event) { delete this.events[event]; }
  setAttribute() {}
  children = [];
  appendChild(e) { this.children.push(e); }
  click() { this.events.click({preventDefault(){}, stopImmediatePropagation(){}}); }
}
function fixture() {
  const win = new Element(), button = new Element(), container = new Element();
  const events = {}, messages = [];
  let pose = {lng:0, lat:0, bearing:0, pitch:0, zoom:12}, completion, visible = 0;
  const map = {
    getContainer:()=>container, getCenter:()=>pose, getBearing:()=>pose.bearing, getZoom:()=>pose.zoom,
    on:(event,fn)=>{events[event]=fn;}, once:(event,fn)=>{completion=fn;},
    stop(){ if(completion) this.finish(); }, isMoving:()=>!!completion,
    jumpTo(opts) {
      if(opts.center) [pose.lng,pose.lat] = opts.center;
      for (const prop of ['bearing','pitch','zoom']) if(prop in opts) pose[prop]=opts[prop];
    },
    easeTo(opts) { this.jumpTo(opts); },
    finish() { const fn=completion; completion=null; fn?.(); }
  };
  let point;
  class Marker {
    constructor(opts) { point = opts.element; }
    setLngLat() { return this; }
    addTo() { visible++; return this; }
    remove() { visible--; }
  }
  Object.assign(win, {top:win, map, BUSMAP:{geo:{}}});
  const document={head:new Element(), createElement:()=>new Element(), getElementById:()=>button};
  vm.runInNewContext(script,{performance:{now:()=>0},installSatellite(){},installDepartures(){return ()=>{}},window:win,document,location:{origin:'https://maps.reclaim.city'},maplibregl:{Marker}});
  const port={postMessage:value=>messages.push(value)};
  win.events.message({data:'android-map-tracking',ports:[port]});
  const send=(type,data={})=>port.onmessage({data:JSON.stringify({type,...data})});
  const fix=(heading=null,lon=77,fixElapsedMs=1000,weakSignal=false)=>send('fix',{lat:13,lon,radiusScale:.0001,accuracy:12,heading,fixTime:5000+fixElapsedMs,fixElapsedMs,weakSignal});
  return {button,map,events,messages,send,fix,pose,visible:()=>visible,point:()=>point,
    status:container.children.find(e=>e.className === "track-status"),geo:win.BUSMAP.geo};
}
test('tap waits for a fix and for the centering animation, then toggles compass and north',()=>{
  const f=fixture();
  f.send('sensor'); f.button.click();
  assert.ok(f.messages.includes('locate'));
  f.fix(); assert.equal(f.button.dataset.track,'idle');
  f.map.finish(); assert.equal(f.button.dataset.track,'centered');
  assert.equal(f.pose.zoom,17); f.button.click(); f.map.finish(); f.fix(42);
  assert.deepEqual([f.button.dataset.track,f.pose.pitch,f.pose.bearing],['compass',45,42]);
  f.button.click(); f.map.finish();
  assert.deepEqual([f.button.dataset.track,f.pose.pitch,f.pose.bearing],['centered',0,0]);
});
test('manual gestures release a pending camera lock and future updates only move the dot',()=>{
  for (const kind of ['dragstart','zoomstart']) {
    const f=fixture(); f.button.click(); f.fix(); f.events[kind]({originalEvent:{}});
    f.map.finish(); f.fix(0,78);
    assert.equal(f.button.dataset.track,'idle'); assert.equal(f.pose.lng,77); assert.equal(f.visible(),1);
  }
});
test('GPS off removes the marker; refusing keeps idle; enabling centers a newly supplied fix',()=>{
  const f=fixture(); f.fix();
  assert.equal(f.visible(),1); assert.equal(f.button.dataset.track,'centered');
  f.send('reset'); f.send('unavailable'); assert.equal(f.visible(),0); assert.equal(f.button.dataset.track,'idle');
  f.send('reset'); f.fix(null,78);
  assert.equal(f.visible(),1); assert.equal(f.pose.lng,78); assert.equal(f.button.dataset.track,'centered');
});
test('heading frames preserve hardware time and stale styling until a new accurate fix',()=>{
  const f=fixture();
  f.send('clock',{now:1000});
  f.send('acquiring');
  assert.equal(f.status.textContent,'Finding your location…');
  f.fix(); assert.equal(f.status.hidden,true);
  f.send('clock',{now:121000}); f.fix(95);
  assert.equal(f.geo.pos.t,6000);
  assert.equal(f.point().dataset.weak,'true');
  assert.equal(f.status.textContent,'Last location · 2 min ago');
  f.fix(96,77,121000,true); assert.equal(f.point().dataset.weak,'true');
  f.fix(96,77,121050); assert.equal(f.point().dataset.weak,'false');
  assert.equal(f.status.hidden,true);
});
