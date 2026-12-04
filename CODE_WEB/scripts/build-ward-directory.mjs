// Build the static web directory from the same snapshot as the Android app.
import { readFileSync, writeFileSync } from 'node:fs';
import { gunzipSync } from 'node:zlib';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { resolve } from 'node:path';

const geo = new URL('../../CODE/backend/geography/resources/', import.meta.url);
const output = new URL('../dist/khu-vuc/wards.js', import.meta.url);
const xMetres = 111_320 * Math.cos(10.7 * Math.PI / 180);
const yMetres = 110_600;

function lines(text) {
  return text.trim().split(/\r?\n/).filter(line => line && !line.startsWith('#'));
}

function squaredDistance(point, start, end) {
  const dx = (end[0] - start[0]) * xMetres;
  const dy = (end[1] - start[1]) * yMetres;
  const px = (point[0] - start[0]) * xMetres;
  const py = (point[1] - start[1]) * yMetres;
  const length = dx * dx + dy * dy;
  const t = length ? Math.min(1, Math.max(0, (px * dx + py * dy) / length)) : 0;
  return (px - t * dx) ** 2 + (py - t * dy) ** 2;
}

function simplifyOpen(points, toleranceMetres) {
  const last = points.length - 1;
  const keep = new Set([0, last]);
  const stack = [[0, last]];
  while (stack.length) {
    const [first, end] = stack.pop();
    let largest = toleranceMetres ** 2;
    let split = first;
    for (let i = first + 1; i < end; i++) {
      const distance = squaredDistance(points[i], points[first], points[end]);
      if (distance > largest) {
        largest = distance;
        split = i;
      }
    }
    if (split !== first) {
      keep.add(split);
      stack.push([first, split], [split, end]);
    }
  }
  return [...keep].sort((a, b) => a - b).map(index => points[index]);
}

