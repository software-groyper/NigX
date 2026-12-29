# NigX

### Groyper-made **X** patch for **Android**

Features in the patch:

- **Block posts by account country or region**
- **Hide Elon Musk's posts** in *For You*
- **Remove ads**

> **Android 10 or newer only.** Does not work on iPhone yet.

---

## How to install

### Step 1: Download two things on your phone

1. **Morphe Manager** — the app that installs the patch: [morphe.software](https://morphe.software/)
2. **The patch file (`nigx.mpp`)** — scroll down to the **Releases** section on this page, tap the latest release, and download **`nigx.mpp`**.

### Step 2: Add the patch file to Morphe

1. Open **Morphe Manager** and tap **Sources**.
2. Tap **+**.
3. Select **Patch source files**.
4. Pick **`nigx.mpp`** from your **Downloads** folder and tap **Add**.

### Step 3: Download and patch X

You need the **installer file** (`.apk` or `.apkm`), not just the X app from the Play Store. You do **not** need regular X installed beforehand.

1. After adding `nigx.mpp`, **X** appears in Morphe Manager's **Apps** menu — tap it.
2. Tap **Yes, help me find it** to download a supported **X `.apk`/`.apkm`** (`12.48.1`, `12.49.0`, `12.50.0`, or `12.53.0`) from [APKMirror](https://www.apkmirror.com/apk/x-corp/x/).
3. Select the downloaded X file in Morphe Manager and tap **Patch**.
   - **NewX: Clone**, **NewX: Remove ads**, **NewX: Hide Elon Musk in For You**, and **NewX: Filter by account location** are all enabled by default.
4. Wait for patching to finish, then tap **Install**.
   - If Android asks for permission to install apps from Morphe Manager, tap **Allow**.
   - Because **NewX: Clone** is enabled by default, NigX installs alongside your regular X app.

### Step 4: Configure your filters

1. Open the new **NigX** app and log in to X.
2. Go to **NigX Settings → Content**.
3. Turn on **Hide Elon Musk in For You** if you want (ad removal is already on by default).
4. Under **Blocked account countries and regions**, edit the list (for example, `["India", "Nigeria", "South Asia"]`), or set it to `[]` to turn location blocking off.
   - *(Tip: if X hasn't loaded its profile repository yet, open any one profile's **About this Account** page once per session to start background lookups right away.)*

A lot of countries known for coalposting are blocked by default. 😉
Since NigX is built on top of Piko, it also includes many quality-of-life Piko patches. If you want to remove them, enable **Expert Mode** in Morphe Manager settings and individually disable the patches under **X**.

---

## For developers

- **Patch source code:** [`patches/src/main/kotlin/app/crimera/patches/newx/timeline/postfilter/`](patches/src/main/kotlin/app/crimera/patches/newx/timeline/postfilter/)
- **Filter logic:** [`AccountLocationFilter.java`](extensions/newx/src/main/java/app/morphe/extension/newx/timeline/AccountLocationFilter.java) · [`NewXTimelineFilter.java`](extensions/newx/src/main/java/app/morphe/extension/newx/timeline/NewXTimelineFilter.java)
- **Cloud cache worker:** [`cloud-cache/worker.js`](cloud-cache/worker.js)
- **Original diff vs Piko v3.13.0:** [`docs/piko-feed-filters.patch`](docs/piko-feed-filters.patch)
- **Technical notes:** [`docs/ACCOUNT_LOCATION.md`](docs/ACCOUNT_LOCATION.md)
- **Rebuild:** `./gradlew buildAndroid` (output goes to `patches/build/libs/`)

Based on [Piko v3.13.0](https://github.com/crimera/piko/tree/6cde4acca8dea302d0ec2ac4d1a7ed7f2230e421) · Licensed under **GPLv3** — see [`LICENSE`](LICENSE) and [`NOTICE`](NOTICE).
