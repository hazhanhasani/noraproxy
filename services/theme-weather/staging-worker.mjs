import {makeStagingWeatherWorker} from "./staging-composition.mjs";
export {NoraThemeWeatherAuthority} from "./coordinator-cloudflare.mjs";

// No standalone public/production mode. This module has no deployment configuration.
export default {
  fetch(request,env,ctx){
    const handle=makeStagingWeatherWorker({
      cache:globalThis.caches?.default,
      fetchMet:(url,init)=>globalThis.fetch(url,init)
    });
    return handle(request,env,ctx);
  }
};
