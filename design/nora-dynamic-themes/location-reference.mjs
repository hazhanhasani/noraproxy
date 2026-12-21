import catalog from "./location-catalog.json" with { type: "json" };

const earthKm = 6371.0088;
const radians = Math.PI/180;
const stepDegrees = 0.01;
// Maximum movement along one meridian then one parallel when rounding both axes.
const roundingMarginKm = earthKm*radians*stepDegrees;
const maxThemeAccuracyMeters = 50000;
const slugPattern = /^[a-z][a-z0-9]*(?:-[a-z0-9]+)*$/;
const countryCode = v => typeof v==="string" && /^[A-Z]{2}$/.test(v) && v!=="ZZ";
const slug = v => typeof v==="string" && v.length<=48 && slugPattern.test(v);
const record = value => value!==null && typeof value==="object" &&
  (Object.getPrototypeOf(value)===Object.prototype || Object.getPrototypeOf(value)===null);
const bounded = (n,min,max) => Number.isFinite(n) && n>=min && n<=max;
const round = n => Math.round(n/stepDegrees)*stepDegrees;
const areaKey = (country,region) => country+"/"+region;
const regionScenes = new Map(catalog.regions.map(a=>[areaKey(a.country,a.region),a.sceneId]));

function distanceKm(latA,lonA,latB,lonB) {
  const a=latA*radians, b=latB*radians;
  const deltaLat=(latB-latA)*radians, deltaLon=(lonB-lonA)*radians;
  const h=Math.sin(deltaLat/2)**2+Math.cos(a)*Math.cos(b)*Math.sin(deltaLon/2)**2;
  return 2*earthKm*Math.asin(Math.sqrt(Math.min(1,Math.max(0,h))));
}

function shape(scope="none",country=null,region=null,city=null,sceneId="nora",hemisphere=null) {
  return {scope,country,region,city,sceneId,hemisphere};
}

/**
 * No I/O, storage, or diagnostics. To be called only after foreground OS consent.
 * Pass null after permission loss; optional sameFixArea must be from verified local
 * boundaries for this fix, never IP, VPN, locale, previous fix, or user preference.
 */
export function resolveRegionalTheme(fix,sameFixArea=null) {
  if (!record(fix) || !bounded(fix.latitude,-90,90) || !bounded(fix.longitude,-180,180) ||
      !Number.isFinite(fix.accuracyMeters) || fix.accuracyMeters<=0 ||
      fix.accuracyMeters>maxThemeAccuracyMeters) return shape();
  const lat=round(fix.latitude), lon=round(fix.longitude);
  const uncertaintyKm=fix.accuracyMeters/1000+roundingMarginKm;
  const equatorKm=Math.abs(lat)*radians*earthKm;
  const hemisphere=equatorKm>uncertaintyKm ? lat<0?"south":"north" : null;
  const country=record(sameFixArea) && countryCode(sameFixArea.country)?sameFixArea.country:null;
  const region=country && slug(sameFixArea.region)?sameFixArea.region:null;
  const neighborhoods=catalog.cities
    .map(city=>({city,distance:distanceKm(lat,lon,city.latitude,city.longitude)}))
    .filter(x=>x.distance-uncertaintyKm<=x.city.radiusKm);
  if (neighborhoods.length===1) {
    const {city,distance}=neighborhoods[0];
    if (distance+uncertaintyKm<city.radiusKm &&
        (!country || country===city.country) && (!region || region===city.region)) {
      return shape("city",city.country,city.region,city.id,city.id,hemisphere);
    }
  }
  if (region) return shape("region",country,region,null,regionScenes.get(areaKey(country,region))??"nora",hemisphere);
  if (country) return shape("country",country,null,null,"nora",hemisphere);
  return shape("none",null,null,null,"nora",hemisphere);
}

/** Apply geographic filter to an already schema-validated rule; no matching by display names. */
export function matchesRegionalTarget(location,rule) {
  if (!record(rule)) return false;
  const hasCountry=Object.hasOwn(rule,"country"), hasRegion=Object.hasOwn(rule,"region"), hasCity=Object.hasOwn(rule,"city");
  if ((hasCountry && !countryCode(rule.country)) || (hasRegion && !slug(rule.region)) ||
      (hasCity && !slug(rule.city)) || ((hasRegion || hasCity) && !hasCountry)) return false;
  return (!hasCountry || location?.country===rule.country) &&
    (!hasRegion || location?.region===rule.region) && (!hasCity || location?.city===rule.city);
}
