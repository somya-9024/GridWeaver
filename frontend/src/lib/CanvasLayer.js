import L from 'leaflet';

/**
 * Base class for a full-viewport <canvas> Leaflet layer. Subclasses implement draw(ctx, map, size).
 * Drawing is coalesced through requestAnimationFrame, so any number of store updates per frame
 * cost one repaint. The canvas is re-anchored to the map container after every move/zoom.
 */
export class CanvasLayer extends L.Layer {
  constructor(options = {}) {
    super();
    L.setOptions(this, { pane: 'overlayPane', ...options });
    this._raf = 0;
  }

  onAdd(map) {
    this._map = map;
    this._canvas = L.DomUtil.create('canvas', 'gw-canvas leaflet-zoom-hide');
    this._canvas.style.pointerEvents = 'none';
    map.getPane(this.options.pane).appendChild(this._canvas);
    map.on('moveend zoomend resize', this._reset, this);
    this._reset();
  }

  onRemove(map) {
    map.off('moveend zoomend resize', this._reset, this);
    if (this._raf) cancelAnimationFrame(this._raf);
    this._raf = 0;
    L.DomUtil.remove(this._canvas);
    this._canvas = null;
  }

  _reset() {
    const map = this._map;
    if (!map || !this._canvas) return;
    const size = map.getSize();
    const dpr = window.devicePixelRatio || 1;
    this._dpr = dpr;
    this._canvas.width = Math.round(size.x * dpr);
    this._canvas.height = Math.round(size.y * dpr);
    this._canvas.style.width = `${size.x}px`;
    this._canvas.style.height = `${size.y}px`;
    L.DomUtil.setPosition(this._canvas, map.containerPointToLayerPoint([0, 0]));
    this.requestDraw();
  }

  requestDraw() {
    if (this._raf || !this._canvas) return;
    this._raf = requestAnimationFrame(() => {
      this._raf = 0;
      this._paint();
    });
  }

  _paint() {
    if (!this._canvas || !this._map) return;
    const ctx = this._canvas.getContext('2d');
    const size = this._map.getSize();
    ctx.setTransform(this._dpr, 0, 0, this._dpr, 0, 0);
    ctx.clearRect(0, 0, size.x, size.y);
    this.draw(ctx, this._map, size);
  }

  /** Override. Coordinates are container pixels (0,0 = top-left of the map). */
  // eslint-disable-next-line no-unused-vars
  draw(ctx, map, size) {}
}
