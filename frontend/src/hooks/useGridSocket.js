import { useEffect, useRef, useState } from 'react';
import { MockFeed } from '../lib/MockFeed.js';

/**
 * Feeds the GridStore from the backend WebSocket (/ws/dashboard) with automatic reconnect, or
 * from the in-browser MockFeed when `mock` is set. Returns { status, mock } where status is
 * 'connecting' | 'live' | 'offline' | 'mock'.
 */
export function useGridSocket(store, { mock = 0, onMockReady } = {}) {
  const [status, setStatus] = useState(mock ? 'mock' : 'connecting');
  const feedRef = useRef(null);

  useEffect(() => {
    if (mock) {
      const feed = new MockFeed((m) => store.applyMessage(m), { nodes: mock });
      feedRef.current = feed;
      feed.start();
      setStatus('mock');
      onMockReady?.(feed);
      return () => feed.stop();
    }

    let ws = null;
    let closed = false;
    let retry = 500;
    let timer = null;

    const connect = () => {
      const base = import.meta.env.VITE_WS_URL
        || `${location.protocol === 'https:' ? 'wss' : 'ws'}://${location.host}/ws/dashboard`;
      setStatus((s) => (s === 'live' ? 'connecting' : s));
      ws = new WebSocket(base);
      ws.onopen = () => {
        retry = 500;
        setStatus('live');
      };
      ws.onmessage = (ev) => {
        try {
          store.applyMessage(JSON.parse(ev.data));
        } catch (e) {
          console.error('bad dashboard message', e);
        }
      };
      ws.onclose = () => {
        if (closed) return;
        setStatus('offline');
        timer = setTimeout(connect, retry);
        retry = Math.min(5000, retry * 1.7);
      };
      ws.onerror = () => ws.close();
    };
    connect();
    return () => {
      closed = true;
      clearTimeout(timer);
      ws?.close();
    };
  }, [store, mock]); // eslint-disable-line react-hooks/exhaustive-deps

  return { status, feed: feedRef };
}

/** Re-renders the calling component at most `hz` times per second when the store changes. */
export function useStoreTick(store, hz = 4) {
  const [, setN] = useState(0);
  useEffect(() => {
    let last = 0;
    let timer = null;
    const bump = () => {
      timer = null;
      last = performance.now();
      setN((n) => n + 1);
    };
    const unsub = store.subscribe(() => {
      const wait = 1000 / hz - (performance.now() - last);
      if (wait <= 0) bump();
      else if (!timer) timer = setTimeout(bump, wait);
    });
    return () => {
      unsub();
      clearTimeout(timer);
    };
  }, [store, hz]);
}
