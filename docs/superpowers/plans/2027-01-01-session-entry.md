# Session entry regression plan

Goal: once per real app session, not each foreground return. Idle backgrounding never consumes another automatic subscription/ping; cancel in-flight calls on leaving, never auto-retry on return. A genuinely finishing last MainActivity or new process permits a fresh session. Manual refresh and ping remain independent. Rotation or system activity recreation is not an explicit close.

- [ ] Reproduce the old gate's second entry after stop/start using the JVM Kotlin gate test.
- [ ] Separate the visible-work lifecycle from the session admission flag; reset admission only after explicit finish of last main activity (or a new process).
- [ ] Retain existing cancellation/token and manual controls; remove obsolete document-picker exception.
- [ ] Extend the real Android 15 runner to send HOME and return without stopping the process, observe the same ViewModel, no new HTTP or TCP activity, and 156 retained individual routes after the route-list patch.
- [ ] Run JVM/Python/Node/Android regression tests and signed candidate validation. No stable promotion until a beta with this runtime change passes.
