import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {test} from 'node:test';
import {resolveOffline} from './offline-reference.mjs';

const cases = JSON.parse(readFileSync(new URL('./offline-cases.json', import.meta.url), 'utf8'));

for (const {name, wall, latitude, ...result} of cases) {
  test(name, () => assert.deepEqual(resolveOffline(wall, latitude), result));
}

test('invalid wall times fall back to the brand, never rolling into a different occasion', () => {
  for (const wall of ['2026-02-30T11:00', '2026-01-01T24:00', '2026-01-01T00:00Z', null]) {
    assert.equal(resolveOffline(wall), null);
  }
});

test('unavailable latitude does not require location to choose an offline season', () => {
  const wall = '2026-07-01T15:00';
  for (const latitude of [undefined, null, 91, -91, NaN, '-45']) {
    assert.equal(resolveOffline(wall, latitude).season, 'summer');
  }
});
