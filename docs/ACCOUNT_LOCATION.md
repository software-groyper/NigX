# Account Location Filter Notes

Technical background and design notes for **NewX: Filter by account location**. For install instructions and the source map, see the [main README](../README.md).

## How the filter works

Select **NewX: Filter by account location** when applying the bundle in Morphe. In the patched X app, open **NigX Settings → Content → Blocked account countries and regions** and enter a JSON array such as `["IN", "BR", "South Asia"]`.

- An empty array (`[]`) disables location filtering.
- Accepts English country names, ISO two-letter country codes, or supported region names.
- A selected region matches both its own label and its member countries (membership table follows Unicode CLDR 48 / ICU 78).
- A selected country matches only that country (a region-only label lacks country precision).

### Lookup and caching behavior

- Stores up to **50,000** resolved `(authorId → code)` entries on device (`nigx_account_locations.cache` in `getNoBackupFilesDir()`) for **60 days**.
- Queries the shared Cloudflare Worker + D1 cache (`https://location-cache.nigx-cache.workers.dev`) in batches of up to 90 IDs before falling back to X’s native `AboutProfileQuery`.
- Uploads newly resolved `(id, code)` pairs from X back to the Worker in batches of up to 50.
- The local X background queue holds up to 24 IDs and starts at most one lookup every 5 seconds.
- Only actual lookup errors clear the X queue and pause for 1 minute; accounts with missing/empty labels keep the queue moving.
- Also captures data from native **About this Account** requests.
- Current implementation checks the outer post author (`getPostAuthorId`); quoted post cards inside quote-posts are not collapsed separately yet.

### Coverage and fallback behavior

- Surfaces: For You, Following (`FOLLOWING`, `RANKED_FOLLOWING`), post search (`SEARCH_TOP`, `SEARCH_LATEST`, `SEARCH_MEDIA`), profile posts (`USER_PROFILE_*`), and replies (`CONVERSATION`, `HIDDEN_REPLIES`).
- A post stays visible while the lookup is pending or when the label is missing, expired, failed, or does not match the author ID.
- Newly resolved matches take effect the next time X processes the timeline (for example, on refresh).
- Runtime verification on all five surfaces is still pending.

## Static inspection findings (X 12.54.3 APK)

The timeline author model does not expose the **About this Account** label directly, so the patch uses X’s native profile lookup keyed by numeric account ID:

| Android evidence | What it establishes |
| --- | --- |
| `AboutProfileQuery` takes `rest_id`; `AboutProfileByScreenNameQuery` takes a handle. | NewX has a native lookup by stable account ID. These two About Profile queries were the only embedded GraphQL query documents found with `account_based_in` in the inspected base APK. |
| The profile repository maps the returned `rest_id` and `about_profile.account_based_in` into one result containing `MinimalUser` and an About Profile model. | A supported-build patch can look for a typed repository result and associate the label with the returned author ID. The ordinary `MinimalUser` has no account-base field. |
| `created_country` and `location_accurate` are distinct fields on the About Profile response. | Use `account_based_in` for matching. Preserve the accuracy flag as metadata and avoid substituting account creation country or profile text. |

> The connected test device ran X `12.54.3`, which is outside Piko v3.13.0’s declared target range (`12.48.1`–`12.53.0`).

## About X’s account location signal

X’s **About this Account** panel shows the country or region X infers from an account’s aggregated IP addresses; granularity varies by account. The profile’s optional `location` field is self-entered, the account’s Country Setting is private, the public user lookup API only documents `user.fields=location`, and a post’s geotag describes the post. Use only the X-reported account label and treat unavailable labels as unknown. [X Help Center](https://help.x.com/en/managing-your-account/how-to-change-country-settings) · [X user lookup API](https://docs.x.com/x-api/users/get-user-by-username)

## Mobile options comparison

| Target | Findings |
| --- | --- |
| **Android native app** | Piko’s Morphe patches for NewX already filter posts by author verification type and keyword. This patch extends that pipeline with a native lookup for the account-base label. [Piko patches](https://github.com/crimera/piko#readme) · [Maintainer’s location findings](https://github.com/crimera/piko/issues/1921) · [Piko issue list](https://github.com/crimera/piko/issues) |
| **iOS native app** | Stock iOS enforces code signing and validates libraries loaded by an app. A native Android patch cannot extend the App Store copy of X on iOS. [Apple Platform Security](https://support.apple.com/guide/security/app-code-signing-process-sec7c917bf14/web) |
| **Android mobile web** | X-Posed already filters the X web feed by country or region on Firefox for Android. [X-Posed install and filters](https://github.com/xaitax/x-account-location-device#readme) |
| **iOS mobile web** | Safari Web Extensions are supported on iOS via Xcode. X-Posed’s current standalone iOS app provides username lookup only. [Apple Safari Web Extensions](https://developer.apple.com/documentation/safariservices/safari-web-extensions) · [X-Posed iOS notes](https://github.com/xaitax/x-account-location-device#install) |
| **Standalone client** | The official API does not expose the account-base label needed to implement this filter by itself. [X timeline API](https://docs.x.com/x-api/users/get-timeline) · [X user lookup API](https://docs.x.com/x-api/users/get-user-by-username) |

## Design checklist

1. **Verify the input on each pinned NewX build.** Check that representative authors’ lookup responses match what **About this Account** displays across country labels, region-only labels, and unavailable labels.
2. **Filter the five agreed post surfaces.** Validate JSON arrays before saving. A selected region matches its own label and member countries; a selected country matches only that country.
3. **Filter by the author of the displayed content.** Use the original author for reposts. Handle quote posts independently (outer post vs. quoted card). Keep pagination working even when every post on a page is hidden, and verify settings changes, cached posts, and missing labels.
