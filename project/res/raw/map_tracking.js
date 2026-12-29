(() => {
  'use strict';
  if (location.origin !== 'https://maps.reclaim.city' || window !== window.top) return;
  const connect = event => {
    if (event.data !== 'android-map-tracking' || !event.ports.length) return;
    window.removeEventListener('message', connect);
    const port = event.ports[0];
    let timer;
    function attach() {
      const button = document.getElementById('loc-btn');
      if (!window.map || !button || typeof maplibregl === 'undefined') {
        timer = setTimeout(attach, 100);
        return;
      }
      install(window.map, button, port);
    }
    window.addEventListener('pagehide', () => { clearTimeout(timer); port.close(); }, {once: true});
    attach();
  };
  window.addEventListener('message', connect);

  function install(map, button, port) {
    const style = document.createElement('style');
    style.textContent = `
      #loc-btn[data-track] {border-radius:16px;transition:color .18s,background .18s,box-shadow .18s}
      #loc-btn[data-track]:not([data-track="idle"]) {color:#1455ac;background:#e7f0ff}
      #loc-btn .track-needle {width:24px;height:24px}
      .track-north {position:absolute;right:14px;top:calc(65px + env(safe-area-inset-top));z-index:5;
        width:44px;height:44px;border:0;border-radius:16px;background:#fff;color:#244d88;box-shadow:0 2px 6px #0003}
      .track-north svg {width:24px;height:24px}
      .track-point {height:16px;width:16px;pointer-events:none}
      .track-point::after {content:'';position:absolute;inset:0;border:2px solid white;border-radius:50%;
        background:#2278df;box-shadow:0 1px 4px #17498888}
      .track-accuracy {position:absolute;top:50%;left:50%;border-radius:50%;transform:translate(-50%,-50%);
        background:#287de729;border:1px solid #287de749;animation:track-pulse 2.4s ease-in-out infinite alternate}
      @keyframes track-pulse {to {opacity:.58}}
      @media(prefers-reduced-motion:reduce){.track-accuracy {animation:none}}
    `;
    style.textContent += `
      .track-point {transition:opacity .22s ease}
      .track-cone {position:absolute;bottom:50%;left:50%;margin-left:-15px;width:30px;height:32px;
        transform-origin:50% 100%;background:linear-gradient(0deg,#2278df9c,transparent);
        clip-path:polygon(50% 100%,0 0,100% 0)}
      .track-point[data-weak="true"] {opacity:.45}
      .track-status {position:absolute;bottom:calc(90px + env(safe-area-inset-bottom));left:50%;
        transform:translateX(-50%);z-index:5;pointer-events:none;border-radius:20px;padding:5px 12px;
        white-space:nowrap;background:#fff;color:#26374c;box-shadow:0 1px 5px #0003;font:500 13px system-ui}
      body:has(#card.android-stop.open) .track-status {bottom:calc(var(--android-stop-height, 40vh) + 8px)}
    `;
    document.head.appendChild(style);
    // Original glyphs share a target, center and needle silhouette across both controls.
    const svg = body => '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true">' + body + '</svg>';
    const icons = {
      idle: svg('<circle cx="12" cy="12" r="7"/><path d="M12 2v3m0 14v3M2 12h3m14 0h3"/>'),
      centered: svg('<circle cx="12" cy="12" r="8"/><circle cx="12" cy="12" r="4" fill="currentColor" stroke="none"/>'),
      compass: svg('<path d="m12 2 5 15-5-3-5 3z" fill="currentColor"/><path d="M12 15v6"/>')
    };
    const north = document.createElement('button');
    north.className = 'track-north'; north.type = 'button'; north.hidden = true;
    north.setAttribute('aria-label', 'Reset map to north'); north.innerHTML = icons.compass;
    map.getContainer().appendChild(north);
    const point = document.createElement('div');
    point.className = 'track-point';
    const halo = document.createElement('div');
    halo.className = 'track-accuracy'; point.appendChild(halo);
    const cone = document.createElement('div');
    cone.className = 'track-cone'; cone.hidden = true; point.appendChild(cone);
    let marker = null, fix = null, mode = 'idle', intent = 'initial', transition = 0, moving = false;
    let sensor = false, drawnHeading = null, haloSize = -1;
    const status = document.createElement('div');
    status.className = 'track-status';
    status.setAttribute('role', 'status');
    status.hidden = true;
    map.getContainer().appendChild(status);
    let clockOffset = 0, acquiring = false;
    function freshness() {
      const age = fix ? Math.max(0, performance.now() + clockOffset - fix.fixElapsedMs) : 0;
      const weak = !!fix && (age > 45000 || fix.weakSignal);
      const minutes = Math.floor(age / 60000);
      const label = weak ? 'Last location · ' + (minutes ? minutes + ' min ago' : 'less than 1 min ago')
        : acquiring && !fix ? 'Finding your location…' : '';
      if (point.dataset.weak !== String(weak)) point.dataset.weak = String(weak);
      if (status.textContent !== label) { status.textContent = label; status.hidden = !label; }
    }
    let pendingNearby = [];
    const labels = {idle:'Center on my location', centered:'Follow device heading', compass:'Return to north-up'};
    function compassIcon() {
      const bearing = map.getBearing();
      cone.hidden = mode !== 'compass' || fix?.heading == null;
      if (!cone.hidden) cone.style.transform = 'rotate(' + (fix.heading - bearing) + 'deg)';
      north.hidden = mode !== 'centered' || Math.abs(bearing) < 1;
      if (!north.hidden) north.firstChild.style.transform = 'rotate(' + -bearing + 'deg)';
    }
    function state(next) {
      if (mode === 'compass' && next !== mode) port.postMessage('north');
      mode = next;
      button.dataset.track = next; button.innerHTML = icons[next];
      button.title = labels[next]; button.setAttribute('aria-label', labels[next]);
      compassIcon();
    }
    function unlock() {
      ++transition; moving = false; intent = null;
      state('idle');
    }
    function gesture(e) { if (e.originalEvent) unlock(); }
    map.on('dragstart', gesture); map.on('zoomstart', gesture); map.on('pitchstart', gesture);
    map.on('rotatestart', e => {
      if (e.originalEvent && (mode === 'compass' || moving || !fix)) unlock();
    });
    map.on('rotate', compassIcon);
    function sizeHalo() {
      if (!fix) return;
      const pixels = Math.round(Math.min(4096, fix.radiusScale * 2 ** map.getZoom()));
      if (pixels !== haloSize) { haloSize = pixels; halo.style.width = halo.style.height = pixels + 'px'; }
    }
    map.on('zoom', sizeHalo);
    function follow() {
      if (moving || !fix || mode === 'idle') return;
      const center = map.getCenter();
      const options = {};
      if (center.lng !== fix.lon || center.lat !== fix.lat) options.center = [fix.lon, fix.lat];
      if (mode === 'compass' && fix.heading !== null) {
        if (drawnHeading !== fix.heading) {
          drawnHeading = fix.heading;
          button.firstChild.style.transform = 'rotate(' + fix.heading + 'deg)';
        }
        if (Math.abs(((map.getBearing() - fix.heading + 540) % 360) - 180) > 0.05) options.bearing = fix.heading;
      }
      if (Object.keys(options).length) map.jumpTo(options);
    }
    function lock(next, instant = false) {
      if (!fix) return;
      intent = null;
      const id = ++transition;
      map.stop();
      moving = true;
      if (next === 'compass') { state(next); drawnHeading = null; port.postMessage('compass'); }
      else if (mode === 'compass') state('centered');
      const options = {center:[fix.lon, fix.lat], zoom:17, bearing:next === 'compass' ? (fix.heading ?? map.getBearing()) : 0,
        pitch:next === 'compass' ? 45 : 0};
      const done = () => {
        if (id !== transition) return;
        moving = false;
        if (mode !== next) state(next);
        follow();
      };
      if (instant) { map.jumpTo(options); done(); }
      else {
        map.once('moveend', done);
        map.easeTo({...options, duration:500, easing:t => t * t * (3 - 2 * t)});
        if (!map.isMoving()) done();
      }
    }
    button.addEventListener('click', e => {
      e.preventDefault(); e.stopImmediatePropagation();
      if (mode === 'centered' && sensor) lock('compass');
      else if (mode === 'compass') lock('centered');
      else if (fix) lock('centered');
      else { intent = 'tap'; port.postMessage('locate'); }
    }, true);
    north.addEventListener('click', () => lock('centered'));
    const geo = window.BUSMAP?.geo;
    if (geo) {
      // Other first-party controls can request the same foreground fix.
      geo.ask = () => fix ? Promise.resolve(geo.pos) : new Promise((ok, no) => {
        pendingNearby.push({ok, no}); port.postMessage('locate');
      });
      geo.silent = () => Promise.resolve(geo.pos);
    }
    function clear(restore) {
      const wasMoving = moving;
      unlock(); if (wasMoving) map.stop();
      intent = restore ? 'initial' : null;
      if (marker) marker.remove();
      marker = null; fix = null; drawnHeading = null; haloSize = -1;
      if (geo) geo.pos = null;
      for (const waiter of pendingNearby.splice(0)) waiter.no(new Error('Location unavailable'));
    }
    installSatellite(map);
    const refreshDepartures = installDepartures(map, () => {
      unlock();
      map.stop();
    });

    // ---- Inside the Bus: crowdsourced live tracking ----
    const crowdshareStyle = document.createElement('style');
    crowdshareStyle.textContent = `
      #crowdshare-btn {position:absolute;left:10px;top:10px;z-index:10;border:0;border-radius:16px;
        background:#fff;color:#244d88;box-shadow:0 2px 6px #0003;font:500 13px system-ui;
        padding:7px 12px;min-width:110px}
      #crowdshare-btn.sharing {background:#1455ac;color:#fff}
      #crowdshare-panel {position:absolute;left:10px;top:56px;z-index:10;border:0;border-radius:12px;
        background:#fff;padding:12px;box-shadow:0 4px 12px #0003;font:13px system-ui;min-width:200px;
        display:flex;flex-direction:column;gap:8px}
      #crowdshare-panel.hidden {display:none}
      #crowdshare-panel label {font-size:12px;color:#666;display:block;margin-bottom:2px}
      #crowdshare-panel input[type=text], #crowdshare-panel select {width:100%;padding:6px 8px;
        border:1px solid #ccc;border-radius:6px;box-sizing:border-box}
      #crowdshare-panel .row {display:flex;gap:8px;align-items:center}
      #crowdshare-panel .row input[type=radio] {width:18px;height:18px}
      #crowdshare-btn-start {width:100%;padding:8px;border:0;border-radius:8px;
        background:#1455ac;color:#fff;font-weight:700;cursor:pointer}
      #crowdshare-btn-start.stopping {background:#b00;color:#fff}
      #crowdshare-status {font-size:12px;color:#666;min-height:16px}
      .crowdshare-marker {width:26px;height:26px;border-radius:50%;background:#e74c3c;
        border:2px solid #fff;box-shadow:0 2px 6px #0003;display:flex;align-items:center;
        justify-content:center;color:#fff;font-weight:700;font-size:11px}
      .crowdshare-marker.cell {background:#e67e22}
    `;
    document.head.appendChild(crowdshareStyle);

    // Add button to layer menu
    const menu = document.getElementById('layer-menu');
    let crowdshareBtn = null;
    let crowdsharePanel = null;
    let crowdshareActive = false;
    let crowdshareMarkers = new Map();
    let crowdshareRoute = '', crowdshareDir = '', crowdshareMode = 'GPS';

    if (menu) {
      crowdshareBtn = document.createElement('button');
      crowdshareBtn.type = 'button';
      crowdshareBtn.id = 'crowdshare-btn';
      crowdshareBtn.className = 'lyr';
      crowdshareBtn.innerHTML = '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true"><path d="M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M23 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/></svg><span>Inside the Bus</span>';
      menu.insertBefore(crowdshareBtn, menu.querySelector('a'));

      crowdsharePanel = document.createElement('div');
      crowdsharePanel.id = 'crowdshare-panel';
      crowdsharePanel.className = 'hidden';
      crowdsharePanel.innerHTML = `
        <label>Route Number</label>
        <input type="text" id="crowdshare-route" placeholder="e.g. 500D, 335E" maxlength="10">
        <label>Direction / Vehicle (optional)</label>
        <input type="text" id="crowdshare-direction" placeholder="e.g. North, KA-01 AB 1234" maxlength="20">
        <label>Tracking Mode</label>
        <div class="row">
          <input type="radio" id="crowdshare-mode-gps" name="crowdshare-mode" value="GPS" checked>
          <label for="crowdshare-mode-gps">GPS (High Accuracy)</label>
        </div>
        <div class="row">
          <input type="radio" id="crowdshare-mode-cell" name="crowdshare-mode" value="CELL_TOWER">
          <label for="crowdshare-mode-cell">Cell Tower (Low Battery)</label>
        </div>
        <button id="crowdshare-btn-start" type="button">Start Sharing Bus Location</button>
        <div id="crowdshare-status"></div>
      `;
      map.getContainer().appendChild(crowdsharePanel);

      const routeInput = crowdsharePanel.querySelector('#crowdshare-route');
      const dirInput = crowdsharePanel.querySelector('#crowdshare-direction');
      const startBtn = crowdsharePanel.querySelector('#crowdshare-btn-start');
      const statusDiv = crowdsharePanel.querySelector('#crowdshare-status');
      const gpsRadio = crowdsharePanel.querySelector('#crowdshare-mode-gps');
      const cellRadio = crowdsharePanel.querySelector('#crowdshare-mode-cell');

      function updateStartButton() {
        if (crowdshareActive) {
          startBtn.textContent = 'Stop Sharing';
          startBtn.className = 'stopping';
          crowdshareBtn.classList.add('sharing');
        } else {
          startBtn.textContent = 'Start Sharing Bus Location';
          startBtn.className = '';
          crowdshareBtn.classList.remove('sharing');
        }
      }

      crowdshareBtn.addEventListener('click', () => {
        crowdsharePanel.classList.toggle('hidden');
      });

      startBtn.addEventListener('click', () => {
        if (crowdshareActive) {
          port.postMessage(JSON.stringify({type: 'stopSharing'}));
          crowdshareActive = false;
          crowdsharePanel.classList.add('hidden');
          statusDiv.textContent = '';
        } else {
          const route = (routeInput.value || '').trim();
          if (!route) { statusDiv.textContent = 'Please enter a route number.'; return; }
          crowdshareRoute = route;
          crowdshareDir = (dirInput.value || '').trim() || null;
          crowdshareMode = gpsRadio.checked ? 'GPS' : 'CELL_TOWER';
          port.postMessage(JSON.stringify({
            type: 'startSharing',
            routeNo: crowdshareRoute,
            direction: crowdshareDir,
            mode: crowdshareMode
          }));
        }
        updateStartButton();
      });
    }

    function renderCrowdsourceBuses(buses) {
      const now = Date.now();
      const activeIds = new Set();
      for (const bus of buses) {
        if (!bus || !bus.lat || !bus.lng) continue;
        if (now - bus.updatedAtEpochMs > 5 * 60 * 1000) continue;
        activeIds.add(bus.sessionId);
        const ll = [bus.lng, bus.lat];
        let marker = crowdshareMarkers.get(bus.sessionId);
        const label = (bus.routeNo || '?') + (bus.direction ? ' · ' + bus.direction : '');
        if (!marker) {
          const el = document.createElement('div');
          el.className = 'crowdshare-marker' + (bus.source === 'CELL_TOWER' ? ' cell' : '');
          el.title = label;
          el.textContent = bus.routeNo || '?';
          marker = new maplibregl.Marker({element: el, anchor: 'bottom'}).setLngLat(ll).addTo(map);
          marker._crowdshareId = bus.sessionId;
          crowdshareMarkers.set(bus.sessionId, marker);
        } else {
          marker.setLngLat(ll);
          marker.getElement().title = label;
        }
      }
      // Remove stale markers
      for (const [id, marker] of crowdshareMarkers) {
        if (!activeIds.has(id)) {
          marker.remove();
          crowdshareMarkers.delete(id);
        }
      }
    }

    state('idle');
    port.onmessage = event => {
      const msg = JSON.parse(event.data);
      if (msg.type === 'crowdshare:started') {
        crowdshareActive = true;
        if (crowdshareBtn) crowdshareBtn.classList.add('sharing');
        if (statusDiv) statusDiv.textContent = 'Sharing live location for Bus ' + crowdshareRoute + ' (' + crowdshareMode + ')';
        return;
      }
      if (msg.type === 'crowdshare:stopped') {
        crowdshareActive = false;
        if (crowdshareBtn) crowdshareBtn.classList.remove('sharing');
        if (statusDiv) statusDiv.textContent = '';
        return;
      }
      if (msg.type === 'crowdsourceBuses') {
        renderCrowdsourceBuses(msg.buses || []);
        return;
      }
      if (msg.type === 'online') { refreshDepartures(); return; }
      if (msg.type === 'clock') { clockOffset = msg.now - performance.now(); freshness(); return; }
      if (msg.type === 'acquiring') { acquiring = true; freshness(); return; }
      if (msg.type === 'sensor' || msg.type === 'noSensor') { sensor = msg.type === 'sensor'; return; }
      if (msg.type === 'reset' || msg.type === 'unavailable') { clear(msg.type === 'reset'); acquiring = false; freshness(); return; }
      if (msg.type !== 'fix') return;
      try {
        if (fix && msg.fixElapsedMs < fix.fixElapsedMs) return;
        if (fix?.weakSignal && msg.fixElapsedMs === fix.fixElapsedMs) msg.weakSignal = true;
        const changed = !fix || fix.fixElapsedMs !== msg.fixElapsedMs || fix.weakSignal !== msg.weakSignal;
        const moved = !fix || fix.lat !== msg.lat || fix.lon !== msg.lon;
        fix = msg;
        acquiring = false;
        if (changed) freshness();
        const ll = [fix.lon, fix.lat];
        if (!marker) marker = new maplibregl.Marker({element:point, pitchAlignment:'map'}).setLngLat(ll).addTo(map);
        else if (moved) marker.setLngLat(ll);
        sizeHalo();
        if (geo) {
          geo.pos = {lat:fix.lat, lon:fix.lon, acc:fix.accuracy, t:fix.fixTime, hdg:fix.heading, spd:null};
          for (const waiter of pendingNearby.splice(0)) waiter.ok(geo.pos);
        }
        if (mode === 'compass') compassIcon();
        if (intent) lock('centered', intent === 'initial');
        else follow();
      } finally { port.postMessage('drawn'); }
    };
    port.postMessage('ready');
  }
})();
