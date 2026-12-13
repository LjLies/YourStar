# YourStar

Goes through the open-source apps installed on your Android phone, so you can star their
repositories on GitHub, GitLab, Codeberg and the like, or donate.

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="23%" alt="The queue by day: each app with its repository and its star, one just starred and fading">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="23%" alt="The queue by night">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="23%" alt="An app's details: YourStar's own entry, starred, with its repository and actions">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="23%" alt="The accounts: a token per site">
</p>

## How it works

The main screen lists the apps under one filter: **Queue** (not starred yet, nor skipped),
**Starred**, **Skipped**, **Donate** (apps with a way to donate you haven't opened yet) and
**No repository**. They're sorted by **fewest stars first**, so the apps that could use a star the
most come first; the sort button also offers most stars first, most or least recently installed, or by name. Next to each app is its repository's **star**:
outline when it isn't starred, solid when it is. Tapping it stars or unstars the repository, and it
turns solid only once the site has confirmed it. **Swiping** an app away skips it (in Skipped, puts
it back in the queue); the snackbar can undo that. Swiping never changes anything on the site.

An app that stops belonging under the filter (starred while in the queue, say) doesn't jump away:
it stays, faded, until another filter is picked or the screen is left.

Apps already starred on their site don't wait in the queue: with a token, every refresh asks each
site for the list of repositories you starred, and those apps go straight to Starred.

Tapping an app shows its details: open, star or unstar, skip, put back in the queue, or change its
repository.

### New apps

Some time after you install an app (a day, a week by default, two weeks or a month: Settings → Ask
about new apps), a notification asks whether to star it. Android records when each app was first
installed; a background job, a couple of times a day, refreshes the indexes (as the mobile data
setting says) and asks once the app's repository is known, which for an app new on F-Droid can take
a few index updates. Its buttons: **Star** (right there when the site has a token, otherwise the
app's card opens), **Donate** (straight to the only way to donate, or the list of them), **Later**
(three days). Tapping it opens the app's card; swiping it away means not asking about that app again.

### Where the repositories come from

In this order, for each installed app:

1. An address you typed for it (All apps → the app → Change the repository).
2. **F-Droid indexes**: the `sourceCode` of each app, from index v2 (`entry.json`, then
   `index-v2.json`, streamed: f-droid.org's is 77 MB, or 19 MB gzipped) or, for older repositories,
   `index-v1.jar`. F-Droid, IzzyOnDroid, the F-Droid Archive (apps no longer in F-Droid's main
   repository) and about thirty projects' own repositories are in the list (Settings → F-Droid repositories), which can be edited; earlier ones win. An index is only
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
| GitHub | `PUT`/`DELETE /user/starred/{owner}/{repo}` | **Sign in with GitHub** (OAuth device flow, scope `public_repo`), or a pasted **classic** token with `public_repo`. Fine-grained tokens and GitHub Apps can't be used: starring needs `starring=write` *and* `metadata=read` on the starred repository, and those can only hold `metadata=read` for the repositories they were given (or are installed on), so starring anyone else's gets "403 Resource not accessible by personal access token" (or "…by integration"). Checking and listing stars does work with them |
| GitLab (gitlab.com, invent.kde.org, gitlab.gnome.org, framagit.org, salsa.debian.org, … any instance) | `POST /projects/:id/star`, `/unstar` | **Sign in with GitLab** on gitlab.com (OAuth device flow, scope `api`), or a pasted personal access token with `api` (no narrower scope can star; both give full access to the account). Other GitLab servers: pasted tokens |
| Forgejo / Gitea (codeberg.org, … any instance) | `PUT`/`DELETE /api/v1/user/starred/{owner}/{repo}` | A token with `user` *and* `repository`: Read and write. On codeberg.org, also **sign in through the browser** (OAuth with PKCE, a public application: no secret), offered second because Forgejo's OAuth tokens have no scopes, so it grants the whole account |
| Anything else (SourceHut, Bitbucket, a project's own site…) | none | The star opens the repository in the browser and counts it as starred |

Hosts that aren't in the built-in lists are recognised by asking their API (`/api/v1/version`
for Forgejo/Gitea, `/api/v4/…` for GitLab); a self-hosted server can also be added by hand under
Accounts. Without a token for a site, the star offers to add one or to star in the browser.

A card suggests adding a token for the site with the most apps in the queue that could be starred
from here, when they're at least 5 and at least a tenth of the queue: worth it for GitHub, and for
GitLab or Codeberg when many of your apps live there, but not for a server with an app or two (their
star asks for a token when tapped). Swiped away or closed, it doesn't come back for that site.

When a site refuses a star, the snackbar says why, with the site's own answer (HTTP status and
message), and stays until it's dismissed.

The same APIs give each repository's description, its stars, whether it's archived, and (with a
token) whether you starred it already; they're fetched as the list is scrolled, at most once a day
per app, and a refresh fetches the queue's missing star counts so it can be sorted by them. A site
that answers "rate limited" is left alone for 15 minutes.

### Donations

An app's card shows a **Donate** button when there's a way to support it:

1. what its F-Droid repository lists (`donate`, `liberapay`, `openCollective`, `bitcoin`,
   `litecoin`), from the index already on the phone; when there's some, nothing else is looked up;
2. otherwise, the repository's own `FUNDING.yml` (GitHub's Sponsor button file, looked for where
   GitHub looks: `.github/`, the root, `docs/`, then the owner's `.github` repository) and
   `funding.json` ([fundingjson.org](https://fundingjson.org/)), read as files from the default
   branch without a token. For apps as they scroll into view, at most once a day each; and, when
   the Donate filter is opened, for every app not looked up this week, one every 2 seconds (on
   mobile data only if the index setting says to download).

Opening one of an app's ways to donate makes its Donate button solid: whether a donation went
through, there's no knowing.

Pages open in the browser; Bitcoin and Litecoin addresses open as `bitcoin:`/`litecoin:` links, so
an installed wallet app takes them (as in F-Droid), or are copied when there's none. The web
addresses of the FUNDING.yml platforms are the ones GitHub links to, as collected by
[git-pkgs/forge](https://github.com/git-pkgs/forge)'s funding package.

### Signing in to GitHub and gitlab.com

Accounts → github.com → **Sign in with GitHub** uses GitHub's OAuth device flow: YourStar shows a
code, you approve it at github.com/login/device, and GitHub gives the app a token for your account.
It needs only the OAuth app's client ID (`GITHUB_CLIENT_ID` in `app/build.gradle.kts`), which is
public: there's no client secret, so F-Droid builds it like any other app. The tokens expire after 8
hours and YourStar renews them with the refresh token, which device-flow tokens allow without a
secret; if a renewal is refused, the app asks to sign in again. The access can be revoked on GitHub
under Settings → Applications.

GitHub asks for `public_repo`, the only OAuth scope that can star. It also allows changing your own
public repositories, which YourStar never does. Anyone can start a sign-in with a public client ID,
so only ever enter a code YourStar has just shown you.

**gitlab.com** works the same way (`GITLAB_CLIENT_ID`; an application that isn't confidential,
with *Device authorization grant* and the `api` scope): tokens last 2 hours and are renewed with the
refresh token, without the application's secret. `api` gives full access to the GitLab account, as
a token able to star would; YourStar only stars and unstars with it. Other GitLab servers would each
need their own application, so they take pasted tokens. Forgejo/Gitea (Codeberg) has no device
flow, and its OAuth tokens have no scopes (full control of the account), so it takes pasted tokens
too.

**codeberg.org** has no device flow, so its sign-in goes through the phone's browser: a public
OAuth2 application (`CODEBERG_CLIENT_ID`, redirect URI `http://127.0.0.1/`) with PKCE, and the
site sends the browser back to `http://127.0.0.1:PORT/`, which YourStar listens on for that moment
(that address never leaves the phone). Forgejo's OAuth tokens have no scopes, so this grants full
control of the account: the token is offered first, and this as the alternative. Tokens last an
hour and are renewed without a secret.

Every token, and every sign-in, is checked before it's saved, without starring anything new: the
app stars again a repository the account starred already, which changes nothing.

A fork can register its own OAuth app (GitHub → Settings → Developer settings → OAuth Apps, with
*Enable Device Flow*) and put its client ID in `GITHUB_CLIENT_ID` (likewise `GITLAB_CLIENT_ID`), or leave it
empty to offer only pasted tokens.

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
