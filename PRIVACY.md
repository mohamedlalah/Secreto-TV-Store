# Privacy

Secreto TV Store has no account, ads, analytics, crash reporting or tracking.

## What it connects to
- **The catalog host** (`CATALOG_URL`, GitHub Pages) to fetch the signed app list and its signature.
- **The hosts named in the catalog** for each app: release files on `github.com` / `objects.githubusercontent.com`
  and the few official mirrors the catalog allows (for example `mirrors.kodi.tv`, `download.wireguard.com`),
  and artwork. These requests happen when you open a page, install or update an app.
- **Google Play**, only when you press the Google Play button: the store hands the package name to the Play Store
  app on the TV. Nothing else is sent.

These servers see your IP address and normal HTTP request data, as with any download. The store sends no
identifiers, device IDs or usage data.

## What stays on the TV
Settings (language, theme, accent, parental PIN, stream-app filter), the cached catalog and temporary install files.
They stay on the device and are removed when you clear the app's data or uninstall it.

## Permissions
- `INTERNET`: fetch the catalog, artwork and APKs.
- `REQUEST_INSTALL_PACKAGES`, `UPDATE_PACKAGES_WITHOUT_USER_ACTION`: install and update apps you choose.
- `REQUEST_DELETE_PACKAGES`: uninstall apps when you ask.
- Package-visibility queries for `com.android.vending` and for launchable apps, to show "Installed" and "Open"; a voice-search query to offer the TV's speech input. The app list never leaves the TV.

Apps you install have their own privacy policies.
