import themes from './worker.mjs';
import {makeWeatherGateway} from '../theme-weather/gateway.mjs';
import {singletonWeatherGate} from '../theme-weather/coordinator.mjs';
export {NoraThemeWeatherAuthority} from '../theme-weather/coordinator-cloudflare.mjs';

// The public forecast endpoint has no access to the D1 dashboard or its administrator.
export default {
  async fetch(request,env,ctx) {
    const url=new URL(request.url);
    if(url.origin!==env.PUBLIC_ORIGIN) return new Response(null,{status:404});
    if(url.pathname!=='/v1/weather') return themes.fetch(request,env,ctx);
    // Provisioning a binding is not approval to send cells to the provider.
    if(env.WEATHER_ENABLED!=='true' || typeof env.WEATHER_AUTHORITY?.getByName!=='function')
      return new Response(null,{status:503,headers:{'Cache-Control':'no-store'}});
    try {
      return await makeWeatherGateway({
        cache:caches.default,cacheOrigin:env.PUBLIC_ORIGIN,
        gate:singletonWeatherGate(env.WEATHER_AUTHORITY),
        fetchMet:(target,{headers,signal})=>fetch(target,{method:'GET',redirect:'manual',headers,signal})
      })(request);
    } catch {return new Response(null,{status:204,headers:{'Cache-Control':'no-store'}});}
  },
  scheduled:themes.scheduled
};

import {DurableObject} from 'cloudflare:workers';

// An alarm is armed only by an owner action. D1 remains authoritative after a cancel or race.
export class NoraThemePublisher extends DurableObject {
  async arm() {
    await this.ctx.blockConcurrencyWhile(async () => {
      const row = await this.env.THEME_DB.prepare(
        'SELECT pending_ms,expires_ms FROM theme_state WHERE id=1').first();
      const renewal = row?.expires_ms ? row.expires_ms - 7*86400000 : Infinity;
      const due = Math.min(row?.pending_ms ?? Infinity, renewal);
      if (Number.isFinite(due)) await this.ctx.storage.setAlarm(Math.max(Date.now()+1000, due));
      else await this.ctx.storage.deleteAlarm();
    });
  }
  async alarm() {
    await themes.scheduled({scheduledTime:Date.now()},this.env);
    await this.arm();
  }
  fetch() {return new Response(null,{status:404});}
}
