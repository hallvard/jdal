// A background map with the features of collections drawn by the server on top, as SVG, a layer
// each. What a layer shows is asked for again when the map has moved out of it or been zoomed.
(() => {
  const element = document.getElementById('map');
  const config = JSON.parse(element.dataset.config);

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

  const clamp = (v, limit) => Math.max(-limit, Math.min(limit, v));

  function make(tag, parent, text) {
    const made = parent.appendChild(document.createElement(tag));
    if (text !== undefined) made.textContent = text;
    return made;
  }

  // the layers, the lowest first, each with its place in the panel
  const panel = document.getElementById('layers');
  L.DomEvent.disableClickPropagation(panel);
  L.DomEvent.disableScrollPropagation(panel);
  const layers = config.layers.map((layer, number) => {
    const name = 'features-' + number;
    // a pane of its own keeps it in its place, however often it is drawn anew
    map.createPane(name).style.zIndex = 400 + number;
    const section = panel.insertBefore(document.createElement('section'), panel.firstChild);
    const label = make('label', section);
    const on = make('input', label);
    on.type = 'checkbox';
    on.checked = true;
    label.append(layer.title);
    const row = make('div', section);
    row.className = 'row';
    const style = make('select', row);
    style.setAttribute('aria-label', 'Style of ' + layer.title);
    for (const choice of layer.styles) make('option', style, choice);
    style.hidden = layer.styles.length < 2;
    const json = make('a', row, 'GeoJSON');
    const status = make('div', section);
    status.className = 'status';
    status.setAttribute('role', 'status');
    const legend = make('img', section);
    legend.alt = 'Legend of ' + layer.title;
    const result = {
      ...layer, legendUrl: layer.legend, pane: name, on, style, status, legend,
      shown: null,  // {overlay, bounds, zoom, style, truncated}
      pending: null
    };
    json.href = layer.items + '?' + query(result, [['f', 'json']]);
    on.addEventListener('change', () => on.checked ? refresh(result) : hide(result));
    style.addEventListener('change', () => refresh(result));
    return result;
  });

  function query(layer, params) {
    return new URLSearchParams([...layer.filters, ...params]).toString();
  }

  function hide(layer) {
    if (layer.pending) layer.pending.abort();
    layer.pending = null;
    if (layer.shown) layer.shown.overlay.remove();
    layer.shown = null;
    layer.status.textContent = '';
    layer.legend.removeAttribute('src');
  }

  async function refresh(layer) {
    if (!layer.on.checked) return;
    const view = map.getBounds();
    const zoom = map.getZoom();
    const asked = layer.style.value;
    const had = layer.shown;
    if (had && had.zoom === zoom && had.style === asked && !had.truncated
        && had.bounds.contains(view)) {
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

    if (layer.pending) layer.pending.abort();
    const request = layer.pending = new AbortController();
    layer.status.textContent = 'Loading …';
    try {
      const response = await fetch(layer.items + '?' + query(layer, [
        ['f', 'svg'], ['style', asked], ['width', width],
        ['bbox', [low.x, low.y, high.x, high.y].join(',')],
        ['bbox-crs', 'http://www.opengis.net/def/crs/EPSG/0/3857']
      ]), {signal: request.signal});
      if (!response.ok) {
        throw new Error((await response.json().catch(() => ({}))).description || response.status);
      }
      const parsed = new DOMParser().parseFromString(await response.text(), 'image/svg+xml');
      if (request !== layer.pending) return;
      const svg = document.importNode(parsed.documentElement, true);
      const overlay = L.svgOverlay(svg, bounds, {interactive: true, pane: layer.pane}).addTo(map);
      svg.addEventListener('click', event => clicked(layer, event));
      if (layer.shown) layer.shown.overlay.remove();
      const truncated = svg.dataset.truncated === 'true';
      layer.shown = {overlay, bounds, zoom, style: asked, truncated};
      const hidden = svg.dataset.hidden === 'true';
      layer.status.textContent = hidden
        ? 'The style shows nothing at this zoom level'
        : truncated
          ? 'Only the first ' + svg.dataset.count + ' features are shown: zoom in'
          : svg.dataset.count + ' features';
      if (hidden) {
        layer.legend.removeAttribute('src');
      } else {
        layer.legend.src = layer.legendUrl + '?'
          + new URLSearchParams({style: asked, 'scale-denominator': svg.dataset.scale});
      }
    } catch (error) {
      if (error.name !== 'AbortError') layer.status.textContent = 'Failed: ' + error.message;
    }
  }

  async function clicked(layer, event) {
    const drawn = event.target.closest('[data-id]');
    if (!drawn || map.dragging.moved()) return;
    const at = map.mouseEventToLatLng(event);
    const response = await fetch(
      layer.items + '/' + encodeURIComponent(drawn.dataset.id) + '?f=json');
    if (!response.ok) return;
    const feature = await response.json();
    // clear of the zoom buttons when the map moves to show it
    L.popup({maxWidth: 420, minWidth: 300, autoPanPaddingTopLeft: [50, 10]}).setLatLng(at)
      .setContent(table(layer.title, drawn.dataset.id, feature.properties)).openOn(map);
  }

  // built of text nodes: what the data says is never taken for markup
  function table(title, id, properties) {
    const result = document.createElement('table');
    result.createCaption().textContent = title;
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

  map.on('moveend', () => layers.forEach(refresh));
  layers.forEach(refresh);
})();
