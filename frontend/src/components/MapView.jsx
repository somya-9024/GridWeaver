import { useEffect, useRef, useState } from 'react';
import L from 'leaflet';
import 'leaflet/dist/leaflet.css';
import { CITY_CENTER, TYPE_LABEL } from '../lib/constants.js';
import { NodeLayer } from '../lib/NodeLayer.js';
import { HeatLayer } from '../lib/HeatLayer.js';
import { FlowLayer } from '../lib/FlowLayer.js';

/** Leaflet map with three canvas layers: heatmap, node markers, zone halos + power-flow vectors. */
export default function MapView({ store, layers, heatMode, focus, onRenderStats }) {
  const elRef = useRef(null);
  const mapRef = useRef(null);
  const layerRefs = useRef({});
  const [hover, setHover] = useState(null);

  useEffect(() => {
    const map = L.map(elRef.current, {
      center: CITY_CENTER,
      zoom: 12,
      zoomControl: true,
      preferCanvas: true,
      worldCopyJump: false,
    });
    L.tileLayer('https://{s}.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}{r}.png', {
      attribution: '&copy; OpenStreetMap contributors &copy; CARTO',
      subdomains: 'abcd',
      maxZoom: 19,
    }).addTo(map);

    const heat = new HeatLayer(store, 'net');
    const nodes = new NodeLayer(store, {
      onHover: (n, pos) => setHover(n ? { n, x: pos.x, y: pos.y } : null),
    });
    const flow = new FlowLayer(store);
    layerRefs.current = { heat, nodes, flow };
    mapRef.current = map;

    const timer = setInterval(() => onRenderStats?.(nodes.stats()), 1000);
    return () => {
      clearInterval(timer);
      map.remove();
      mapRef.current = null;
    };
  }, [store]); // eslint-disable-line react-hooks/exhaustive-deps

  useEffect(() => {
    const map = mapRef.current;
    const { heat, nodes, flow } = layerRefs.current;
    if (!map) return;
    const toggle = (layer, on) => {
      if (on && !map.hasLayer(layer)) layer.addTo(map);
      if (!on && map.hasLayer(layer)) map.removeLayer(layer);
    };
    toggle(heat, layers.heat);
    toggle(nodes, layers.nodes);
    toggle(flow, layers.flows);
  }, [layers]);

  useEffect(() => {
    layerRefs.current.heat?.setMode(heatMode);
  }, [heatMode]);

  useEffect(() => {
    if (!focus || !mapRef.current) return;
    const n = store.nodes.get(focus.id);
    if (n) mapRef.current.flyTo([n.lat, n.lon], Math.max(mapRef.current.getZoom(), 16), { duration: 0.8 });
  }, [focus, store]);

  return (
    <div className="map-wrap">
      <div ref={elRef} className="map" />
      {hover && (
        <div className="tooltip" style={{ left: hover.x + 14, top: hover.y + 14 }}>
          <b>{hover.n.id}</b>
          <div>
            {TYPE_LABEL[hover.n.type]} · zone {hover.n.zone}
          </div>
          {hover.n.type === 'B' ? (
            <div>
              {hover.n.state} · SoC {hover.n.soc.toFixed(0)}% · {hover.n.value.toFixed(1)} kW rated
            </div>
          ) : (
            <div>{hover.n.value.toFixed(2)} kW {hover.n.type === 'S' ? 'generation' : 'demand'}</div>
          )}
          {hover.n.offline && <div className="warn">offline</div>}
        </div>
      )}
    </div>
  );
}
