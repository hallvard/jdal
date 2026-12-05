'use strict';
// A background map with the features of one collection drawn by the server on top, as SVG.
// What it shows is asked for again when the map has moved out of it or been zoomed.
(() => {
  const element = document.getElementById('map');
  const config = JSON.parse(element.dataset.config);
  const style = document.getElementById('style');
  const status = document.getElementById('status');
  const legend = document.getElementById('legend');

  const map = L.map(element);
  if (config.background) {
    L.tileLayer(config.background, {
      attribution: config.attribution, maxZoom: 22, maxNativeZoom: 19
    }).addTo(map);
  }
  const box = config.bbox;
  if (box) {
    map.fitBounds([[box[1], box[0]], [box[3], box[2]]], {maxZoom: 17});
  } else {
    map.setView([0, 0], 2);
  }

  const query = params => new URLSearchParams([...config.filters, ...params]).toString();
  document.getElementById('json').href = config.items + '?' + query([['f', 'json']]);

  let shown = null;     // {overlay, bounds, zoom, style, truncated}
  let pending = null;

  const clamp = (v, limit) => Math.max(-limit, Math.min(limit, v));

  async function refresh() {
    const view = map.getBounds();
    const zoom = map.getZoom();
    if (shown && shown.zoom === zoom && shown.style === style.value && !shown.truncated
        && shown.bounds.contains(view)) {
      return;
    }
    // more than is seen, so that small moves need no new picture
    const wide = view.pad(0.25);
    const bounds = L.latLngBounds(
      [clamp(wide.getSouth(), 85.05), clamp(wide.getWest(), 180)],
      [clamp(wide.getNorth(), 85.05), clamp(wide.getEast(), 180)]);
    const crs = map.options.crs;
    const low = crs.project(bounds.getSouthWest());
    const high = crs.project(bounds.getNorthEast());
    // metres of the projection in a pixel of the screen
    const resolution = 40075016.686 / 256 / Math.pow(2, zoom);
    let width = (high.x - low.x) / resolution;
    const height = (high.y - low.y) / resolution;
    width = Math.max(1, Math.floor(width * Math.min(1, 4096 / Math.max(width, height))));

    if (pending) pending.abort();
    const request = pending = new AbortController();
    const asked = style.value;
    status.textContent = 'Loading …';
    try {
      const response = await fetch(config.items + '?' + query([
        ['f', 'svg'], ['style', asked], ['width', width],
        ['bbox', [low.x, low.y, high.x, high.y].join(',')],
        ['bbox-crs', 'http://www.opengis.net/def/crs/EPSG/0/3857']
      ]), {signal: request.signal});
      if (!response.ok) {
        throw new Error((await response.json().catch(() => ({}))).description || response.status);
      }
      const document_ = new DOMParser().parseFromString(await response.text(), 'image/svg+xml');
      if (request !== pending) return;
      const svg = document.importNode(document_.documentElement, true);
      const overlay = L.svgOverlay(svg, bounds, {interactive: true}).addTo(map);
      svg.addEventListener('click', clicked);
      if (shown) shown.overlay.remove();
      const truncated = svg.dataset.truncated === 'true';
      shown = {overlay, bounds, zoom, style: asked, truncated};
      const hidden = svg.dataset.hidden === 'true';
      status.textContent = hidden
        ? 'The style shows nothing at this zoom level'
        : truncated
          ? 'Only the first ' + svg.dataset.count + ' features are shown: zoom in'
          : svg.dataset.count + ' features';
      if (hidden) {
        legend.removeAttribute('src');
      } else {
        legend.src = config.legend + '?' + new URLSearchParams(
          {style: asked, 'scale-denominator': svg.dataset.scale});
      }
    } catch (error) {
      if (error.name !== 'AbortError') status.textContent = 'Failed: ' + error.message;
    }
  }

  async function clicked(event) {
    const drawn = event.target.closest('[data-id]');
    if (!drawn || map.dragging.moved()) return;
    const at = map.mouseEventToLatLng(event);
    const response = await fetch(
      config.items + '/' + encodeURIComponent(drawn.dataset.id) + '?f=json');
    if (!response.ok) return;
    const feature = await response.json();
    L.popup({maxWidth: 420, minWidth: 300}).setLatLng(at).setContent(table(drawn.dataset.id, feature.properties)).openOn(map);
  }

  // built of text nodes: what the data says is never taken for markup
  function table(id, properties) {
    const result = document.createElement('table');
    const row = (name, value) => {
      if (value === null) return;
      const isLink = value && typeof value === 'object' && /^https?:/.test(value.href);
      // the members of an object get rows of their own
      if (value && typeof value === 'object' && !isLink && !Array.isArray(value)) {
        for (const [member, inner] of Object.entries(value)) row(name + '.' + member, inner);
        return;
      }
      const line = result.insertRow();
      line.appendChild(document.createElement('th')).textContent = name;
      const cell = line.insertCell();
      if (isLink) {
        const link = cell.appendChild(document.createElement('a'));
        link.href = value.href;
        link.textContent = value.title || value.href;
      } else {
        cell.textContent = typeof value === 'object' ? JSON.stringify(value) : value;
      }
    };
    row('id', id);
    for (const [name, value] of Object.entries(properties || {})) row(name, value);
    return result;
  }

  style.addEventListener('change', refresh);
  map.on('moveend', refresh);
  refresh();
})();
