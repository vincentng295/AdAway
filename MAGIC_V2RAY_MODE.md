# Magic V2Ray mode (replaces root mode)

- `AdBlockMethod.ROOT` -> `MAGIC_V2RAY` (same stored code 1, so old root users migrate automatically).
- `model/magicv2ray/MagicV2RayModel`: apply() asks Magic V2Ray for a temporary session.
  - node: the user's node if Magic V2Ray is connected through one (`nodeid://`), else `freedom://localhost`.
  - overrides: `traffic.sniffing=true`, `traffic.dnsViaProxy=true`, `traffic.hijackDns=true`,
    `hosts` (mode `merge`) = redirected hosts only; blocked hosts are in the `.dat` database.
  - Magic V2Ray API level 3+ is required (`MagicV2Ray.Info.isSupported()`): blocked hosts go into an on-device `geoadaway.dat`, so there is no host limit. An older Magic V2Ray gets `MAGIC_V2RAY_OUTDATED` and a link to https://magicv2ray.vercel.app to update.
  - foreground: activity intent (confirmation dialog); background: broadcast (tap-to-review notification, no `nodeid://`).
- Removed: RootModel, libsu, tcpdump + webserver modules, PrefsRootFragment, hosts-file/root UI.
- Not built here (no Android SDK): run `./gradlew assembleDebug`. Host test: `MagicOverridesTest`.
