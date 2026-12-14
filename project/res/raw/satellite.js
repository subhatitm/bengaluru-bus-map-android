// MapLibre keeps drawing the street style wherever a raster tile is missing.
function installSatellite(map) {
  const menu = document.getElementById('layer-menu');
  if (!menu || menu.querySelector('[data-satellite]')) return;
  const source = 'bmtc-satellite', layer = 'bmtc-satellite-layer';
  let isSatelliteEnabled = false;
  try { isSatelliteEnabled = localStorage.getItem('busmapSatellite') === '1'; } catch (_) {}
  const button = document.createElement('button');
  button.type = 'button';
  button.dataset.satellite = '1';
  button.className = 'lyr';
  button.innerHTML = '<svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true"><path d="m3 16 6-7 4 5 3-3 5 5v4H3z"/><circle cx="17" cy="6" r="2"/></svg><span>Satellite</span>';
  menu.insertBefore(button, menu.querySelector('a'));

  // isStyleLoaded can also be false while tiles are downloading on a usable style.
  let styleReady = map.isStyleLoaded() || !!map.getLayer('routes');
  function reconcile() {
    button.setAttribute('aria-pressed', String(isSatelliteEnabled));
    button.classList.toggle('on', isSatelliteEnabled);
    if (!styleReady) return;
    const layers = map.getStyle()?.layers;
    if (!layers) return; // style.load will read the current intent.
    if (!isSatelliteEnabled) {
      if (map.getLayer(layer)) map.removeLayer(layer);
      if (map.getSource(source)) map.removeSource(source);
      return;
    }
    if (!map.getSource(source)) map.addSource(source, {
      type:'raster', tileSize:256, maxzoom:19,
      tiles:['https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}'],
      attribution:'Esri, Maxar, Earthstar Geographics'
    });
    if (!map.getLayer(layer)) {
      const above = layers.find(item => item.type === 'symbol' || item.id === 'routes');
      map.addLayer({id:layer, type:'raster', source, paint:{'raster-fade-duration':200}}, above?.id);
    }
  }
  button.addEventListener('click', () => {
    isSatelliteEnabled = !isSatelliteEnabled;
    reconcile();
    try { localStorage.setItem('busmapSatellite', isSatelliteEnabled ? '1' : '0'); } catch (_) {}
  });
  map.on('style.load', () => { styleReady = true; reconcile(); });
  reconcile();
}
