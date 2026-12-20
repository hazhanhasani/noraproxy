/* NoraProxy official site: progressive enhancement only, no analytics or cookies. */
(() => {
  "use strict";

  const repo = "hazhanhasani/noraproxy";
  const releasePrefix = "https://github.com/" + repo + "/releases/download/";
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

  function safeGithubAsset(asset, tag, name) {
    return asset?.state === "uploaded" && Number.isSafeInteger(asset.size) && asset.size > 0 &&
      asset.name === name &&
      asset.browser_download_url === releasePrefix + tag + "/" + name;
  }

  async function loadLatestRelease() {
    if (!versionEl || !sizeEl) return;

    const controller = new AbortController();
    const timeout = window.setTimeout(() => controller.abort(), 7000);
    let data;
    try {
      const response = await fetch(
        "https://api.github.com/repos/" + repo + "/releases/latest",
        {
          headers: { "Accept": "application/vnd.github+json" },
          signal: controller.signal,
          cache: "no-store"
        }
      );
      if (!response.ok) return;
      data = await response.json();
    } catch (_) {
      // Fallback links remain functional if API is blocked or rate-limited.
      return;
    } finally {
      window.clearTimeout(timeout);
    }

    if (!data || data.draft || data.prerelease ||
        typeof data.tag_name !== "string" ||
        !/^v?\d+\.\d+\.\d+$/.test(data.tag_name)) return;

    const assets = Array.isArray(data.assets) ? data.assets : [];
    const version = data.tag_name.replace(/^v/, "");
    const localized = version.replace(/\d/g, (digit) => "۰۱۲۳۴۵۶۷۸۹"[digit]).replaceAll(".", "٫");
    const find = (name) => assets.find((asset) => safeGithubAsset(asset, data.tag_name, name));
    const format = (bytes) => new Intl.NumberFormat("fa-IR", { maximumFractionDigits: 1 })
      .format(bytes / (1024 * 1024)) + " مگابایت";
    const full = find("NoraProxy-" + version + ".apk");
    if (!full) return;
    const packages = [{ asset: full, label: "جامع · همهٔ پردازنده‌ها" }];
    for (const abi of ["arm64-v8a", "armeabi-v7a", "x86_64", "x86"]) {
      const asset = find("NoraLite-" + version + "-" + abi + ".apk");
      if (asset && asset.size < full.size && find(asset.name + ".sha256")) {
        packages.push({ asset, label: "\u2066" + abi + "\u2069" });
      }
    }
    versionEl.textContent = "نسخهٔ " + localized;
    heroRelease.textContent = "نسخهٔ " + localized;
    if (dateEl && data.published_at) {
      const date = new Date(data.published_at);
      if (!Number.isNaN(date.getTime())) {
        dateEl.textContent = new Intl.DateTimeFormat("fa-IR", {
          year: "numeric", month: "long", day: "numeric"
        }).format(date);
      }
    }
    // Browser user agents are unreliable for ABI selection. Universal is the safe default.
    packages.forEach(({ label, asset }, index) => {
      picker.add(new Option(label + " · " + format(asset.size), String(index)));
    });
    function updatePackage() {
      const { asset } = packages[picker.selectedIndex] || packages[0];
      download.href = asset.browser_download_url;
      document.getElementById("file-label").textContent = "دانلود APK";
      sizeEl.textContent = format(asset.size);
      noteEl.textContent = asset === full ? "اندروید ۷ یا بالاتر" :
        format(full.size - asset.size) + " کمتر از بستهٔ جامع";
      const checksum = find(asset.name + ".sha256");
      if (checksum) {
        const link = document.createElement("a");
        link.href = checksum.browser_download_url;
        link.textContent = "دریافت SHA-256";
        noteEl.append(" · ", link);
      }
    }
    field.hidden = packages.length < 2;
    if (!field.hidden) {
      document.getElementById("download-help").textContent =
        "اگر معماری گوشی را می‌دانی، بستهٔ کوچک‌تر مخصوص آن را بگیر. اگر مطمئن نیستی، نسخهٔ جامع را انتخاب کن.";
    }
    picker.addEventListener("change", updatePackage);
    updatePackage();
    if (typeof data.body === "string" && /[\u0600-\u06ff]/.test(data.body)) {
      const changes = document.getElementById("release-changes");
      changes.querySelector("p").textContent = data.body;
      changes.hidden = false;
    }
  }

  function isNewerVersion(a, b) {
    return a.some((part, index) => part > b[index] && a.slice(0, index).every((p, i) => p === b[i]));
  }

  async function loadWindowsStable() {
    const installer = document.getElementById("windows-installer");
    if (!installer) return;
    let releases;
    try {
      const response = await fetch("https://api.github.com/repos/" + repo + "/releases?per_page=50", {
        headers: { "Accept": "application/vnd.github+json" },
        signal: AbortSignal.timeout(7000)
      });
      if (!response.ok) return;
      releases = await response.json();
    } catch (_) {
      return; // Keep the explicitly labeled preview links as fallback.
    }
    if (!Array.isArray(releases)) return;
    let stable = null;
    for (const release of releases) {
      if (release?.draft !== false || release.prerelease !== false) continue;
      const match = /^windows-v((?:0|[1-9]\d*)\.(?:0|[1-9]\d*)\.(?:0|[1-9]\d*))$/.exec(release.tag_name);
      if (!match || !Array.isArray(release.assets)) continue;
      const parts = match[1].split(".").map(Number);
      if (!parts.every(Number.isSafeInteger) || (stable && !isNewerVersion(parts, stable.parts))) continue;
      const name = "NoraProxy-Setup-" + match[1] + "-win-x64.msi";
      const file = release.assets.find(asset => safeGithubAsset(asset, match[0], name));
      const checksum = release.assets.find(asset => safeGithubAsset(asset, match[0], name + ".sha256"));
      if (!file || !checksum || checksum.size > 4096) continue;
      stable = { file, checksum, tag: match[0], version: match[1], parts };
    }
    if (!stable) return;
    document.getElementById("windows-desktop-upgrade").hidden = true;
    document.getElementById("windows-download-label").textContent = "دانلود نصاب ویندوز";
    document.getElementById("windows-checksum").textContent = "بررسی SHA-256";
    document.getElementById("windows-kicker").textContent = "نسخهٔ عمومی پایدار ویندوز";
    document.getElementById("windows-release-detail").textContent = "نسخهٔ پایدار برای ویندوز ۶۴ بیتی (x64).";
    document.getElementById("windows-version").textContent = "نسخهٔ پایدار " +
      stable.version.replace(/\d/g, digit => "۰۱۲۳۴۵۶۷۸۹"[digit]).replaceAll(".", "٫");
    document.getElementById("windows-release-notes").href =
      "https://github.com/" + repo + "/releases/tag/" + stable.tag;
    document.getElementById("windows-checksum").href = stable.checksum.browser_download_url;
    installer.href = stable.file.browser_download_url;
  }

  loadLatestRelease();
  loadWindowsStable();
})();
