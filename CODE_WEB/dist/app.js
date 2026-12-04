const steps = document.querySelectorAll(".steps details");
const screen = document.querySelector("#screen");
const screenLink = document.querySelector("#screen-link");
const screenCaption = document.querySelector("#screen-caption");

for (const step of steps) {
  step.addEventListener("toggle", () => {
    if (!step.open) return;
    const source = "./assets/" + step.dataset.screen;
    screen.src = source;
    screenLink.href = source;
    screen.alt = step.dataset.caption;
    screenCaption.textContent = step.dataset.caption;
  });
}

const download = document.querySelector("#download-apk");
const releaseMeta = document.querySelector("#release-meta");
const releaseNote = document.querySelector("#release-note");

function showReleasePage() {
  download.href = "https://github.com/Baon5824/foodrescue-web/releases";
  download.textContent = "Xem các bản phát hành";
  releaseMeta.textContent = "Kiểm tra phiên bản Android tại GitHub Releases.";
}

async function loadRelease() {
  // The static download link also works when the page is opened from disk.
  if (location.protocol === "file:") return;
  try {
    const response = await fetch("./release.json", { cache: "no-store" });
    if (!response.ok) throw new Error("Release metadata unavailable");
    const release = await response.json();
    if (!release.available || !release.apkUrl || !release.version) {
      showReleasePage();
      return;
    }
    const url = new URL(release.apkUrl, location.href);
    const localDownload = url.origin === location.origin && url.protocol === "http:";
    if (url.protocol !== "https:" && !localDownload) {
      showReleasePage();
      return;
    }
    download.href = url.href;
    const details = ["Phiên bản " + release.version, release.size];
    if (release.minAndroid) details.push("Android " + release.minAndroid + " trở lên");
    releaseMeta.textContent = details.filter(Boolean).join(" · ");
  } catch {
    showReleasePage();
  }
}

if (/iPhone|iPad|iPod/.test(navigator.userAgent) ||
    (navigator.platform === "MacIntel" && navigator.maxTouchPoints > 1)) {
  releaseNote.hidden = false;
  releaseNote.textContent = "Để cài tệp APK, hãy mở trang này trên thiết bị Android.";
}
loadRelease();
