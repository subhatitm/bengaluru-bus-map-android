// The public Bengaluru departures API returns tracked vehicles and GTFS timetable rows separately.
const transitClock = new Intl.DateTimeFormat('en-US', {
  timeZone:'Asia/Kolkata', hour:'2-digit', minute:'2-digit', hour12:true
});
function departureSnapshot(data, fetched) {
  const live = data?.live?.buses, scheduled = data?.timetable?.departures;
  if (data?.system !== 'bengaluru' || !data.stop ||
      (!Array.isArray(live) && !Array.isArray(scheduled))) throw Error('Invalid departure board');
  const rows = [], tracked = new Set();
  const minute = 60000, day = 1440;
  const localMinute = Math.floor(fetched / minute + 330) % day;
  function append(row, telemetry) {
    if (!row?.route || !row.towards || !/^\d{1,2}:[0-5]\d$/.test(row.at)) return;
    const [hours, minutes] = row.at.split(':').map(Number);
    const key = JSON.stringify([row.route, row.towards, row.at]);
    if (telemetry) tracked.add(key);
    else if (tracked.has(key)) return;
    // Timetable times are in IST. Choose the occurrence in this departure window across midnight.
    const offset = ((hours * 60 + minutes - localMinute + 2160) % day) - 720;
    const eta = (Math.floor(fetched / minute) + offset) * minute;
    rows.push({route:String(row.route), towards:String(row.towards), eta, live:telemetry,
      bus:telemetry && row.bus ? String(row.bus) : null});
  }
  for (const row of live || []) append(row, !!row?.bus || Number.isFinite(row?.delay_min));
  for (const row of scheduled || []) append(row, false);
  if (!rows.length && (live?.length || scheduled?.length)) throw Error('Invalid departure rows');
  rows.sort((a,b) => a.eta - b.eta || Number(b.live) - Number(a.live));
  return {fetched, rows};
}

