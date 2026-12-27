# NigX

NigX is a [Morphe](https://morphe.software/) patch bundle for X on Android, based on [Piko v3.13.0](https://github.com/crimera/piko/tree/6cde4acca8dea302d0ec2ac4d1a7ed7f2230e421). It adds:

- **Account location filter** — hide posts by the country or region X reports in **About this Account**.
- **Hide Elon Musk in For You** — dedicated toggle to hide Elon Musk’s posts in the For You feed.
- **Remove promoted content** — upstream Piko ad filtering.

## Quick install (Android)

> No pre-patched X APK is distributed in this repo because X’s APK is proprietary. Apply the `.mpp` patch bundle to your own X APK/APKM using Morphe Manager.

1. Download [`release/piko-feed-filters-3.13.0.mpp`](release/piko-feed-filters-3.13.0.mpp) and install [Morphe Manager](https://morphe.software/).
2. In Morphe Manager, open **Patch bundles** and add the downloaded `.mpp` as a local patch source (see [Morphe’s guide](https://github.com/MorpheApp/morphe-manager/blob/main/docs/patch-sources.md)).
3. Pick an Android X APK or APKM for a supported version (see [Compatibility](#compatibility) below).
4. Enable the patches you want:
   - **NewX: Clone** *(recommended — installs alongside the official X app)*
   - **NewX: Remove ads**
   - **NewX: Hide Elon Musk in For You**
   - **NewX: Filter by account location**
5. Patch and install from Morphe Manager.
6. Open **NigX Settings → Content** in the patched app:
   - Turn on **Hide Elon Musk in For You**, and/or
   - Enter a JSON array such as `["IN", "BR", "South Asia"]` in **Blocked account countries and regions** (`[]` disables it).

See [`release/README.md`](release/README.md) for the short install card.

## Compatibility

| Requirement | Supported |
| --- | --- |
| **Android OS** | **Android 10 (API 29) and newer** (`minSdk = 29`, compiled against SDK 36) |
| **X (NewX) APK/APKM** | `12.48.1-prod.01`, `12.49.0-prod.01`, `12.50.0-prod.01`, `12.53.0-prod.01` |

- Android 9 (API 28) and older are not supported for NewX.
- X updates can break bytecode matching in `AccountLocationPatch.kt` or rename timeline enum values; see [docs/ACCOUNT_LOCATION.md](docs/ACCOUNT_LOCATION.md) for details (including notes on X `12.54.3`).

## Repository layout

Standard Gradle/Morphe paths are kept intact so `./gradlew buildAndroid` works out of the box.

```text
.
├── release/                      # Ready-to-install .mpp bundle + quick install guide
│   ├── piko-feed-filters-3.13.0.mpp
│   └── README.md
├── docs/                         # Full source diff vs Piko v3.13.0 & technical notes
│   ├── piko-feed-filters.patch   # Combined diff of all NigX changes on Piko v3.13.0
│   ├── ACCOUNT_LOCATION.md       # Lookup design, APK findings, and caveats
│   ├── about_login_token_patch.md
│   └── twitter_deep_links.md
├── patches/                      # Kotlin Morphe patch definitions & Android resources
│   └── src/main/kotlin/app/crimera/patches/newx/
├── extensions/                   # Java code injected into the patched Android app
│   └── newx/src/main/java/app/morphe/extension/newx/
├── build.gradle.kts              # Root Gradle config
├── settings.gradle.kts           # Gradle repositories & Morphe plugin config
├── patches-bundle.json           # Morphe bundle metadata
├── LICENSE                       # GPLv3 license
└── NOTICE                        # Attribution notice (required by GPLv3 §7(b))
```

## Source code guide (what changed from Piko v3.13.0)

Most of the 61 files in [`docs/piko-feed-filters.patch`](docs/piko-feed-filters.patch) are `Piko`/`NewX` → `NigX` branding and localization string updates. The actual feature code lives in these files:

### New files

| File | Purpose |
| --- | --- |
| [`patches/src/main/kotlin/app/crimera/patches/newx/timeline/postfilter/AccountLocationPatch.kt`](patches/src/main/kotlin/app/crimera/patches/newx/timeline/postfilter/AccountLocationPatch.kt) | Finds X’s `AboutProfile` lookup/mapper in bytecode and wires up hooks |
| [`extensions/newx/src/main/java/app/morphe/extension/newx/timeline/AccountLocationFilter.java`](extensions/newx/src/main/java/app/morphe/extension/newx/timeline/AccountLocationFilter.java) | On-device lookup queue, cache, cooldowns, and country/region matching |
| [`extensions/newx/src/test/java/app/morphe/extension/newx/timeline/AccountLocationFilterTest.java`](extensions/newx/src/test/java/app/morphe/extension/newx/timeline/AccountLocationFilterTest.java) | Unit tests for location parsing and matching |
| [`extensions/newx/src/test/java/app/morphe/extension/newx/timeline/HideElonMuskTest.java`](extensions/newx/src/test/java/app/morphe/extension/newx/timeline/HideElonMuskTest.java) | Unit tests for the Elon Musk For You filter |

### Modified functional files

| File | Change |
| --- | --- |
| [`extensions/newx/src/main/java/app/morphe/extension/newx/timeline/NewXTimelineFilter.java`](extensions/newx/src/main/java/app/morphe/extension/newx/timeline/NewXTimelineFilter.java) | Integrates account location filtering and the Elon Musk author-ID (`44196397`) check into the timeline pass |
| [`patches/src/main/kotlin/app/crimera/patches/newx/timeline/TimelineFilterPatch.kt`](patches/src/main/kotlin/app/crimera/patches/newx/timeline/TimelineFilterPatch.kt) | Passes `timelineType` into `filterTimelineItems` so feed-specific rules work |
| [`patches/src/main/kotlin/app/crimera/patches/newx/timeline/postfilter/PostFilterPatch.kt`](patches/src/main/kotlin/app/crimera/patches/newx/timeline/postfilter/PostFilterPatch.kt) | Replaces the upstream keyword filter patch with `newXHideElonMuskPatch` |
| [`patches/src/main/kotlin/app/crimera/patches/newx/misc/clone/ClonePatch.kt`](patches/src/main/kotlin/app/crimera/patches/newx/misc/clone/ClonePatch.kt) | Sets the default cloned app label to `NigX` |
| [`extensions/newx/build.gradle.kts`](extensions/newx/build.gradle.kts) | Adds `compileOnly("org.jetbrains.kotlin:kotlin-stdlib:2.4.21")` for Kotlin coroutine types |
| [`patches/src/main/resources/newx/settings/drawable/piko_ic_vector_settings_stroke.xml`](patches/src/main/resources/newx/settings/drawable/piko_ic_vector_settings_stroke.xml) | Updates the settings icon |

For the full combined diff (including string/branding updates), open [`docs/piko-feed-filters.patch`](docs/piko-feed-filters.patch). For the account-location lookup design and limitations, see [`docs/ACCOUNT_LOCATION.md`](docs/ACCOUNT_LOCATION.md).

## Building from source

1. Set up the Android SDK and Gradle credentials per the [Morphe build documentation](https://github.com/MorpheApp/morphe-documentation). (Note: [`settings.gradle.kts`](settings.gradle.kts) pulls `piko-patches-library` and `morphe-bytecode` from GitHub Packages using `gpr.user`/`gpr.key` or `GITHUB_ACTOR`/`GITHUB_TOKEN`.)
2. Run:
   ```bash
   ./gradlew buildAndroid
   ```
3. The built `.mpp` bundle is written under `patches/build/libs/`.

## License & attribution

This repository modifies [Piko v3.13.0](https://github.com/crimera/piko/tree/6cde4acca8dea302d0ec2ac4d1a7ed7f2230e421) and is licensed under the **GNU General Public License v3.0** — see [`LICENSE`](LICENSE) and [`NOTICE`](NOTICE). Retain `NOTICE` in all source and derivative distributions.
