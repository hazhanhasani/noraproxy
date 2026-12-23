import { repo, selectReleases } from "./release-catalog.mjs";
/* NoraProxy official site: progressive enhancement only, no analytics or cookies. */
(() => {
  "use strict";

  const menuButton = document.querySelector(".menu-toggle");
  const mobileMenu = document.getElementById("mobile-menu");
  const versionEl = document.getElementById("release-version");
  const sizeEl = document.getElementById("release-size");
  const dateEl = document.getElementById("release-date");
  const download = document.getElementById("release-download");
  const field = document.getElementById("package-field");
  const picker = document.getElementById("package");
  const preview = document.querySelectorAll(".tabs button");
  preview.forEach((tab) => tab.addEventListener("click", () => {
    preview.forEach((button) => {
      button.setAttribute("aria-pressed", String(button === tab));
      document.getElementById(button.getAttribute("aria-controls")).hidden = button !== tab;
    });
  }));
  const heroRelease = document.getElementById("hero-release");
  const noteEl = document.getElementById("release-note");

  function setMenu(open) {
    if (!menuButton || !mobileMenu) return;
    menuButton.setAttribute("aria-expanded", String(open));
    menuButton.setAttribute("aria-label", open ? "بستن منو" : "بازکردن منو");
    mobileMenu.hidden = !open;
  }

  if (menuButton && mobileMenu) {
    menuButton.hidden = false;
    menuButton.addEventListener("click", () => {
      setMenu(menuButton.getAttribute("aria-expanded") !== "true");
    });

    mobileMenu.querySelectorAll("a").forEach((link) => {
      link.addEventListener("click", () => setMenu(false));
    });

    document.addEventListener("keydown", (event) => {
      if (event.key === "Escape" && menuButton.getAttribute("aria-expanded") === "true") {
        setMenu(false);
        menuButton.focus();
      }
    });

    document.addEventListener("click", (event) => {
      if (menuButton.getAttribute("aria-expanded") !== "true") return;
      if (!event.target.closest(".site-header")) setMenu(false);
    });

    const desktopQuery = window.matchMedia("(min-width: 901px)");
    desktopQuery.addEventListener?.("change", (event) => {
      if (event.matches) setMenu(false);
    });
  }

  const yearEl = document.getElementById("year");
  if (yearEl) {
    yearEl.textContent = new Intl.NumberFormat("fa-IR", {
      useGrouping: false
    }).format(new Date().getFullYear());
  }

  const localized = (version) => version.replace(/\d/g, digit => "۰۱۲۳۴۵۶۷۸۹"[digit]).replaceAll(".", "٫");
  const format = (bytes) => new Intl.NumberFormat("fa-IR", { maximumFractionDigits: 1 })
    .format(bytes / (1024 * 1024)) + " مگابایت";
  const githubTag = (tag) => "https://github.com/" + repo + "/releases/tag/" + tag;

  function renderAndroid(release) {
    if (!release || !versionEl || !sizeEl || !picker || !download) return;
    const {packages, version} = release;
    const full = packages[0].asset;
    versionEl.textContent = "نسخهٔ پایدار " + localized(version);
    heroRelease.textContent = "اندروید " + localized(version);
    document.getElementById("android-release-notes").href = githubTag(release.tag);
    if (dateEl && release.publishedAt) {
      const date = new Date(release.publishedAt);
      if (!Number.isNaN(date.getTime())) dateEl.textContent = new Intl.DateTimeFormat("fa-IR", {
        year:"numeric", month:"long", day:"numeric"
      }).format(date);
    }
    picker.replaceChildren();
    packages.forEach(({label, asset}, index) => {
      picker.add(new Option(label + " · " + format(asset.size), String(index)));
    });
    function updatePackage() {
      const {asset, checksum} = packages[picker.selectedIndex] || packages[0];
      download.href = asset.browser_download_url;
      document.getElementById("file-label").textContent = "دانلود APK";
      sizeEl.textContent = format(asset.size);
      noteEl.textContent = asset === full ? "اندروید ۷ یا بالاتر" : format(full.size - asset.size) + " کمتر از بستهٔ جامع";
      const link = document.createElement("a");
      link.href = checksum.browser_download_url;
      link.textContent = "دریافت SHA-256";
      noteEl.append(" · ",link);
    }
    field.hidden = packages.length < 2;
    if (!field.hidden) document.getElementById("download-help").textContent =
      "اگر معماری گوشی را می‌دانی، بستهٔ کوچک‌تر مخصوص آن را بگیر. اگر مطمئن نیستی، نسخهٔ جامع را انتخاب کن. برای ارتقا همان نوع بستهٔ قبلی را نصب کن.";
    picker.addEventListener("change",updatePackage);
    updatePackage();
    if (typeof release.body === "string" && /[\u0600-\u06ff]/.test(release.body)) {
      const changes = document.getElementById("release-changes");
      changes.querySelector("p").textContent = release.body.slice(0,20000);
      changes.hidden = false;
    }
  }

  function renderWindows(release) {
    if (!release) return;
    const stable = release.channel === "stable";
    const versionLabel = (stable ? "نسخهٔ پایدار " : "پیش‌نمایش ") + localized(release.version);
    document.getElementById("hero-windows").textContent = "ویندوز · " + versionLabel;
    document.getElementById("windows-version").textContent = versionLabel;
    document.getElementById("windows-release-notes").href = githubTag(release.tag);
    document.getElementById("windows-installer").href = release.asset.browser_download_url;
    document.getElementById("windows-checksum").href = release.checksum.browser_download_url;
    document.getElementById("windows-size").textContent = format(release.asset.size);
    if (stable) {
      document.getElementById("windows-desktop-upgrade").hidden = true;
      document.getElementById("windows-download-label").textContent = "دانلود نصاب ویندوز";
      document.getElementById("windows-checksum").textContent = "بررسی SHA-256";
      document.getElementById("windows-kicker").textContent = "نسخهٔ عمومی پایدار ویندوز";
      document.getElementById("windows-release-detail").textContent = "نسخهٔ پایدار برای ویندوز ۶۴ بیتی (x64). پیش از نصب و ارتقا، یادداشت همان نسخه و امضای ناشر فایل را بررسی کن.";
      document.getElementById("windows-warning").hidden = true;
    } else {
      document.getElementById("windows-upgrade").href = release.desktop.asset.browser_download_url;
      document.getElementById("windows-upgrade-checksum").href = release.desktop.checksum.browser_download_url;
      document.getElementById("windows-desktop-size").textContent = format(release.desktop.asset.size);
      if (release.version !== "0.2.6") {
        document.getElementById("windows-release-detail").textContent =
          "برای نصب تازه با Xray، نصاب یکپارچه را بگیر. در زمان ارتقا، فقط نصاب هم‌نوع نسخهٔ نصب‌شده و دستورالعمل یادداشت همین انتشار را دنبال کن. این یک پیش‌نمایش است، نه نسخهٔ پایدار.";
        document.getElementById("windows-warning").textContent =
          "امضای ناشر نسخه‌های پیش‌نمایش تضمین نشده است؛ SHA-256 و یادداشت انتشار را بررسی کن.";
      }
    }
  }

  async function loadReleases() {
    const status = document.getElementById("release-catalog-status");
    const controller = new AbortController();
    const timeout = window.setTimeout(() => controller.abort(),7000);
    try {
      const response = await fetch("https://api.github.com/repos/" + repo + "/releases?per_page=50",{
        headers:{"Accept":"application/vnd.github+json"},signal:controller.signal,cache:"no-store"
      });
      if (!response.ok) return;
      const selected = selectReleases(await response.json());
      renderAndroid(selected.android);
      renderWindows(selected.windows);
      if (selected.android && selected.windows) status.textContent = "نسخه‌های منتشرشده از گیت‌هاب بررسی شدند.";
    } catch (_) {
      // Verified static platform-specific fallback links remain available.
    } finally {
      clearTimeout(timeout);
    }
  }
  loadReleases();
})();
