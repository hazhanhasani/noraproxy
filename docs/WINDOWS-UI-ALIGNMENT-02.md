# Android to Windows UI alignment (Windows 0.1.9 follow-up)

Reference: signed Android tag [v0.2.44](https://github.com/hazhanhasani/noraproxy/blob/v0.2.44/native-vpn/NoraMainScreen.kt) and public Windows [0.1.9](https://github.com/hazhanhasani/noraproxy/tree/windows-preview-v0.1.9/desktop/windows). This improves Windows presentation; it is not a claim of pixel parity or a VPN release.

| Screen | Matched in this draft | Deliberate gaps |
| --- | --- | --- |
| Home and shell | Retain the circuit graphic, motions, four readable RTL tabs and native mouse/window controls from 0.1.9. Count label reflects all saved entries. | Verify rendered compact and maximized layouts; connection modes depend on the Windows engine. |
| Locations | All/favorites/recent, local history and star, actual selected card, protocol and text filters, one-step reset, accurate visible count. | Windows stores profile IDs, not verified country group metadata. No invented flags, live latency or quality scores, or fake smart selection. |
| Subscriptions | Separate subscriptions and configs, actual record counts / empty and search states, compatible existing editing, import using paste or file in one modal. | Stored URL is not an already-fetched group. Usage, group synchronization, and camera/QR/image import need separately tested engines. |
| Settings | Theme on the index with native light/dark/system; real Privacy and Update detail pages and back, no pretend smart-connection control. | Android OS management and unsupported settings remain omitted; reporting is a separate integration. |

Verify all four screens side by side on Windows and Android in light and dark, narrow and maximized, and at 100%, 125%, and 150% Windows scaling. Verify buttons, keyboard and the actual rendering, not only the palette.
