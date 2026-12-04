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

function simplifyRing(field) {
  const values = field.trim().split(/\s+/).map(Number);
  if (values.length % 2 || !values.every(Number.isSafeInteger)) {
    throw new Error('Invalid coordinate pair');
  }
  const points = [];
  for (let i = 0; i < values.length; i += 2) {
    points.push([values[i] / 1e6, values[i + 1] / 1e6]);
  }
  const first = points[0];
  const end = points.at(-1);
  if (!first || first[0] !== end[0] || first[1] !== end[1]) {
    throw new Error('Expected a closed polygon ring');
  }
  // Split the closed loop into two open arcs before simplifying them.
  let far = 0;
  let max = 0;
  for (let i = 1; i < points.length - 1; i++) {
    const distance = squaredDistance(points[i], first, first);
    if (distance > max) {
      max = distance;
      far = i;
    }
  }
  // The reader fits each outline into a small panel. Keep finer details of
  // smaller wards; these display shapes are independent of pickup validation.
  const toleranceMetres = Math.max(6, Math.sqrt(max) / 100);
  const left = simplifyOpen(points.slice(0, far + 1), toleranceMetres);
  const right = simplifyOpen(points.slice(far), toleranceMetres);
  const ring = left.concat(right.slice(1));
  // Retain the original outline of islands too small for this tolerance.
  return ring.length >= 4 ? ring : points;
}

export function readWards() {
  const rows = lines(readFileSync(new URL('hcm-wards.txt', geo), 'utf8'));
  const wards = new Map();
  for (const row of rows) {
    const [code, name, aliases] = row.split('|');
    if (wards.has(code) || !/^\d{5}$/.test(code) || !name || !aliases) {
      throw new Error('Invalid or duplicated ward in catalog: ' + row);
    }
    wards.set(code, { code, name, areas: aliases.split(';'), polygons: [] });
  }
  const polygons = gunzipSync(readFileSync(new URL('hcm-ward-polygons.txt.gz', geo)));
  for (const row of lines(polygons.toString('utf8'))) {
    const [code, ...rings] = row.split('|');
    const ward = wards.get(code);
    if (!ward || !rings.length) throw new Error('Unknown boundary: ' + code);
    ward.polygons.push(rings.map(simplifyRing));
  }
  for (const ward of wards.values()) {
    if (!ward.polygons.length) throw new Error('Missing boundary: ' + ward.code);
  }
  return [...wards.values()];
}

export function renderWards(wards) {
  const result = [
    '// Generated from the FoodRescue geographic snapshot by scripts/build-ward-directory.mjs.',
    '// WGS84 coordinate pairs are [longitude, latitude]. Each polygon starts with its outer ring.',
    'const foodRescueWards = [',
  ];
  for (const ward of wards) {
    result.push('  {', '    code: ' + JSON.stringify(ward.code) + ',',
      '    name: ' + JSON.stringify(ward.name) + ',',
      '    areas: ' + JSON.stringify(ward.areas) + ',', '    polygons: [');
    for (const polygon of ward.polygons) {
      result.push('      [');
      for (const ring of polygon) {
        result.push('        [');
        for (const [x, y] of ring) result.push('          [' + x + ', ' + y + '],');
        result.push('        ],');
      }
      result.push('      ],');
    }
    result.push('    ],', '  },');
  }
  result.push('];', '');
  return result.join('\n');
}

if (process.argv[1] && pathToFileURL(resolve(process.argv[1])).href === import.meta.url) {
  const wards = readWards();
  const rendered = renderWards(wards);
  if (process.argv.includes('--check')) {
    if (readFileSync(output, 'utf8').replaceAll('\r\n', '\n') !== rendered) {
      throw new Error('Ward directory differs from the source. Run npm run areas:build.');
    }
  } else {
    writeFileSync(output, rendered);
  }
  console.log(wards.length + ' ward boundaries verified: ' + fileURLToPath(output));
}
