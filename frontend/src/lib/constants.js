export const CITY_CENTER = [12.9716, 77.5946];

export const STATUS_COLOR = {
  STABLE: '#22c55e',
  STRESSED: '#f59e0b',
  CRITICAL: '#ef4444',
};

export const BATTERY_COLOR = {
  IDLE: '#60a5fa',
  CHARGING: '#22c55e',
  DISCHARGING: '#e879f9',
  FAULT: '#ef4444',
};

export const COLORS = {
  solarHigh: '#fbbf24',
  solarMid: '#fb923c',
  solarLow: '#ef4444',
  consumer: '#2dd4bf',
  offline: '#64748b',
};

export const TYPE_LABEL = { S: 'Solar', B: 'Battery', C: 'Consumer' };

/** Colour of one node marker, derived only from the data the backend sends. */
export function nodeColor(n) {
  if (n.offline) return COLORS.offline;
  if (n.type === 'B') return BATTERY_COLOR[n.state] || BATTERY_COLOR.IDLE;
  if (n.type === 'S') {
    if (n.value >= 2.0) return COLORS.solarHigh;
    if (n.value >= 0.6) return COLORS.solarMid;
    return COLORS.solarLow;
  }
  return COLORS.consumer;
}