function installDepartures(map, releaseCamera) {
  const card = document.getElementById('card'), body = document.getElementById('card-body');
  if (!card || !body || typeof window.openStop !== 'function') return () => {};
  const style = document.createElement('style');
  style.textContent = `
    #card.android-stop {top:auto;bottom:0;left:0;right:0;margin:auto;width:auto;max-width:680px;
      height:40vh;height:40dvh;max-height:40vh;max-height:40dvh;box-sizing:border-box;border-radius:16px 16px 0 0;
      overflow:hidden;transition:opacity .17s,transform .17s}
    #card.android-stop.min {max-height:min(86px,40vh)}
    #card.android-stop.min .dep-strip {display:none}
    #card.android-stop .chead {overflow:hidden;min-height:0;flex-shrink:1}
    .dep-strip {display:flex;align-items:center;gap:5px;flex-shrink:0;padding:0 14px;
      font-size:12px;color:var(--muted);border-bottom:1px solid var(--line)}
    .dep-strip button {min-height:44px;padding:0 8px;background:none;border:0;color:var(--ink);font-weight:700}
    .dep-strip[aria-busy=true]::after {content:'';width:12px;height:12px;border:2px solid #8293a3;
      border-top-color:transparent;border-radius:50%;animation:dep-spin .7s linear infinite}
    @keyframes dep-spin {to {transform:rotate(360deg)}}
    .dep-row {display:flex;align-items:center;gap:4px;min-height:42px;white-space:nowrap;
      font-size:13px;color:var(--ink);text-decoration:none;border-bottom:1px solid var(--line)}
    .dep-route {max-width:26%;overflow:auto;scrollbar-width:none}
    .dep-dest {flex:1;min-width:0;overflow-x:auto;scrollbar-width:none}
    .dep-badge {padding:2px 5px;border-radius:8px;font-size:11px;background:#e5e8ea;color:#39444c}
    .dep-badge.live {color:#085c34;background:#dcf5e7}
    .dep-badge.live::before {content:'● ';font-size:9px}
    .dep-note {font-size:13px;color:var(--muted)}
    @media(prefers-reduced-motion:reduce){#card.android-stop {animation:none;transition:none}}
  `;
  document.head.appendChild(style);
  const node = (tag, cls, value) => {
    const e = document.createElement(tag);
    if (cls) e.className = cls;
    if (value != null) e.textContent = value;
    return e;
  };
  const prefix = 'android-departures-v1:';
  const memory = new Map();
  let active = null;
  function cached(key) {
    if (memory.has(key)) return memory.get(key);
    try {
      const entry = JSON.parse(localStorage.getItem(prefix + key));
      if (Number.isFinite(entry?.fetched) && Array.isArray(entry.rows)) return entry;
    } catch (_) {}
    return null;
  }
  function present(s) {
    if (!s.snapshot) return;
    const now = Date.now(), fragment = document.createDocumentFragment();
    const rows = s.snapshot.rows;
    // Busy stops also return buses that have just left. Lead with buses the rider can still catch.
    const firstDue = rows.findIndex(row => row.eta > now - 60000);
    const ordered = firstDue > 0 ? rows.slice(firstDue).concat(rows.slice(0, firstDue)) : rows;
    for (const item of ordered.slice(0, s.limit)) {
      const row = node(item.bus ? 'a' : 'div','dep-row');
      if (item.bus) {
        row.href = '?bus=' + encodeURIComponent(item.bus);
        row.setAttribute('aria-label', 'Track bus ' + item.bus + ', route ' + item.route + ' towards ' + item.towards);
        const hosted = s.busActions.get(item.bus);
        if (hosted) row.onclick = event => { event.preventDefault(); hosted.click(); };
      }
      const dest = node('span','dep-dest','Towards ');
      dest.append(node('strong','',item.towards));
      const diff = item.eta - now;
      const when = diff <= -60000 ? 'At ' + transitClock.format(item.eta)
        : diff < 60000 ? 'Due' : 'In ' + Math.floor(diff / 60000) + ' min';
      const badge = node('span', 'dep-badge' + (item.live ? ' live' : ''), item.live ? 'Live' : 'Scheduled');
      row.append(node('span','dep-route','Route ' + item.route), ' · ', dest, ' · ', node('span','',when), badge);
      fragment.append(row);
    }
    if (!s.snapshot.rows.length) fragment.append(node('p','dep-note','No departures listed for this stop.'));
    if (s.snapshot.rows.length > s.limit) {
      const more = node('button','','More departures');
      more.onclick = () => { s.limit += 24; present(s); };
      fragment.append(more);
    }
    s.list.replaceChildren(fragment);
  }
  function paintStrip(s) {
    s.time.textContent = s.snapshot ? (s.saved ? 'Saved · ' : '') + 'Updated at ' + transitClock.format(s.snapshot.fetched) + ' ·'
      : s.request ? 'Fetching departures…' : 'Departures unavailable ·';
    s.strip.setAttribute('aria-busy',String(!!s.request));
    s.retry.disabled = !!s.request;
  }
  async function refresh() {
    const s = active;
    if (!s || s.request || !s.list.isConnected) return;
    const controller = new AbortController();
    s.request = controller;
    let success = false;
    paintStrip(s);
    const timeout = setTimeout(() => controller.abort(), 9000);
    try {
      if (navigator.onLine === false) throw Error('Offline');
      const url = new URL('https://api.reclaim.city/transit/v1/departures');
      url.search = new URLSearchParams({system:'bengaluru', stop:s.key});
      const response = await fetch(url, {signal:controller.signal, cache:'no-store'});
      if (!response.ok) throw Error('Departures unavailable');
      const data = await response.json();
      if (s !== active || controller.signal.aborted) return;
      const snapshot = departureSnapshot(data, Date.now());
      s.snapshot = snapshot;
      s.saved = false;
      memory.set(s.key, snapshot);
      try { localStorage.setItem(prefix + s.key, JSON.stringify(snapshot)); } catch (_) {}
      present(s);
      success = true;
    } catch (_) {
      // Leave the last successful board and its timestamp in place.
      s.saved = !!s.snapshot;
      if (s === active && !s.snapshot && s.details) s.details.open = true;
    } finally {
      clearTimeout(timeout);
      if (s === active) {
        s.request = null;
        paintStrip(s);
        const retry = s.reconnected && !success;
        s.reconnected = false;
        if (retry) refresh();
      }
    }
  }
  function measure() {
    if (!active) return;
    const height = card.offsetHeight;
    if (active.height === height) return;
    active.height = height;
    document.body.style.setProperty('--android-stop-height', height + 'px');
    map.setPadding({...active.padding, bottom:Math.max(height, active.padding.bottom)});
  }
  const size = new ResizeObserver(measure);
  function close() {
    if (!active) return;
    const s = active;
    active = null;
    s.request?.abort();
    clearInterval(s.poll);
    size.disconnect();
    s.strip.remove();
    s.list.remove();
    card.classList.remove('android-stop');
    document.body.style.removeProperty('--android-stop-height');
    map.setPadding(s.padding);
  }
  // The host replaces the card body when opening a route, road, or vehicle.
  const changes = new MutationObserver(() => {
    if (active && (!card.classList.contains('open') || !active.list.isConnected)) close();
  });
  changes.observe(card, {attributes:true, attributeFilter:['class']});
  changes.observe(body, {childList:true});
  function open(feature, padding) {
    const [lon, lat] = feature.geometry.coordinates;
    const key = String(feature.properties?.stop_id || (lat.toFixed(5) + ',' + lon.toFixed(5)));
    const strip = node('div','dep-strip'), time = node('span'), retry = node('button','','Retry');
    retry.type = 'button'; retry.onclick = refresh;
    strip.append(time, retry);
    card.insertBefore(strip, body);
    const list = node('section'); list.setAttribute('aria-label','Departures');
    body.prepend(list);
    // Retire the hosted arrivals renderer synchronously. With the route index ready but
    // the live feed offline it otherwise retries in a resolved-Promise loop, starving fetch and paint.
    const legacy = document.getElementById('lv-arrivals');
    const busActions = new Map();
    let disclosure;
    if (legacy) {
      for (const bus of legacy.querySelectorAll('[data-reg]')) busActions.set(bus.dataset.reg, bus);
      legacy.removeAttribute('id');
      if (busActions.size) {
        disclosure = node('details');
        legacy.before(disclosure);
        disclosure.append(node('summary','','Tracked buses at selection'), legacy);
      } else legacy.remove();
    }
    card.classList.add('android-stop');
    card.classList.remove('min');
    const s = active = {key, list, strip, time, retry, limit:24, padding, busActions, details:disclosure, saved:true, snapshot:cached(key)};
    present(s);
    paintStrip(s);
    measure(); size.observe(card);
    map.easeTo({center:[lon,lat], zoom:Math.max(14,map.getZoom()), duration:320});
    refresh();
    s.poll = setInterval(() => {
      if (!document.hidden) { present(s); refresh(); }
    }, 30000);
  }
  const original = window.openStop;
  window.openStop = function(feature, ...args) {
    close();
    releaseCamera();
    const padding = map.getPadding();
    const result = original.call(this, feature, ...args);
    map.stop(); // Replace the host's route-bounds animation with focus on this stop.
    open(feature, padding);
    return result;
  };
  // A shared stop can open before the native channel attaches.
  const shared = new URLSearchParams(location.search).get('stop');
  if (shared && document.getElementById('lv-arrivals') && card.classList.contains('open')) {
    const feature = typeof STOPS !== 'undefined' && STOPS?.features?.find(f => {
      const [x,y] = f.geometry.coordinates;
      return y.toFixed(5) + ',' + x.toFixed(5) === shared;
    });
    if (feature) { releaseCamera(); open(feature, map.getPadding()); }
  }
  function reconnect() {
    if (active?.request) active.reconnected = true;
    else refresh();
  }
  window.addEventListener('online', reconnect);
  window.addEventListener('pagehide', () => { close(); changes.disconnect(); }, {once:true});
  return reconnect;
}
