import {DurableObject} from "cloudflare:workers";
import {openWeatherAuthority,maintainWeatherAlarm} from "./coordinator.mjs";

// A binding-only SQLite Durable Object class; not a Worker entry point. Do not expose via HTTP.
export class NoraThemeWeatherAuthority extends DurableObject {
  #state;
  #authority;
  constructor(ctx,env) {
    super(ctx,env);
    this.#state=ctx;
    this.#authority=openWeatherAuthority(ctx);
  }

  #maintain() {
    return this.#state.blockConcurrencyWhile(()=>maintainWeatherAlarm(this.#authority,this.#state.storage));
  }

  async acquire(id) {
    try {
      const token=this.#authority?.acquire(id);
      if (!token || !await this.#maintain()) return null;
      return token;
    } catch {return null;}
  }

  async finish(id,token,settlement) {
    try {
      if (this.#authority?.finish(id,token,settlement)!==true) return false;
      return await this.#maintain();
    } catch {return false;}
  }

  async alarm() {
    if (this.#authority && !await this.#maintain()) throw new Error("Weather admission maintenance failed");
  }

  fetch() {return new Response(null,{status:404});}
}
