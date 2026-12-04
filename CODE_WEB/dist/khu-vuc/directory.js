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

function draw(ward) {
  const ctx = canvas.getContext('2d');
  canvas.setAttribute('aria-label', 'Hình dạng địa giới của ' + ward.name);
  if (!ctx) return;
  const width = canvas.width;
  const height = canvas.height;
  ctx.clearRect(0, 0, width, height);
  // Equirectangular projection at the latitude of this ward.
  const points = ward.polygons.flat(2);
  let west = Infinity, east = -Infinity, north = -Infinity, south = Infinity;
  for (const [lon, lat] of points) {
    west = Math.min(west, lon);
    east = Math.max(east, lon);
    north = Math.max(north, lat);
    south = Math.min(south, lat);
  }
  const latitudeScale = Math.cos((north + south) * Math.PI / 360);
  const dx = (east - west) * latitudeScale;
  const dy = north - south;
  const scale = Math.min((width - 48) / dx, (height - 48) / dy);
  if (!Number.isFinite(scale)) return;
  const left = (width - dx * scale) / 2;
  const top = (height - dy * scale) / 2;
  ctx.fillStyle = '#bcdcab';
  ctx.strokeStyle = '#205d49';
  ctx.lineWidth = 1.8;
  ctx.lineJoin = 'round';
  for (const polygon of ward.polygons) {
    ctx.beginPath();
    for (const ring of polygon) {
      for (const [i, point] of ring.entries()) {
        const x = left + (point[0] - west) * latitudeScale * scale;
        const y = top + (north - point[1]) * scale;
        if (i === 0) ctx.moveTo(x, y);
        else ctx.lineTo(x, y);
      }
      ctx.closePath();
    }
    ctx.fill('evenodd');
    ctx.stroke();
  }
}

function currentCode() {
  return /^#p-(\d{5})$/.exec(location.hash)?.[1];
}

function show(ward) {
  selected = ward;
  card.hidden = !ward;
  for (const link of list.querySelectorAll('a')) {
    if (link.dataset.code === ward?.code) link.setAttribute('aria-current', 'true');
    else link.removeAttribute('aria-current');
  }
  if (!ward) return;
  title.textContent = ward.name;
  meta.textContent = 'Mã ' + ward.code + ' · Khu vực cũ: ' + ward.areas.join(', ');
  permalink.href = '#p-' + ward.code;
  draw(ward);
}

function filterWards() {
  const terms = normalize(query.value).split(/\s+/).filter(Boolean);
  const matches = wards.filter(ward =>
    (!area.value || ward.areas.includes(area.value)) &&
    terms.every(term => searchKeys.get(ward.code).includes(term))
  );
  const fragment = document.createDocumentFragment();
  for (const ward of matches) {
    const item = document.createElement('li');
    const link = document.createElement('a');
    const name = document.createElement('span');
    const code = document.createElement('span');
    name.textContent = ward.name;
    code.textContent = ward.code;
    link.href = '#p-' + ward.code;
    link.dataset.code = ward.code;
    link.append(name, code);
    item.append(link);
    fragment.append(item);
  }
  list.replaceChildren(fragment);
  count.textContent = matches.length
    ? matches.length + ' khu vực'
    : 'Không tìm thấy. Hãy thử tên khác hoặc xóa bộ lọc.';
  const linked = byCode.get(currentCode());
  show(matches.includes(linked) ? linked : matches.includes(selected) ? selected : matches[0]);
}

function followLink() {
  const ward = byCode.get(currentCode());
  if (!ward) { filterWards(); return; }
  if (!list.querySelector('[data-code="' + ward.code + '"]')) {
    query.value = '';
    area.value = '';
    filterWards();
  }
  show(ward);
}

function applyFilters() {
  filterWards();
  if (currentCode() && currentCode() !== selected?.code) {
    const url = new URL(location.href);
    url.hash = '';
    history.replaceState(null, '', url.href);
  }
}

query.addEventListener('input', applyFilters);
area.addEventListener('change', applyFilters);
const filters = document.querySelector('#filters');
filters.addEventListener('submit', event => event.preventDefault());
filters.addEventListener('reset', () => requestAnimationFrame(applyFilters));
window.addEventListener('hashchange', followLink);
// A second click on the same fragment does not trigger hashchange.
list.addEventListener('click', event => {
  const link = event.target.closest('a[data-code]');
  if (link && !event.ctrlKey && !event.metaKey && !event.shiftKey && !event.altKey) {
    show(byCode.get(link.dataset.code));
    if (matchMedia('(max-width: 700px)').matches) {
      card.scrollIntoView({ block: 'start' });
    }
  }
});
document.querySelector('#interactive').hidden = false;
filterWards();
