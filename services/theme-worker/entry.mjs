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
