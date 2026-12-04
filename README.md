<div align="center">

<img src="docs/logo.svg" width="112" alt="ForCify logo" />

# ForCify

**Hibernate apps. Cut wake-ups. Reclaim your battery.**

Modern app hibernation and force-stop manager with Root and Non-Root modes,<br/>
granular wake-up path cutting, and instant process control.

<br/>

[![Build APK](https://img.shields.io/github/actions/workflow/status/BlazeFTL/Forcify/build.yml?style=for-the-badge&logo=githubactions&logoColor=white&label=Build&color=1D4ED8)](https://github.com/BlazeFTL/Forcify/actions/workflows/build.yml)
[![Latest release](https://img.shields.io/github/v/release/BlazeFTL/Forcify?style=for-the-badge&logo=github&logoColor=white&label=Release&color=0284C7)](https://github.com/BlazeFTL/Forcify/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/BlazeFTL/Forcify/total?style=for-the-badge&logo=download&logoColor=white&label=Downloads&color=6366F1)](https://github.com/BlazeFTL/Forcify/releases)
[![Stars](https://img.shields.io/github/stars/BlazeFTL/Forcify?style=for-the-badge&logo=starship&logoColor=white&label=Stars&color=F59E0B)](https://github.com/BlazeFTL/Forcify/stargazers)

![Android 7.0+](https://img.shields.io/badge/Android-7.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?style=flat-square&logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white)
![Room](https://img.shields.io/badge/Room-2.7-1D4ED8?style=flat-square&logo=sqlite&logoColor=white)
![Root](https://img.shields.io/badge/Root-Magisk%20%7C%20KernelSU-0F172A?style=flat-square&logo=magisk&logoColor=00AF9C)
![No Root](https://img.shields.io/badge/Non--Root-Accessibility-0284C7?style=flat-square&logo=android&logoColor=white)

[**Download**](https://github.com/BlazeFTL/Forcify/releases/latest) &nbsp;·&nbsp; [Features](#-features) &nbsp;·&nbsp; [Modes](#-operating-modes) &nbsp;·&nbsp; [Build](#-build-from-source)

</div>

<br/>

## 📸 Screenshots

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/01-dashboard.png" width="190" alt="Dashboard" /></td>
    <td align="center"><img src="docs/screenshots/05-menu.png" width="190" alt="Tools menu" /></td>
    <td align="center"><img src="docs/screenshots/02-add-apps.png" width="190" alt="Add apps" /></td>
    <td align="center"><img src="docs/screenshots/03-sort-filter.png" width="190" alt="Sort and filter" /></td>
    <td align="center"><img src="docs/screenshots/04-settings.png" width="190" alt="Settings" /></td>
  </tr>
  <tr>
    <td align="center"><sub><b>Dashboard</b><br/>Live app states</sub></td>
    <td align="center"><sub><b>Tools</b><br/>Boot receivers, RAM</sub></td>
    <td align="center"><sub><b>Add apps</b><br/>Search and filter</sub></td>
    <td align="center"><sub><b>Sort</b><br/>Six sort options</sub></td>
    <td align="center"><sub><b>Settings</b><br/>Hibernation and mode</sub></td>
  </tr>
</table>

<br/>

## ✨ Features

| | Feature | Details |
|---|---|---|
| 🔍 | **Live app states** | Every app is classified as Foreground, Working State, Running, Evading Restrictions, Cached, or Background Free. |
| 🌙 | **Auto hibernation** | Hibernates your list after the screen has been off for a configurable delay. |
| 🛡️ | **Smart protection** | Skips apps on screen, running a foreground service, in recent tasks, or used by an Accessibility service. |
| ⚡ | **One-tap Force stop** | Stops all pending apps in a single batch, with live progress. |
| 🔌 | **Wake-up path manager** | Detects background wake-ups and lets you cut each path. Paths are risk-rated: Safe, Caution, High Risk. |
| 🚫 | **Cut boot receivers** | Stops apps from auto-starting at boot to save battery, CPU, and RAM. |
| 📊 | **RAM usage** | Real-time view of which apps use memory, with a Stop action per app. |
| ➕ | **Add apps** | Search installed apps, filter by All, Running now, or Evading, and hide system apps. |
| ↕️ | **Sorting** | Name, install time, or app size, ascending or descending. |
| 📦 | **Export / Import** | Copy or share your hibernation list and restore it later. |
| 🎨 | **Material 3 UI** | Clean light theme built with Jetpack Compose. |

<br/>

## ⚙️ Operating modes

Pick a mode in the first-run setup wizard. Switch any time under **Settings → Operating mode**.

<table>
  <tr>
    <td width="50%" valign="top">

### ⚡ Root mode
![Instant and silent](https://img.shields.io/badge/Instant-%26%20Silent-1D4ED8?style=flat-square)

Requires Magisk or KernelSU.

- Kills apps instantly without opening Settings
- Batch kill runs in parallel
- Cuts background AppOps and wake locks
- Disables boot receivers at system level
- Zero screen flicker

</td>
    <td width="50%" valign="top">

### 🛡️ Non-Root mode
![No root required](https://img.shields.io/badge/No%20Root-Required-0284C7?style=flat-square)

Works on any standard Android device.

- Accessibility Service taps **Force Stop** and **OK** in App Info
- Automated batch sequence
- Falls back to a background process kill when Accessibility is off
- Battery restriction support

</td>
  </tr>
</table>

<br/>

## 🔑 Permissions

| Permission | Used for | Mode |
|---|---|---|
| Usage access | Detect foreground, recent, and running state | Both |
| Accessibility service | Automate the Force Stop and OK buttons | Non-Root |
| Ignore battery optimizations | Keep the monitoring daemon alive | Both |
| Notifications | Foreground service notification | Both |
| Query all packages | List installed apps | Both |
| Superuser | Run force stop and AppOps commands | Root |

> [!NOTE]
> ForCify uses the Accessibility Service **only** in Non-Root mode, to press the Force Stop and OK buttons for you. It does not read or store screen content.

<br/>

## 🚀 Getting started

1. Download the latest APK from [**Releases**](https://github.com/BlazeFTL/Forcify/releases/latest) and install it.
2. Choose **Root** or **Non-Root** mode in the setup wizard.
3. Grant the permissions the wizard asks for.
4. Tap **➕** and add the apps you want to hibernate.
5. Leave **Automatic hibernation** on, or tap **Force stop** any time.

<br/>

## 🛠️ Build from source

**Requirements:** JDK 17, Android SDK 36, Gradle 9.3.1

```bash
git clone https://github.com/BlazeFTL/Forcify.git
cd Forcify
touch .env
gradle assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/`.

### GitHub Actions

Every push to `main` runs the **Build APK** workflow and uploads the APK as an artifact.
To publish a release, run the workflow manually and enable **Create GitHub release**.

<br/>

## 🧱 Tech stack

| Layer | Stack |
|---|---|
| UI | Jetpack Compose, Material 3 |
| State | ViewModel, Kotlin Coroutines, StateFlow |
| Storage | Room, SharedPreferences |
| Services | Foreground daemon, Accessibility Service, Broadcast receiver |
| Root | `su` shell with `cmd activity`, `cmd appops`, `pm` |
| Build | Gradle (Kotlin DSL), KSP, GitHub Actions |

<details>
<summary><b>📁 Project structure</b></summary>

<br/>

```text
app/src/main/java/com/example/
├── data/        Room database, DAO, preferences
├── detector/    App state classifier, status and wake-up detectors
├── engine/      Force stop engine, root executor
├── model/       App, state, and wake-up path models
├── service/     Daemon service, accessibility service, wake-up receiver
├── ui/          Dashboard, setup, dialogs, theme, ViewModel
└── util/        App icon cache
```

</details>

<br/>

## ⚠️ Disclaimer

Cutting wake-up paths, especially ones marked **High Risk**, can delay or break push notifications, calls, and sync for the affected app. Start with **Safe** paths. Restore any path from the Wake-up path manager.

<br/>

<div align="center">

Made with ⚡ by [**BlazeFTL**](https://github.com/BlazeFTL)

</div>
