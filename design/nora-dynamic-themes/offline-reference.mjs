// Permission-free reference for the visual preview and native parity fixtures.
// Callers supply the civil date/time in the current OS timezone, not a UTC instant.
const calendar = new Intl.DateTimeFormat('en-u-ca-persian-nu-latn', {
  timeZone: 'UTC', month: 'numeric', day: 'numeric',
});
if (calendar.resolvedOptions().calendar !== 'persian') {
  throw new Error('The preview requires the host ICU Persian calendar');
}

const seasons = ['winter', 'spring', 'summer', 'autumn'];
const phases = [
  [23, 'midnight'], [19, 'evening'], [17, 'sunset'], [14, 'afternoon'],
  [11, 'noon'], [7, 'morning'], [6, 'sunrise'], [5, 'dawn'], [0, 'midnight']
];

export function resolveOffline(wall, latitude = null) {
  if (typeof wall !== 'string' || !/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/.test(wall)) return null;
  const instant = new Date(wall + ':00Z'); // UTC is only a platform-neutral calendar carrier.
  if (Number.isNaN(instant.valueOf()) || instant.toISOString().slice(0, 16) !== wall) return null;
  const month = instant.getUTCMonth() + 1;
  const hour = instant.getUTCHours();
  const south = Number.isFinite(latitude) && latitude >= -90 && latitude < 0;
  const season = seasons[(Math.floor(month / 3) + (south ? 2 : 0)) % 4];
  const daypart = phases.find(([start]) => hour >= start)[1];
  const parts = Object.fromEntries(calendar.formatToParts(instant).map(({type, value}) => [type, Number(value)]));
  let occasion = null;
  if ((parts.month === 9 && parts.day === 30 && hour >= 18) ||
      (parts.month === 10 && parts.day === 1 && hour < 6)) occasion = 'yalda';
  else if (parts.month === 1 && parts.day <= 3) occasion = 'nowruz';
  else if ((month === 1 && instant.getUTCDate() === 1) ||
    (month === 12 && instant.getUTCDate() === 31 && hour >= 18)) occasion = 'new-year';
  return {season, daypart, occasion};
}
