/**
 * Adds the images of a style written by jdal to a MapLibre GL JS map. MapLibre draws only circles
 * by itself; jdal puts other symbols and hatch patterns, as SVG, in the style's metadata.
 *
 *   map.on('style.load', () => addStyleImages(map, map.getStyle()));
 *
 * Images are drawn at the screen's pixel density. Those already on the map are left as they are:
 * names depend on the content, so an image of the same name is the same image.
 */
export async function addStyleImages(map, style, ratio = window.devicePixelRatio || 1) {
  const images = style.metadata?.['jdal:images'] ?? {};
  const failed = [];
  await Promise.all(
    Object.entries(images).map(async ([name, entry]) => {
      if (map.hasImage(name)) return;
      try {
        const image = await load(entry, ratio);
        // checked again: another call may have added it while this one waited
        if (!map.hasImage(name)) map.addImage(name, image, { pixelRatio: ratio });
      } catch (error) {
        failed.push(`${name}: ${error.message}`);
      }
    }),
  );
  if (failed.length) throw new Error(`Cannot load style images: ${failed.join('; ')}`);
}

/** An entry has either svg, width and height, or url and perhaps the height to draw it with. */
async function load(entry, ratio) {
  const image = new Image();
  image.crossOrigin = 'anonymous';
  image.src = entry.svg
    ? `data:image/svg+xml;charset=utf-8,${encodeURIComponent(entry.svg)}`
    : entry.url;
  await image.decode();
  const height = entry.height ?? image.naturalHeight;
  const width = entry.width ?? (image.naturalWidth * height) / image.naturalHeight;
  image.width = Math.round(width * ratio);
  image.height = Math.round(height * ratio);
  return image;
}
