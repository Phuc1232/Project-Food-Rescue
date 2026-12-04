const collator = new Intl.Collator('vi', { numeric: true });
const wards = [...foodRescueWards].sort((a, b) => collator.compare(a.name, b.name));
const byCode = new Map(wards.map(ward => [ward.code, ward]));

const query = document.querySelector('#query');
const area = document.querySelector('#area');
const list = document.querySelector('#results');
const count = document.querySelector('#count');
const card = document.querySelector('#map-card');
const canvas = document.querySelector('#boundary');
const title = document.querySelector('#ward-title');
const meta = document.querySelector('#ward-meta');
const permalink = document.querySelector('#permalink');
let selected;

function normalize(value) {
  return value.toLocaleLowerCase('vi').normalize('NFD')
    .replace(/\p{M}/gu, '').replaceAll('đ', 'd').trim();
}
const searchKeys = new Map(wards.map(ward => [
  ward.code, normalize([ward.name, ward.code, ...ward.areas].join(' ')),
]));
const legacyAreas = [...new Set(wards.flatMap(ward => ward.areas))];
for (const name of legacyAreas.sort(collator.compare)) {
  area.add(new Option(name, name));
}

