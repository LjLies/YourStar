# YourStar

Goes through the open-source apps installed on your Android phone, so you can star their
repositories on GitHub, GitLab, Codeberg and the like, or donate.

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="23%" alt="The queue by day: each app with its repository and its star, one just starred and fading">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="23%" alt="The queue by night">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="23%" alt="An app's details: YourStar's own entry, starred, with its repository and actions">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="23%" alt="The accounts: a token per site">
</p>

## Installing

- **F-Droid:** from the [LjL-Droid](https://github.com/LjLies/LjL-Droid) repository.
- **APK:** from the [releases](https://github.com/LjLies/YourStar/releases), or a debug build from
  the latest run under Actions.

The app needs `QUERY_ALL_PACKAGES` to see the installed apps: Android hides most of them
otherwise.

## How it works

The main screen lists the apps in either: **Queue** (not starred yet, decision pending),
**Starred**, **Skipped**, **Donate** (for apps where it applies) and
**No repository** (unknown apps).
Tapping an app's star stars or unstars the repository, and the star
turns solid only once the site has confirmed it. **Swiping** an app away skips it.

Tapping an app shows its details: open, star or unstar, skip, put back in the queue, or change its
repository.

Some time after you install an app (a week by default), a notification asks whether to star it.

**The repositories come from**, in this order, for each installed app:

1. An address you typed for it (All apps → the app → Change the repository).
2. **F-Droid indexes**: F-Droid.org, IzzyOnDroid, the F-Droid Archive, and about thirty projects'
   own repositories are in the list (Settings → F-Droid repositories).
3. **Obtainium**: its export file (Obtainium → Import/export → Export), imported in the settings.
   Only links to code hosting count: an app Obtainium follows on a website or on F-Droid doesn't
   say where its code is.
4. **Package names**: `io.github.user.app` / `com.github.user.app` → github.com/user/app, and
   likewise `io.gitlab.*` and `org.codeberg.*` / `page.codeberg.*`. A guess is only kept when the
   repository exists, and it's shown as a guess.

Apps that came with the system are only listed when one of these knows their repository. The
others without one are under All apps → No repository, those installed by F-Droid, Obtainium & co.
first, with a button to search GitHub for the package name.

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
through, the app can't know.

Pages open in the browser; Bitcoin and Litecoin addresses open as `bitcoin:`/`litecoin:` links, so
an installed wallet app takes them (as in F-Droid), or are copied when there's none. The web
addresses of the FUNDING.yml platforms are the ones GitHub links to, as collected by
[git-pkgs/forge](https://github.com/git-pkgs/forge)'s funding package.

### Signing in to GitHub and gitlab.com

Accounts → github.com → **Sign in with GitHub** uses GitHub's OAuth device flow: YourStar shows a
code, you approve it at github.com/login/device, and GitHub gives the app a token for your account.
The access can be revoked on GitHub under Settings → Applications.

**gitlab.com** also uses the OAuth device flow. YourStar requests `api`, which grants broad
read and write access to the GitLab API. YourStar uses it to identify your account, read project
details and star status, and add or remove stars. GitLab's fine-grained OAuth beta is currently
limited to first-party apps. Other GitLab servers require a separate OAuth application per
instance, so YourStar uses pasted tokens for those servers.
[GitLab OAuth scopes](https://docs.gitlab.com/integration/oauth_provider/#view-all-authorized-applications) ·
[Fine-grained OAuth beta](https://gitlab.com/gitlab-org/gitlab/-/work_items/605306)

**codeberg.org** has no device flow, so its sign-in goes through the phone's browser, but Forgejo's
OAuth tokens have no scopes, so this grants full control of the account: the safer choice of a
token is offered first, and this as the alternative. Tokens last an hour and are renewed without a
secret.

Tokens are stored encrypted with an AES key in the Android Keystore, and left out of backups.

### Technicalities of starring

| Site | API | Token |
|---|---|---|
| GitHub | `PUT`/`DELETE /user/starred/{owner}/{repo}` | **Sign in with GitHub** (OAuth device flow, scope `public_repo`), or a pasted **classic** token with `public_repo`. Fine-grained tokens and GitHub Apps can't be used: starring needs `starring=write` *and* `metadata=read` on the starred repository, and those can only hold `metadata=read` for the repositories they were given (or are installed on), so starring anyone else's gets "403 Resource not accessible by personal access token" (or "…by integration"). Checking and listing stars does work with them |
| GitLab (gitlab.com, invent.kde.org, gitlab.gnome.org, framagit.org, salsa.debian.org, … any instance) | `POST /projects/:id/star`, `/unstar` | **Sign in with GitLab** on gitlab.com (OAuth device flow, scope `api`). The pasted-token option works with a classic personal access token with `api`. GitLab also supports fine-grained personal access tokens on eligible instances. |
| Forgejo / Gitea (codeberg.org, … any instance) | `PUT`/`DELETE /api/v1/user/starred/{owner}/{repo}` | A token with `user` *and* `repository`: Read and write. On codeberg.org, also **sign in through the browser** (OAuth with PKCE, a public application: no secret), offered second because Forgejo's OAuth tokens have no scopes, so it grants the whole account |
| Anything else (SourceHut, Bitbucket, a project's own site…) | none | The star opens the repository in the browser and counts it as starred |

GitLab introduced fine-grained personal access tokens in 18.10 as a beta and made them generally
available in 19.2. These tokens can star and unstar projects covered by a project-level
`Project: Update` grant, which also allows other project updates within the token owner's
permissions. YourStar's account and star-sync calls also use `User: Read` and user-level
`Project: Read`. Project details and starrer lookups use project-level `Project: Read` where
the instance requires an explicit grant. A token's project coverage determines which
repositories you can star with it.
[Fine-grained personal access tokens](https://docs.gitlab.com/auth/tokens/fine_grained_access_tokens/) ·
[REST API permissions](https://docs.gitlab.com/auth/tokens/fine_grained_access_tokens_rest/)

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

## License

GPL-3.0-or-later (`LICENSE`), except the Gradle wrapper, Apache-2.0 as Gradle ships it. Every
file's license is recorded per the [REUSE](https://reuse.software) specification
(`REUSE.toml`, `LICENSES/`): `reuse lint` checks it.
