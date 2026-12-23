// Read only GitHub Releases metadata, reuse the website's platform selector,
// and render deterministic local README assets. No remote markup or URL is rendered.
import { readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { selectReleases } from '../site/release-catalog.mjs';

const START = '<!-- nora-release-badges:start -->';
const END = '<!-- nora-release-badges:end -->';
const platformLinks = Object.freeze({
  android: 'https://hazhanhasani.github.io/noraproxy/#download',
  windows: 'https://hazhanhasani.github.io/noraproxy/#windows-download'
});
const digits = '۰۱۲۳۴۵۶۷۸۹';
function faVersion(version) {
  return version.replace(/[0-9]/g, s=>digits[Number(s)]).replaceAll('.', '٫');
}
function versionLabel(release, channel) {
  if (!release || typeof release.version !== 'string' || !/^\d+\.\d+\.\d+$/.test(release.version) ||
      !['stable','preview'].includes(channel)) throw new Error('Unverified release metadata');
  return {
    en: (channel === 'stable' ? 'STABLE' : 'PREVIEW') + ' · v' + release.version,
    fa: (channel === 'stable' ? 'نسخهٔ پایدار' : 'پیش‌نمایش') + ' ' + faVersion(release.version)
  };
}
function renderBadge(platform, label) {
  const android = platform === 'android';
  const display = android ? 'Android' : 'Windows x64';
  const bg = android ? '#102a28' : '#232345';
  const color = android ? '#abebd5' : '#cac5ff';
  const icon = android
    ? 'M15 24h18v9H15z M16 24a8 8 0 0 1 16 0M18 16l2 3m10-3-2 3m-8 3h.1m7.9 0h.1'
    : 'M15 17l18-3v20l-18-3z M15 24h18m-10-8.5v17';
  // Fit even an unusually long (but numerically valid) version in the badge.
  const fit = label.en.length > 19 ? ' textLength="145" lengthAdjust="spacingAndGlyphs"' : '';
  return `<svg xmlns="http://www.w3.org/2000/svg" width="204" height="52" viewBox="0 0 204 52" role="img" aria-labelledby="title description">
  <title id="title">${display} — ${label.en}</title>
  <desc id="description">${label.fa}</desc>
  <rect x=".5" y=".5" width="203" height="51" rx="13" fill="${bg}" stroke="${color}"/>
  <rect x="7" y="7" width="33" height="38" rx="8" fill="${color}" opacity=".07"/>
  <path d="${icon}" fill="none" stroke="${color}" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"/>
  <g font-family="system-ui, -apple-system, Segoe UI, sans-serif">
    <text x="49" y="19" font-size="10" font-weight="700" letter-spacing=".35" fill="${color}"${fit}>${label.en}</text>
    <text x="49" y="37" font-size="16" font-weight="700" fill="#f6f7ff">${display}</text>
  </g>
</svg>\n`;
}
function generatedReadmeBlock(android, windows) {
  return [
    `<a href="${platformLinks.android}"><img src="assets/readme/download-android.svg" alt="اندروید · ${android.fa}" width="204" height="52"></a>`,
    '&nbsp;',
    `<a href="${platformLinks.windows}"><img src="assets/readme/download-windows.svg" alt="ویندوز x64 · ${windows.fa}" width="204" height="52"></a>`,
  ].join('\n');
}
function replaceBlock(readme, block) {
  const first = readme.indexOf(START);
  const last = readme.indexOf(END);
  if (first < 0 || last < first || readme.indexOf(START, first+START.length) !== -1 ||
      readme.indexOf(END, last+END.length) !== -1) throw new Error('README release markers missing or ambiguous');
  return readme.slice(0, first+START.length) + '\n' + block + '\n' + readme.slice(last);
}
function main() {
  const [input, outputDir, readmePath, check, ...extra] = process.argv.slice(2);
  if (!input || !outputDir || !readmePath || extra.length || (check && check !== '--check'))
    throw new Error('Usage: sync_readme_badges.mjs releases-pages.json output-directory README.md [--check]');
  const pages = JSON.parse(readFileSync(input, 'utf8'));
  if (!Array.isArray(pages) || !pages.length || !pages.every(Array.isArray))
    throw new Error('Release feed must contain complete paginated GitHub API arrays');
  const {android,windows} = selectReleases(pages.flat());
  // Keep the entire previously checked-in presentation on incomplete/unavailable data.
  if (!android || !windows) throw new Error('No verified release for one or both platforms; preserving previous badges');
  const a = versionLabel(android, 'stable');
  const w = versionLabel(windows, windows.channel);
  const outputs = [
    [join(outputDir,'download-android.svg'),renderBadge('android',a)],
    [join(outputDir,'download-windows.svg'),renderBadge('windows',w)],
    [readmePath,replaceBlock(readFileSync(readmePath,'utf8'),generatedReadmeBlock(a,w))]
  ];
  if (check) {
    if (outputs.some(([path,content])=>readFileSync(path,'utf8') !== content))
      throw new Error('Generated README presentation differs');
  } else {
    // All incoming metadata and markers have been validated before changing any files.
    for (const [path,content] of outputs) {
      if (readFileSync(path,'utf8') !== content) writeFileSync(path,content);
    }
  }
  console.log(`README release channels: Android=${android.version}; Windows=${windows.channel} ${windows.version}`);
}
try { main(); }
catch (error) {
  console.error(error instanceof Error ? error.message : 'README release refresh failed');
  process.exitCode = 1;
}
