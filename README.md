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
2. **The patch file (`nigx.mpp`)** — scroll down to **Releases** section on this page, then tap on the latest version to download it

### Step 2: Add the patch file to Morphe
1. Tap **Sources**
2. Tap **+**
3. Select **patch source files**
4. Select nigx.mpp from your **downloads** folder and press **add**

### Step 3: Install and patch X
You need the **installer file** (.apk) not just the X app from the Play Store. You do **not** need regular X installed beforehand.

1. After adding nigx.mpp **X** should appear in the apps menu, open it
2. Tap **Yes, help me find it**
3. Download the **X .apk** file from **APKMirror.com**
4. Select the **.apk** file and wait for it to apply the patches

### Step 4: Patch and install X

1. In Morphe Manager, select the **X app file** you downloaded in Step 2.
2. Turn on the options you want:
   - **NewX: Clone** *(recommended — keeps your normal X app too)*
   - **NewX: Remove ads**
   - **NewX: Hide Elon Musk in For You**
   - **NewX: Filter by account location**
3. Tap **Patch**, wait for it to finish
4. If you still have the original X app on your phone Morphe will ask you to uninstall it so it can install NigX
5. If prompted with changing the settings to allow installs, **allow**


### Step 5: Turn on your filters
1. Log into X
1. Open the new X app called "NigX"
2. Go to **NigX Settings → Content**
3. Flip on **Hide Elon Musk in For You** if you want
4. And/or type countries or regions to block like this:
   ```text
   ["India", "Nigeria", "South Asia"]
   ```
   *(Leave it as `[]` to turn location blocking off.)*

A lot of countries known for coalposting are disabled by default 😉
Since NigX is built on top of Piko it also contains a lot of quality of life Piko patches. If you want to remove these you must enable **Expert Mode** inside the Morphe settings and individually disable the patches under X.

---

## For developers

- **Patch source code:** [`patches/src/main/kotlin/app/crimera/patches/newx/timeline/postfilter/`](patches/src/main/kotlin/app/crimera/patches/newx/timeline/postfilter/)
- **Filter logic:** [`AccountLocationFilter.java`](extensions/newx/src/main/java/app/morphe/extension/newx/timeline/AccountLocationFilter.java) · [`NewXTimelineFilter.java`](extensions/newx/src/main/java/app/morphe/extension/newx/timeline/NewXTimelineFilter.java)
- **Full diff vs Piko v3.13.0:** [`docs/piko-feed-filters.patch`](docs/piko-feed-filters.patch)
- **Technical notes:** [`docs/ACCOUNT_LOCATION.md`](docs/ACCOUNT_LOCATION.md)
- **Rebuild:** `./gradlew buildAndroid` (output goes to `patches/build/libs/`)

Based on [Piko v3.13.0](https://github.com/crimera/piko/tree/6cde4acca8dea302d0ec2ac4d1a7ed7f2230e421) · Licensed under **GPLv3** — see [`LICENSE`](LICENSE) and [`NOTICE`](NOTICE).
