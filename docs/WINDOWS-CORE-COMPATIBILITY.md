# NoraProxy Windows compatibility matrix

This is the Windows import-to-tunnel surface, not a catalog of all features in an upstream engine. A row marked **accepted** means Nora can build a constrained outbound; it does not mean the destination is reachable. The runtime verifies the connection separately.

## Engine and formats

- The combined Windows Runtime integrates the Nora helper against [the pinned Xray commit](https://github.com/XTLS/Xray-core/tree/676eaf66f8f05d4d558ee7a74b4736623d3feeb9), with the Windows artifact and Wintun verified in the Windows helper workflow. The app advertises Xray 26.11.9. The name of a protocol in a subscription is not evidence that the bundled helper can launch it.
- sing-box is **not wired as a Windows connection engine**. Its [outbound documentation](https://sing-box.sagernet.org/en/docs/configuration/outbound/) describes upstream support, not support in Nora. There is no automatic engine fallback.
- Individual supported share links and subscriptions containing those links can produce runnable profiles. Finding an outbound in JSON does not authorize running the arbitrary JSON as the privileged broker's config. JSON entries are not selectable for connection. In particular, a sing-box JSON import is not proof of sing-box execution. Clash YAML and arbitrary Xray/sing-box engine settings are not enabled as runtime input.
- The broker derives one restricted outbound from validated input. Unknown options are rejected, not stripped to make a connection pass. New support must retain equivalent semantics and certificate verification.

| Profile | Status in this Windows build | Supported configuration |
| --- | --- | --- |
| VLESS | Accepted subset | Verified TLS or REALITY; TCP/RAW, WS, gRPC, XHTTP (including SplitHTTP share alias), HTTPUpgrade. REALITY only RAW/XHTTP/gRPC; Vision only RAW. Strictly constrained parameters. |
| Trojan | Accepted subset | Verified TLS; same transport set excluding unsupported security combinations. |
| VMess | Accepted subset | Version 2, alterId 0, verified TLS; TCP/RAW or WS; allowlisted cipher/fingerprint. |
| Shadowsocks | Accepted subset | Supported old and SIP002-style links, no external plugins. AES-128-GCM, AES-256-GCM and ChaCha20-IETF-Poly1305. |
| Shadowsocks 2022 | Not enabled | Cipher key and URI formats are not admitted by the Windows share builder. |
| WireGuard | Accepted subset | Standalone, validated native config with one peer and full IPv4 route; optional full IPv6 route, no listening profile. Uses the bundled helper pathway where available. |
| SSH | Accepted subset | Standalone native profile; separately verified path for TCP and DNS-over-TCP, not a generic UDP tunnel. |
| Hysteria/Hysteria2, TUIC | Not enabled | No runnable Nora Windows mapping; seeing a recognized import, where available, does not imply a connection. |
| External SOCKS/HTTP/HTTPS, other transports or modes | Not enabled for share links | The internal SSH-to-loopback SOCKS interface is not an external proxy feature. |
| Archived profiles | Stored when previously available, not runnable | No changed archive behavior. |

The upstream [transport index](https://xtls.github.io/en/config/transports/index.html), [REALITY combinations](https://xtls.github.io/en/config/transports/reality.html), [gRPC settings](https://xtls.github.io/en/config/transports/grpc.html) and [HTTPUpgrade settings](https://xtls.github.io/en/config/transports/httpupgrade.html) are useful references; the stricter allowlist in Nora determines what is accepted. A typed rejection displays fixed Persian diagnostic copy, not the share URI, address, password, UUID, key or a user-supplied field.

## Verification levels

- Windows source tests cover synthetic input, emitted JSON, accepted and rejected settings, and safe diagnostic copy. They do not prove all real provider transports.
- The pinned helper and Windows end-to-end loopbacks should be run on a disposable Windows CI runner. A pass cannot be extrapolated to all supported transport/security combinations or arbitrary provider endpoints.
- Adding another engine requires pinned binary or source provenance, license/packaging review, a safe config builder and ownership, and Windows route/DNS tests. Do not silently downgrade transport security or substitute another core.
