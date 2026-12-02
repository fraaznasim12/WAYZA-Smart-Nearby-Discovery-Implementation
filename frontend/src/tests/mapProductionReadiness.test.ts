import test from 'node:test';
import assert from 'node:assert/strict';

import {
  DEFAULT_MAP_STYLE_URL,
  FALLBACK_MAP_STYLE_URL,
  escapeHtml,
  buildPlacePopupHtml,
  clusterPlacesForZoom,
} from '../components/map/mapUtils.ts';
import type { Place } from '../types/place.ts';

function makePlace(id: string, lat: number, lng: number, name = `Place ${id}`): Place {
  return {
    id,
    name,
    category: 'HOSPITAL',
    address: 'Main Road',
    city: 'Mumbai',
    state: 'Maharashtra',
    country: 'India',
    latitude: lat,
    longitude: lng,
    isActive: true,
    features: [],
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
  };
}

test('Production Map Config: defaults to OpenFreeMap street style instead of demo tiles', () => {
  assert.equal(DEFAULT_MAP_STYLE_URL, 'https://tiles.openfreemap.org/styles/liberty');
  assert.equal(FALLBACK_MAP_STYLE_URL, 'https://tiles.openfreemap.org/styles/bright');
  assert.ok(!DEFAULT_MAP_STYLE_URL.includes('demotiles.maplibre.org'));
});

test('Popup XSS Hardening: escapes HTML tags in place name, address, and AI matchReason', () => {
  const malicious = makePlace('xss-1', 19.07, 72.87, '<script>alert("xss")</script>Hospital');
  malicious.address = '<img src=x onerror=alert(1)> Road';

  const html = buildPlacePopupHtml(malicious, {
    placeId: 'xss-1',
    matchReason: '<b>Ramp</b> & <script>steal()</script>',
  });

  assert.ok(!html.includes('<script>'));
  assert.ok(!html.includes('<img '));
  assert.ok(html.includes('&lt;script&gt;alert(&quot;xss&quot;)&lt;/script&gt;Hospital'));
  assert.ok(html.includes('&lt;img src=x onerror=alert(1)&gt; Road'));
  assert.ok(html.includes('&lt;b&gt;Ramp&lt;/b&gt; &amp; &lt;script&gt;steal()&lt;/script&gt;'));
  assert.equal(escapeHtml(`a'b"c&d<e>f`), 'a&#39;b&quot;c&amp;d&lt;e&gt;f');
});

test('Marker Clustering: clusters dense nearby markers at city zoom and expands at street zoom', () => {
  const densePlaces: Place[] = Array.from({ length: 15 }, (_, i) =>
    makePlace(`p-${i + 1}`, 19.076 + i * 0.0005, 72.877 + i * 0.0005)
  );

  // At city zoom (z11), selected and AI-recommended places stay unclustered, others cluster
  const cityView = clusterPlacesForZoom(densePlaces, 11, 'p-1', new Set(['p-2']));
  assert.ok(cityView.clusters.length >= 1, 'Expected nearby markers to cluster at zoom 11');
  assert.ok(cityView.singles.some((p) => p.id === 'p-1'), 'Selected place must remain unclustered');
  assert.ok(cityView.singles.some((p) => p.id === 'p-2'), 'AI recommended place must remain unclustered');

  // At street zoom (z14), all markers render individually
  const streetView = clusterPlacesForZoom(densePlaces, 14, 'p-1', new Set(['p-2']));
  assert.equal(streetView.clusters.length, 0);
  assert.equal(streetView.singles.length, 15);
});
