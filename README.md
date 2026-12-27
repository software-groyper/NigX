# NigX

### Groyper made **X** patch for **Android** 

Features in the patch:

- **Block posts by account country or region**
- **Hide Elon Musk's posts** in *For You*
- **Remove ads**

> **Android 10 or newer only.** Does not work on iPhone yet.

---

## How to install

### Step 1: Download two things on your phone

1. **Morphe Manager** — the app that installs the patch: [morphe.software](https://morphe.software/)
2. **The patch file (`nigx.mpp`)** — click [`release/nigx.mpp`](release/nigx.mpp), then tap the **Download** button on GitHub.

### Step 2: Download the X app file (`.apk` or `.apkm`)

You need the **installer file** saved on your phone—not just the X app from the Play Store. You do **not** need regular X installed beforehand.

1. Go to [APKMirror](https://www.apkmirror.com/apk/x-corp/x/) and download one of these exact versions:
   **`12.48.1`** · **`12.49.0`** · **`12.50.0`** · **`12.53.0`**
2. Save the `.apk` or `.apkm` file to your phone's **Downloads** folder. Do not install it yet.

### Step 3: Add the patch to Morphe

1. Open **Morphe Manager**.
2. Tap **Patch bundles**.
3. Add the **`nigx.mpp`** file you downloaded in Step 1.

### Step 4: Patch and install X

1. In Morphe Manager, select the **X app file** you downloaded in Step 2.
2. Turn on the options you want:
   - **NewX: Clone** *(recommended — keeps your normal X app too)*
   - **NewX: Remove ads**
   - **NewX: Hide Elon Musk in For You**
   - **NewX: Filter by account location**
3. Tap **Patch**, wait for it to finish, then tap **Install**.

### Step 5: Turn on your filters

1. Open the new X app called "NigX".
2. Go to **NigX Settings → Content**.
3. Flip on **Hide Elon Musk in For You** if you want
4. And/or type countries or regions to block like this:
   ```text
   ["India", "Nigeria", "South Asia"]
   ```
   *(Leave it as `[]` to turn location blocking off.)*

A lot of countries known for coalposting are disabled by default 😉

---

## For developers

- **Patch source code:** [`patches/src/main/kotlin/app/crimera/patches/newx/timeline/postfilter/`](patches/src/main/kotlin/app/crimera/patches/newx/timeline/postfilter/)
- **Filter logic:** [`AccountLocationFilter.java`](extensions/newx/src/main/java/app/morphe/extension/newx/timeline/AccountLocationFilter.java) · [`NewXTimelineFilter.java`](extensions/newx/src/main/java/app/morphe/extension/newx/timeline/NewXTimelineFilter.java)
- **Full diff vs Piko v3.13.0:** [`docs/piko-feed-filters.patch`](docs/piko-feed-filters.patch)
- **Technical notes:** [`docs/ACCOUNT_LOCATION.md`](docs/ACCOUNT_LOCATION.md)
- **Rebuild:** `./gradlew buildAndroid` (output goes to `patches/build/libs/`)

Based on [Piko v3.13.0](https://github.com/crimera/piko/tree/6cde4acca8dea302d0ec2ac4d1a7ed7f2230e421) · Licensed under **GPLv3** — see [`LICENSE`](LICENSE) and [`NOTICE`](NOTICE).
