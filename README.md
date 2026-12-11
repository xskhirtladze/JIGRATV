# JIGRA-TV

A personal streaming library with two catalogs: **Continue** (remembers where you left off) and **Watched**. Search IMDb, then play through the vidsrc.mov embed.

Runs as a plain web page (`index.html`), a desktop app (Windows, Mac) and an Android app (phones, TVs, projectors).

## Install

Get the latest files from the [Releases page](../../releases/latest).

| Platform | File | First launch |
|---|---|---|
| Windows | `JIGRA-TV-Setup-x.y.z.exe` | SmartScreen warns: click **More info → Run anyway** once. Updates install by themselves ("Restart & update"). |
| Mac | `JIGRA-TV-x.y.z-mac.dmg` | Drag to Applications, open it, then **System Settings → Privacy & Security → Open Anyway** once. The app tells you when an update is out. |
| Android / projector | `JIGRA-TV-x.y.z.apk` | Allow "install unknown apps" for the browser or file manager you open it with. The app offers updates itself. |

## Layout

```
app/index.html                 shared web UI (all platforms)
index.html                     plain browser version
desktop/                       Electron main process, preload, Mac ad-hoc signing hook
package.json                   Electron + electron-builder config
build/icon.png                 app icon
android/                       Kotlin WebView app (Gradle)
.github/workflows/release.yml  builds and publishes a release when a v* tag is pushed
```

## Releasing

1. One-time: add the four `ANDROID_*` repository secrets (Settings → Secrets and variables → Actions).
2. Bump "version" in package.json and push to main (or push a `v1.2.3` tag). A main push whose version has no tag yet publishes that version.
3. GitHub Actions builds Windows, Mac and Android, then attaches everything to a release for that tag.

Tags must look exactly like `v1.2.3` (dots, no commas). Branch pushes only build Windows and Android as a check.

The version comes from the tag. Android's versionCode is `major*10000 + minor*100 + patch`.

## Develop

```
npm install
npm start
```

## Note

vidsrc.mov streams video it doesn't hold the rights to. Whether using it is legal depends on where you live.
