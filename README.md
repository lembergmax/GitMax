<div align="center">

<img src="docs/images/icon.png" width="112" alt="GitMax app icon: a berry-coloured pebble with a commit node">

# GitMax

**A personal Git client for Android.**<br>
Link GitHub and GitLab, clone and update many repos into one folder, review changes, commit and push, all from your phone.

[![Android 14+](https://img.shields.io/badge/Android-14%2B-3DDC84?logo=android&logoColor=white)](#install)
[![Java 21](https://img.shields.io/badge/Java-21-ED8B00?logo=openjdk&logoColor=white)](#build-and-test)
[![JGit 7.8](https://img.shields.io/badge/engine-JGit%207.8-F05032?logo=git&logoColor=white)](https://www.eclipse.org/jgit/)
[![CI](https://github.com/lembergmax/GitMax/actions/workflows/ci.yml/badge.svg)](https://github.com/lembergmax/GitMax/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue)](LICENSE)

**English** · [Deutsch](README.de.md)

<img src="docs/images/hero.png" alt="GitMax on a phone: the local repo list with status pebbles, a repo with changes, and the commit history">

</div>

---

## Contents

- [Why GitMax](#why-gitmax)
- [Screenshots](#screenshots)
- [Features](#features)
- [Install](#install)
- [First steps](#first-steps)
- [How it works](#how-it-works)
- [Security and privacy](#security-and-privacy)
- [Limitations](#limitations)
- [Build and test](#build-and-test)
- [Project structure](#project-structure)
- [Tech stack](#tech-stack)
- [Contributing](#contributing)
- [License](#license)

## Why GitMax

Most Git apps for Android either hide your repos inside private app storage or make cloning ten repos a ten-times chore. GitMax is built around the four things you actually do on the go (**clone, update, commit, push**) and keeps everything else one level deeper.

- 📁 **One folder, all your repos.** Repos live as plain folders in a public directory (`/GitMax` by default), so file managers, editors and Termux see them too.
- 📦 **Batch everything.** Select a dozen repos in Discover and clone them in one go; hit **Update all** and every repo catches up. A conflict in one repo never stops the others.
- 🪨 **Status at a glance.** Every repo is a pebble whose ring shows the state (clean, changed, ahead, behind, diverged, conflict) and doubles as the progress ring while it clones or updates.
- 🔐 **Token or SSH.** Personal access tokens per account, or SSH keys generated and stored on the device. Secrets never leave the Android Keystore.
- 🌗 **Made for the phone.** Material 3, light and dark, dynamic colours as an option, tablet layout, large-font friendly, English and German.

## Screenshots

> All screenshots show synthetic demo repositories and a local test server, not a real account.

<table>
  <tr>
    <td align="center" width="25%"><img src="docs/images/screens/01_local.png" alt="Local: all repos with status pebbles"><br><sub><b>Local</b><br>every repo and its state</sub></td>
    <td align="center" width="25%"><img src="docs/images/screens/02_discover.png" alt="Discover: the repos of your accounts"><br><sub><b>Discover</b><br>repos of all linked accounts</sub></td>
    <td align="center" width="25%"><img src="docs/images/screens/04_clone_sheet.png" alt="Clone sheet with target folder and options"><br><sub><b>Clone</b><br>one or many, into one folder</sub></td>
    <td align="center" width="25%"><img src="docs/images/screens/05_activity.png" alt="Activity: results of the last operations"><br><sub><b>Activity</b><br>progress, results, retries</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/images/screens/06_repo_detail.png" alt="Repo detail with changed and new files"><br><sub><b>Repo</b><br>Update · Commit · Push</sub></td>
    <td align="center"><img src="docs/images/screens/07_commit_sheet.png" alt="Commit sheet with message and options"><br><sub><b>Commit</b><br>stage, amend, commit and push</sub></td>
    <td align="center"><img src="docs/images/screens/12_history.png" alt="Commit history"><br><sub><b>History</b><br>filter by author, path, text</sub></td>
    <td align="center"><img src="docs/images/screens/14_diff.png" alt="Diff of a file"><br><sub><b>Diff</b><br>unified or side by side</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/images/screens/09_viewer.png" alt="File viewer with syntax colouring"><br><sub><b>Viewer</b><br>syntax colouring, search</sub></td>
    <td align="center"><img src="docs/images/screens/10_editor.png" alt="Simple editor"><br><sub><b>Editor</b><br>save and commit in one step</sub></td>
    <td align="center"><img src="docs/images/screens/16_conflicts.png" alt="Conflict resolution"><br><sub><b>Conflicts</b><br>mine, theirs, both, or by hand</sub></td>
    <td align="center"><img src="docs/images/screens/17_settings.png" alt="Settings"><br><sub><b>Settings</b><br>theme, language, Wi-Fi only</sub></td>
  </tr>
</table>

<div align="center">
<img src="docs/images/light-dark.png" alt="Light and dark theme side by side">
</div>

<details>
<summary><b>More: tablet layout and German interface</b></summary>
<br>
<p align="center">
  <img src="docs/images/screens/30_tablet_local.png" width="560" alt="Tablet layout with a navigation rail">
</p>
<p align="center">
  <img src="docs/images/screens/de_01_local.png" width="190" alt="German interface: local repos">
  <img src="docs/images/screens/de_02_discover.png" width="190" alt="German interface: discover">
  <img src="docs/images/screens/de_17_settings.png" width="190" alt="German interface: settings">
</p>
</details>

## Features

**The four standard actions are never more than two taps away**

| Action | What it does |
|---|---|
| **Clone** | One or many repos from *Discover* into one target folder (`Folder/Repo`; on a name clash `Folder/Repo-owner`). Also by URL, or via *Share* from another app. Continues in a foreground service when the app is in the background. Shallow clone, submodules and SSH are options. An interrupted clone is kept and can be resumed, even after the app was closed. |
| **Update** | `fetch --prune`, then fast-forward, merge or rebase (set per repo). If local changes are in the way: *stash and update* or stop. *Update all* in one tap. Conflicts never pass silently and never stop a batch. |
| **Commit** | Stage files one by one, single hunks or lines from the diff, or take everything along, commit identity per repo or account, amend. *Commit and push* in one step. |
| **Sync** | One button: commit everything (you see and can change the message first), update, push. Also from the home screen widget, which lists the repos with work. |
| **Push** | Current branch to its upstream. If the remote moved on you are told to update first, never a silent force push. *Force push* (repo menu, after typing the repo name) exists for amended or rebased history and only overwrites if the remote still matches what you yourself last fetched. |

**Advanced** (repo menu › Advanced)

History with filters and diff · branches (switch, create, rename, delete, merge, rebase) · stash · tags · remotes (also switch between https and ssh) · conflict resolution (my version, theirs, both, or edit by hand; continue, skip or abort) · reset, revert, cherry-pick · submodules · `.gitignore` and personal excludes · remove untracked files · compact Git data · blame · create a new repo (locally and at the provider, with first push) · SSH keys and known servers · delete a repo from the device.

**Shortcuts:** switch branches by tapping the branch in the repo header · discard all changes, with undo · select several files · *Ignore* a new file · open the repo in the browser or copy its link · *Update all*, *Discover* and *Activity* on the app icon. *Earlier states* (Advanced) takes back a reset, rebase or amend.

**Pull requests and issues:** from the repo menu for that repo, or in *Discover* for the open requests of all your accounts. Branches, check results, description and the conversation. You can create a request for your branch, comment, and merge it (merge commit, squash or rebase; the server branch can be deleted). Creating, commenting and merging need write rights in the token. For a cloned repo you can check out the branch of a request (from a fork only as a detached commit).

**CI runs:** repo menu › *Workflow runs* (GitHub) or *Pipelines* (GitLab), also from a request: the last 30 runs, their jobs and each job's log as plain text, and *Restart failed jobs*. A notification for failed runs can be switched on per repo (off by default); it is checked together with the background fetch.

**Releases and downloads:** repo menu › *Releases*, or in *Discover* for any repo (public github.com and gitlab.com repos also by address, without an account). Release notes and files; a file is saved to *Downloads*, never installed by GitMax, and a checksum from GitHub is verified.

**Signed commits** (Settings, off by default): every commit GitMax makes is signed with one of your SSH keys. GitHub and GitLab show it as verified once you have added the public key there as a *signing* key.

**Git LFS:** files stored with LFS arrive as small pointer files. The repo page says how many are missing and how large they are, and *Download* fetches them, with progress, cancel and resume. Changed LFS files are committed as pointers, and their content is uploaded with the next push. GitMax keeps a copy under `.git/lfs`, so discarding or switching branches brings a downloaded file back without another download.

**Background fetch** (Settings, off by default): hourly, every six hours or daily, on unmetered networks unless you allow mobile data. A notification names the repos that got new commits; nothing is merged. Single repos can be left out.

**Backing up settings:** *Export* and *Import* in Settings, without tokens and SSH keys. GitMax also keeps `Documents/gitmax-settings.json` up to date by itself (can be switched off) and offers to read it after a new installation. Accounts come back and you enter their tokens again; SSH keys, known servers, commit signing and the activity history are not included.

**Files:** file tree with Git markers, viewer and a simple editor (line numbers, find and replace, syntax colouring, line endings and BOM are preserved, atomic saves) and *Save and commit*. Markdown files open as a preview (no images are loaded, no HTML runs), *Search in files* finds text across the whole repo, and *History of this file* lists the commits that touched it.

**Settings:** workspace folders, accounts, SSH keys, theme (system, light, dark), system colours, language (system, English, Deutsch), *Wi-Fi only* for transfers, background fetch, *App lock* (fingerprint or device PIN, asks again after 5 minutes by default), *Sign commits* and the signing key, updates, exporting and importing all of this, licences. If the app crashed, *Last crash* shows the report.

## Install

Download the APK from [Releases](https://github.com/lembergmax/GitMax/releases) and open it on the phone (*Install from unknown sources* has to be allowed for the app you open it with). From then on GitMax updates itself: it looks for a new release when it starts, at most once a day (you can turn that off), and with *Check for updates* in Settings. It downloads the APK from GitHub, checks its size, checksum, version and signing certificate, and Android asks you before installing.

A build you made yourself is signed with another key and does not update itself. To switch to the released APK, uninstall that build once (your repos stay in their folders; accounts, keys and settings are set up again).

To build it yourself:

```bash
git clone https://github.com/lembergmax/GitMax.git
cd GitMax
./gradlew assembleDebug          # build/outputs/apk/debug/GitMax-debug.apk
adb install -r build/outputs/apk/debug/GitMax-debug.apk
```

Requirements: JDK 21 and the Android SDK (platform 36, build-tools 36.1.0); put the SDK path into `local.properties` (`sdk.dir=…`). On Windows use `gradlew.bat`. A signed release build needs your own keystore, see [Build and test](#build-and-test).

> **Status:** GitMax 0.9.0 is an early release. It was developed and tested on an Android 15 emulator against local test servers (HTTP and SSH). Real GitHub and GitLab accounts and physical devices are still being tested, so expect rough edges and please report what you find.

## First steps

1. **Choose a workspace folder.** On first start *Local* offers to create the folder `GitMax` in your phone storage and guides you to the **All files access** permission. Repos are real folders there so other apps can see them. Without the permission GitMax cannot read them and says so with a button to the system setting.
2. **Connect an account** (Settings › Accounts). *Create token* opens the provider's token page with suggested scopes (GitHub classic: `repo`, `workflow`; GitLab: `api`, `read_repository`, `write_repository`); paste the token. Self-hosted GitLab and GitHub Enterprise work with their own address.
3. **Clone.** Open *Discover*, long-press a repo to start selecting, pick more, tap *Clone*.
4. **Work.** Change files with any app or the built-in editor, then open the repo, *Commit*, *Push*.
5. **Optional: SSH.** Settings › SSH keys: generate an Ed25519 (or RSA 4096) key or import one, register the public key with your provider, and choose *Clone over SSH*. On first contact with a server GitMax shows its fingerprint; a changed server key is a hard error. The fingerprints of github.com and gitlab.com are known in advance.

The interface follows your system language (English or German). To change it for GitMax only: Settings › Language, or Android's per-app language setting.

## How it works

```mermaid
flowchart TD
    UI["UI · one activity, fragments, ViewModels"] --> OPS["Operations · queue, foreground service, history"]
    UI --> REPO["Repositories · accounts, remote repos, local repos"]
    OPS --> GIT["git · JGit engine, SSH, error mapping"]
    REPO --> PROVIDER["provider · GitHub and GitLab REST"]
    REPO --> STORAGE["storage · secret vault, workspace, scanner, files"]
    GIT --> STORAGE
    GIT --> DOMAIN["domain · pure Java rules and records"]
    PROVIDER --> DOMAIN
    STORAGE --> DOMAIN
```

- **Engine:** [JGit](https://www.eclipse.org/jgit/) 7.8 with Apache MINA SSHD; no `git` binary is bundled or needed. Everything runs behind a small `GitEngine` interface and is tested against local bare repos, a fake provider API and a real Apache MINA SSH test server; HTTP transfers were also verified end to end against `git http-backend`.
- **Operations:** one clone at a time, two other operations in parallel, one per repo folder. They run in a `dataSync` foreground service with a progress notification and a *Cancel* action, with a wake lock only while work is running.
- **Phone storage quirks** are handled for you: no symlinks, no hard links, no file names with `: ? * " < > | \`. Clones are checked out with `core.symlinks=false` and `core.fileMode=false`, a half-finished clone is cleaned up (also after a crash) unless it can be resumed (next point), and a repo with forbidden file names is reported instead of leaving a mess.
- **Large repositories** are cloned in steps. GitMax first fetches the history and the file list, then the file contents in batches of roughly 200 MiB. Every finished batch stays on disk, and after a dropped connection only the batch in flight is repeated. Without network the clone waits for up to 30 minutes and carries on by itself. If it still stops (app closed, long outage), the folder stays as *Clone incomplete* in *Local*, *Activity* offers *Resume*, and everything already downloaded is reused. The progress shows how much data has arrived. Single objects over 2 GiB work too: stock JGit refuses them, so the build patches that check. A server that refuses these step-wise requests gets a normal one-step clone instead, and that one cannot be resumed.
- **State is explicit:** ViewModels hold their state on the main thread only; background work reports back with complete snapshots, never deltas.

## Security and privacy

- Tokens and SSH keys live **only** in the `SecretVault`, encrypted with an Android Keystore key (AES-256-GCM, the secret's name is bound as associated data). They never appear in logs, remote URLs, `.git/config`, backups or error messages; remote URLs are stripped of credentials.
- Credentials are only handed to the host of the account they belong to, so a redirect to a foreign host cannot receive your token. HTTP redirects are followed only for `GET` and only on the same host.
- The automatic settings backup is a plain text file without secrets in `Documents`. It holds server addresses, account names and commit e-mails, and other apps with file access can read it; it can be switched off. An import never turns the app lock off and takes over no server keys.
- Cloud backup and device-to-device transfer are switched off completely (`allowBackup=false`, empty extraction rules). SSH passphrase prompts block screenshots.
- No analytics, no ads. If GitMax crashes it keeps a report on the phone (tokens and keys blacked out where recognised); it is never sent and leaves the app only if you copy it. Network traffic goes only to your Git hosts, the providers' APIs and, for the update check of a released build, to GitHub (`api.github.com` and its download hosts, without any account or data of yours; it can be turned off).
- **HTTPS is the default and the rule.** Plain `http://` exists only for a self-hosted server that offers no HTTPS: you enter it as `http://address` when connecting, GitMax asks you to confirm the unencrypted connection, and the account shows a warning. It is never possible for github.com or gitlab.com, and your token is never sent over HTTP to any server that you did not connect that way.
- With the *app lock* on, the app and the recent apps overview show nothing before you unlock, and the widget names no repo.
- Destructive actions ask first and say what is lost; the irreversible ones (force push, delete from device) ask you to type the repo name.
- *Wi-Fi only* (Settings) stops transfers on mobile data until you choose *Try anyway*.

## Limitations

- **Git LFS** files are only downloaded when you ask, over HTTP(S) (an SSH remote uses the account on the same server). They take twice their size on the phone, a `.lfsconfig` in the repo is ignored, and there is no file locking.
- No Git hooks (JGit runs none), no GPG signing (commits can be signed with SSH keys), signatures of other commits are shown but not verified, no partial clone, no interactive rebase.
- Phone storage forbids symlinks, hard links and some characters in file names; a repo containing such files cannot be cloned.
- Files over 2 MiB open in the viewer only on request and slowly; the editor handles up to about 1 MiB.
- Cloning is limited by phone and network; *shallow* (latest state only) saves time and space. A single huge file arrives in one HTTP response and Git cannot resume inside one object, so if the connection breaks while that file is in flight, it starts over. If a proxy in front of your server cuts long responses, raise its timeouts or clone over SSH.
- GitMax needs the **All files access** permission to keep repos in a public folder. There is no fallback to private app storage.

## Build and test

JDK 21 and the Android SDK are required (`sdk.dir` in `local.properties`). The plugin sits on the root project, tasks are unprefixed:

```bash
./gradlew assembleDebug                 # debug APK
./gradlew testDebugUnitTest             # JVM tests: JGit against local bare repos, a fake provider API, an SSH test server
./gradlew lintDebug                     # lint; errors fail the build
./gradlew connectedDebugAndroidTest     # instrumented tests on an emulator or device (real phone storage)
./gradlew assembleRelease               # R8-shrunk release APK (unsigned without a keystore)
```

Run the instrumented tests against the shrunk and obfuscated package too (JGit and SSHD rely on reflection and `ServiceLoader`, which R8 can break; the keep rules live in `proguard-rules.pro`):

```bash
./gradlew -PtestBuildType=minified connectedMinifiedAndroidTest
```

> With a physical phone attached, `connected…AndroidTest` runs on **every** attached device and uninstalls the app afterwards. Set `ANDROID_SERIAL` to pick one.

**Signed release.** Signing details are read from `local.properties` (or environment variables) and are not part of the repo:

```properties
RELEASE_STORE_FILE=C\:\\path\\to\\your-release.jks
RELEASE_STORE_PASSWORD=…
RELEASE_KEY_ALIAS=your-alias
RELEASE_KEY_PASSWORD=…
```

Keep the keystore safe: every update has to be signed with the same key, and the encrypted accounts are tied to the installation (after a reinstall you have to link your accounts again).

## Project structure

```
src/main/java/de/lembergmax/gitmax/
├── domain/      pure rules, no Android: records, naming, clone planning, licence and LFS detection, syntax colouring
├── provider/    GitHub and GitLab APIs (HttpURLConnection, pagination, error mapping)
├── git/         JGit engine, error mapping, history/branches/stash/conflicts/blame, SSH (git/ssh)
├── storage/     secret vault, accounts, workspace folders, repo scanner, file access, settings
├── ops/         operation queue, history, foreground service, notifications, network rule
├── repository/  accounts, remote repos and local repos working together
└── ui/          one activity, fragments, ViewModels
```

Layers point strictly downward: UI → ViewModel → repository/ops → git | provider | storage → domain.

> Source comments are in German; identifiers and all user-facing texts are English with a German translation (`values/` and `values-de/`).

## Tech stack

Java 21 · Android Gradle Plugin 8.13 · Material 3 with XML views (no Kotlin, no Compose) · one activity with the Navigation component · JGit 7.8 and Apache MINA SSHD · EdDSA-Java for Ed25519 · SLF4J · minSdk 34, targetSdk 36 · typefaces Figtree and Commit Mono · icons from Material Symbols.

## Contributing

Issues and pull requests are welcome. Changes reach `main` only through a pull request, and the CI run (unit tests, lint, debug and release build) has to pass first. Please keep `domain/` free of Android imports, add tests for engine and domain changes, and add every new user-facing text to both `values/strings.xml` and `values-de/strings.xml`.

## License

[MIT](LICENSE) © 2026 Max Lemberg.

GitMax builds on free software: JGit (Eclipse Distribution License 1.0), Apache MINA SSHD, JavaEWAH and AndroidX / Material Components (Apache 2.0), EdDSA-Java (CC0), SLF4J (MIT), the typefaces Figtree and Commit Mono (SIL OFL 1.1) and Material Symbols (Apache 2.0). The texts are in the app under Settings › About GitMax.
