// Public release metadata only. Never infer one platform's release from another.
export const repo = "hazhanhasani/noraproxy";
const prefix = "https://github.com/" + repo + "/releases/download/";
const androidFloor = [0, 3, 8], windowsFloor = [0, 2, 6];
const versionPattern = "(0|[1-9]\\d*)\\.(0|[1-9]\\d*)\\.(0|[1-9]\\d*)";
const androidTag = new RegExp("^v" + versionPattern + "$");
const windowsTag = new RegExp("^windows-(preview-)?v" + versionPattern + "$");

function compare(a,b) {
  for (let i=0;i<3;i++) if (a[i] !== b[i]) return a[i] > b[i] ? 1 : -1;
  return 0;
}
function safeGithubAsset(asset, tag, name) {
  return asset?.state === "uploaded" && Number.isSafeInteger(asset.size) &&
    asset.size > 0 && asset.name === name && asset.browser_download_url === prefix + tag + "/" + name;
}
function verifiedPair(release, name) {
  const match = (name) => release.assets.filter(a => safeGithubAsset(a, release.tag_name, name));
  const files=match(name), hashes=match(name + ".sha256");
  if (files.length !== 1 || hashes.length !== 1 || hashes[0].size > 4096) return null;
  return {asset:files[0], checksum:hashes[0]};
}
function metadata(release, parts) {
  return {tag:release.tag_name, version:parts.join("."), parts,
    publishedAt:release.published_at, body:release.body};
}

export function selectReleases(feed) {
  let android=null, stable=null, preview=null;
  if (!Array.isArray(feed)) return {android:null,windows:null};
  for (const release of feed) {
    if (release?.draft !== false || typeof release.tag_name !== "string" ||
        !Array.isArray(release.assets)) continue;
    const a=androidTag.exec(release.tag_name);
    if (a && release.prerelease === false) {
      const parts=a.slice(1).map(Number);
      if (!parts.every(Number.isSafeInteger) || compare(parts,androidFloor)<0 ||
          (android && compare(parts,android.parts)<=0)) continue;
      const version=parts.join(".");
      const full=verifiedPair(release,"NoraProxy-"+version+".apk");
      if (!full) continue;
      const packages=[{...full, label:"جامع · همهٔ پردازنده‌ها"}];
      for (const abi of ["arm64-v8a","armeabi-v7a","x86_64","x86"]) {
        const lite=verifiedPair(release,"NoraLite-"+version+"-"+abi+".apk");
        if (lite && lite.asset.size < full.asset.size) packages.push({...lite,label:"\u2066"+abi+"\u2069"});
      }
      android={...metadata(release,parts),packages};
      continue;
    }
    const w=windowsTag.exec(release.tag_name);
    if (!w) continue;
    const isPreview=Boolean(w[1]);
    if (release.prerelease !== isPreview) continue;
    const parts=w.slice(2).map(Number), version=parts.join(".");
    if (!parts.every(Number.isSafeInteger) || compare(parts,windowsFloor)<0) continue;
    if (isPreview) {
      if (preview && compare(parts,preview.parts)<=0) continue;
      const combined=verifiedPair(release,"NoraProxy-Xray-Setup-"+version+"-win-x64.exe");
      const desktop=verifiedPair(release,"NoraProxy-Setup-"+version+"-win-x64.exe");
      if (combined && desktop) preview={...metadata(release,parts),channel:"preview",...combined,desktop};
    } else {
      if (stable && compare(parts,stable.parts)<=0) continue;
      const msi=verifiedPair(release,"NoraProxy-Setup-"+version+"-win-x64.msi");
      if (msi) stable={...metadata(release,parts),channel:"stable",...msi};
    }
  }
  return {android,windows:stable || preview};
}
