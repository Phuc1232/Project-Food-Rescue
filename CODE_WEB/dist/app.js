const $ = (selector, root = document) => root.querySelector(selector);
const $$ = (selector, root = document) => [...root.querySelectorAll(selector)];
const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)');

// Progressive enhancement: the full page remains visible if JavaScript is unavailable.
if ('IntersectionObserver' in window && !reducedMotion.matches) {
  document.documentElement.classList.add('js-ready');
  const observer = new IntersectionObserver(entries => {
    entries.forEach(entry => {
      if (entry.isIntersecting) { entry.target.classList.add('visible'); observer.unobserve(entry.target); }
    });
  }, { threshold: 0.08, rootMargin: '0px 0px 25px 0px' });
  $$('.reveal').forEach(element => observer.observe(element));
}

const header = $('#site-header');
const progress = $('#scroll-progress');
let ticking = false;
function updateScroll() {
  header.classList.toggle('scrolled', scrollY > 70);
  const total = document.documentElement.scrollHeight - innerHeight;
  progress.style.transform = `scaleX(${total > 0 ? Math.min(1, Math.max(0, scrollY / total)) : 0})`;
  ticking = false;
}
addEventListener('scroll', () => { if (!ticking) { requestAnimationFrame(updateScroll); ticking = true; } }, { passive: true });
addEventListener('resize', updateScroll, { passive: true });
updateScroll();

const menuButton = $('.menu-toggle');
const mobileNav = $('#mobile-nav');
function setMenu(open) {
  menuButton.setAttribute('aria-expanded', String(open));
  menuButton.setAttribute('aria-label', open ? 'Đóng menu' : 'Mở menu');
  mobileNav.hidden = !open;
}
menuButton.addEventListener('click', () => setMenu(menuButton.getAttribute('aria-expanded') !== 'true'));
$$('a', mobileNav).forEach(a => a.addEventListener('click', () => setMenu(false)));
document.addEventListener('keydown', e => { if (e.key === 'Escape' && !mobileNav.hidden) { setMenu(false); menuButton.focus(); } });
document.addEventListener('click', e => { if (!header.contains(e.target)) setMenu(false); });
matchMedia('(min-width: 901px)').addEventListener('change', e => { if (e.matches) setMenu(false); });

const demos = [
  { image: './assets/app-discover.png', alt: 'Bước 1: Khám phá các hộp thực phẩm gần bạn', description: 'Khám phá hộp thực phẩm quanh bạn. Hình ảnh ứng dụng sử dụng dữ liệu minh họa.' },
  { image: './assets/app-detail.png', alt: 'Bước 2: Xem thông tin và giá của Surprise Box', description: 'Xem mô tả, giá và thông tin hộp trước khi đặt. Hình ảnh ứng dụng sử dụng dữ liệu minh họa.' },
  { image: './assets/app-store.png', alt: 'Bước 3: Xem thông tin cửa hàng để đến nhận hộp', description: 'Kiểm tra cửa hàng và khung giờ nhận trước khi đi. Hình ảnh ứng dụng sử dụng dữ liệu minh họa.' }
];
const tabs = $$('.step');
const screen = $('#demo-screen');
function selectStep(index, focus = false) {
  tabs.forEach((tab, i) => { tab.classList.toggle('active', i === index); tab.setAttribute('aria-selected', String(i === index)); tab.tabIndex = i === index ? 0 : -1; });
  screen.src = demos[index].image;
  screen.alt = demos[index].alt;
  $('#step-panel').setAttribute('aria-labelledby', tabs[index].id);
  $('#step-panel').textContent = demos[index].description;
  if (focus) tabs[index].focus();
}
tabs.forEach((tab, index) => {
  tab.addEventListener('click', () => selectStep(index));
  tab.addEventListener('keydown', event => {
    let next;
    if (event.key === 'ArrowDown' || event.key === 'ArrowRight') next = (index + 1) % tabs.length;
    if (event.key === 'ArrowUp' || event.key === 'ArrowLeft') next = (index + tabs.length - 1) % tabs.length;
    if (event.key === 'Home') next = 0;
    if (event.key === 'End') next = tabs.length - 1;
    if (next !== undefined) { event.preventDefault(); selectStep(next, true); }
  });
});

$$('.faq details').forEach(detail => detail.addEventListener('toggle', () => {
  if (detail.open) $$('.faq details').forEach(other => { if (other !== detail) other.open = false; });
}));

let dialogTrigger;
function openDialog(id, trigger) {
  const dialog = document.getElementById(id);
  if (!dialog) return;
  dialogTrigger = trigger;
  dialog.showModal();
  document.body.classList.add('modal-open');
}
$$('[data-open-dialog]').forEach(button => button.addEventListener('click', () => openDialog(button.dataset.openDialog, button)));
$$('dialog').forEach(dialog => {
  $$('[data-close-dialog]', dialog).forEach(button => button.addEventListener('click', () => dialog.close()));
  dialog.addEventListener('click', e => {
    const rect = dialog.getBoundingClientRect();
    if (e.target === dialog && (e.clientX < rect.left || e.clientX > rect.right || e.clientY < rect.top || e.clientY > rect.bottom)) dialog.close();
  });
  dialog.addEventListener('close', () => { document.body.classList.remove('modal-open'); dialogTrigger?.focus(); });
});

// APK publishing is controlled by one small file; never invent a download URL.
async function loadRelease() {
  try {
    const response = await fetch('./release.json', { cache: 'no-store' });
    if (!response.ok) return;
    const release = await response.json();
    if (!release.available || !release.apkUrl || !release.version) return;
    const url = new URL(release.apkUrl, location.href);
    if (url.protocol !== 'https:' && !(url.protocol === 'http:' && url.origin === location.origin)) return;
    const oldButton = $('#download-button');
    const link = document.createElement('a');
    link.className = oldButton.className;
    link.id = oldButton.id;
    link.href = url.href;
    link.rel = 'noopener';
    link.innerHTML = '<svg class="icon"><use href="#i-android"/></svg><span>Tải APK cho Android</span>';
    if (url.origin === location.origin) link.download = `FoodRescue-${release.version}.apk`;
    oldButton.replaceWith(link);
    $('#release-status').textContent = `FoodRescue ${release.version} đã sẵn sàng`;
    $('#release-meta').textContent = [`Phiên bản ${release.version}`, release.size, release.minAndroid ? `Android ${release.minAndroid} trở lên` : null].filter(Boolean).join(' · ');
    $('#install-dialog .dialog-note').textContent = 'Tên tùy chọn cài đặt có thể khác nhau theo thiết bị. Không bỏ qua cảnh báo bảo mật của hệ thống.';
    const availableFaq = $$('.faq details')[3];
    $('p', availableFaq).textContent = `FoodRescue ${release.version} đã sẵn sàng. Mở mục “Tải ứng dụng” trên điện thoại Android để tải bản APK chính thức.`;
    if (/iPad|iPhone|iPod/.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1)) {
      $('#platform-note').textContent = 'Bạn đang dùng thiết bị iOS. APK chỉ cài được trên Android; hãy mở trang này bằng điện thoại Android.';
    }
  } catch { /* Keep the truthful coming-soon state when release metadata cannot load. */ }
}
loadRelease();
$('#year').textContent = new Date().getFullYear();
