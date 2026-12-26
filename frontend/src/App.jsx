import { useMemo, useRef, useState } from 'react';
import { GridStore } from './lib/GridStore.js';
import { useGridSocket, useStoreTick } from './hooks/useGridSocket.js';
import MapView from './components/MapView.jsx';
import ZonePanel from './components/ZonePanel.jsx';
import EventLog from './components/EventLog.jsx';
import MetricsBar from './components/MetricsBar.jsx';
import Controls from './components/Controls.jsx';

// ?mock=20000 runs an in-browser fleet of that size instead of connecting to the backend
const params = new URLSearchParams(location.search);
const MOCK = params.has('mock') ? Math.max(500, parseInt(params.get('mock'), 10) || 6000) : 0;

export default function App() {
  const store = useMemo(() => new GridStore(), []);
  const mockFeedRef = useRef(null);
  const { status, feed } = useGridSocket(store, { mock: MOCK });
  mockFeedRef.current = feed.current;
  useStoreTick(store, 4);

  const [layers, setLayers] = useState({ nodes: true, heat: true, flows: true });
  const [heatMode, setHeatMode] = useState('net');
  const [focus, setFocus] = useState(null);
  const [renderStats, setRenderStats] = useState(null);

  return (
    <div className="app">
      <MetricsBar store={store} status={status} renderStats={renderStats} />
      <main className="main">
        <div className="map-col">
          <MapView store={store} layers={layers} heatMode={heatMode} focus={focus} onRenderStats={setRenderStats} />
          <EventLog store={store} onSelectNode={(id) => setFocus({ id, t: Date.now() })} />
        </div>
        <aside className="side">
          <ZonePanel store={store} />
          <Controls
            mockFeedRef={mockFeedRef}
            layers={layers}
            setLayers={setLayers}
            heatMode={heatMode}
            setHeatMode={setHeatMode}
            summary={store.summary()}
          />
          {status === 'offline' && (
            <div className="panel offline-note">
              Backend not reachable. Start it (<code>mvn spring-boot:run</code>) or open{' '}
              <a href="?mock=8000">?mock=8000</a> to run the dashboard on a built-in mock feed.
            </div>
          )}
        </aside>
      </main>
    </div>
  );
}
