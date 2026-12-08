# YourStar

Goes through the open-source apps installed on your phone, so you can star their repositories on
GitHub, GitLab, Codeberg and the like (Android, English and Italian).

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="30%" alt="The queue by day: each app with its repository, a star and a crossed-out star">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="30%" alt="The queue by night">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="30%" alt="The accounts: a token per site">
</p>

## How it works

The apps whose repository is known wait in a **queue**. Next to each there's a **star**, which stars
the repository, and a **crossed-out star**, which skips the app. Either takes it out of the queue
(swiping right or left does the same, and the snackbar can undo it). **All apps** lists everything,
by Starred, Skipped, Queue and No repository, and an app's details can star, unstar, skip, put it
back in the queue, or change its repository.

The crossed-out star only skips the app by default; in the settings it can unstar it first.

### Where the repositories come from

In this order, for each installed app:

1. An address you typed for it (All apps → the app → Change the repository).
2. **F-Droid indexes**: the `sourceCode` of each app, from index v2 (`entry.json`, then
   `index-v2.json`, streamed: f-droid.org's is 77 MB, or 19 MB gzipped) or, for older repositories,
   `index-v1.jar`. F-Droid, IzzyOnDroid and about thirty projects' own repositories are in the
   list (Settings → F-Droid repositories), which can be edited; earlier ones win. An index is only
   downloaded again when its timestamp (v2) or ETag (v1) changed. Signatures aren't checked: HTTPS
   protects the download, and only source links are taken from it, never apps.
3. **Obtainium**: its export file (Obtainium → Import/export → Export), imported in the settings.
   Only links to code hosting count: an app Obtainium follows on a website or on F-Droid doesn't
   say where its code is.
4. **Package names**: `io.github.user.app` / `com.github.user.app` → github.com/user/app, and
   likewise `io.gitlab.*` and `org.codeberg.*` / `page.codeberg.*`. A guess is only kept when the
   repository exists, and it's shown as a guess.

Apps that came with the system are only listed when one of these knows their repository. The
others without one are under All apps → No repository, those installed by F-Droid, Obtainium & co.
first, with a button to search GitHub for the package name.

### Starring

| Site | API | Token |
|---|---|---|
| GitHub | `PUT`/`DELETE /user/starred/{owner}/{repo}` | Fine-grained: *Account permissions → Starring: Read and write* (nothing else). Classic: `public_repo` |
| GitLab (gitlab.com, invent.kde.org, gitlab.gnome.org, framagit.org, salsa.debian.org, … any instance) | `POST /projects/:id/star`, `/unstar` | Personal access token with `api` (no narrower scope can star) |
| Forgejo / Gitea (codeberg.org, … any instance) | `PUT`/`DELETE /api/v1/user/starred/{owner}/{repo}` | `user`: Read and write |
| Anything else (SourceHut, Bitbucket, a project's own site…) | none | The star opens the repository in the browser and counts it as starred |

Hosts that aren't in the built-in lists are recognised by asking their API (`/api/v1/version`
for Forgejo/Gitea, `/api/v4/…` for GitLab); a self-hosted server can also be added by hand under
Accounts. Without a token for a site, the star offers to add one or to star in the browser.

The same APIs give each repository's description, its stars, whether it's archived, and (with a
token) whether you starred it already; they're fetched as the queue is scrolled, at most once a day
per app.

Tokens are stored encrypted with an AES key in the Android Keystore, and left out of backups.

## Installing

Releases are **pre-releases** for now.

- **F-Droid:** from the [LjL-Droid](https://github.com/LjLies/LjL-Droid) repository, with "unstable
  updates" on (once the app has been added there).
- **APK:** from the [releases](https://github.com/LjLies/YourStar/releases), or a debug build from
  the latest run under Actions.

The app needs `QUERY_ALL_PACKAGES` to see the installed apps: Android hides most of them
otherwise.

## Building

```bash
./gradlew assembleDebug
```

Unit tests, and screenshots of the main screens rendered with Robolectric (plus the store icon):

```bash
./gradlew testDebugUnitTest -Pscreenshots=/tmp/shots
```

`-Plive=true` also runs `LiveApiTest`, read-only against the real servers: the F-Droid indexes of
every default repository, and the GitHub, GitLab and Codeberg APIs.

Debug builds are signed with the throwaway key in `app/debug.keystore`, so they update each other.

### Releases

Like LjL's other apps (guide: LjLies/Android-Development). The release key lives outside the
repository: locally in `~/.gradle/gradle.properties` (`releaseStoreFile`, `releaseStorePassword`),
on GitHub as the secrets `RELEASE_KEYSTORE` (base64) and `RELEASE_STORE_PASSWORD`.

To publish: bump `versionCode` and `versionName` in `app/build.gradle.kts`, add
`fastlane/metadata/android/*/changelogs/<versionCode>.txt`, then run the *Build* workflow by hand
with "Publish a release" ticked (or push the tag `v<versionName>`). A `versionName` with a hyphen
(`0.1.0-beta1`) is published as a pre-release.

## License

GPL-3.0-or-later (`LICENSE`), except the Gradle wrapper, Apache-2.0 as Gradle ships it. Every
file's license is recorded per the [REUSE](https://reuse.software) specification
(`REUSE.toml`, `LICENSES/`): `reuse lint` checks it.
