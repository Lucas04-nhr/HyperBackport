# Changelog

The release workflow publishes the section of the tagged version as the release notes.

## 1.0.1

- Fixed the 5G/4G label sometimes overlapping the bars of the stacked signal icon, for example after the network type changed.
- The copyright notice on the About page now shows only the current year, based on the device’s date.
- The About page now shows only the maintainer’s GitHub profile and avatar.

## 1.0.0

The first version of this fork, based on HyperBackport 4.0.100.1 by btm_m. The version number starts again at 1.0.0.

- The package name is now `top.lucas04.hyperbackport`. The app installs next to the original and does not take over its settings. Export your glass presets in the original first, then disable or uninstall it.
- The app has a new interface built with Miuix, with a floating bottom bar, dynamic colors and dark mode, and a new icon that follows the dynamic colors and themed icons.
- An app only needs a minimum version. Screen recording on HyperIsland works from Screen Recorder 4.16.3.9.1 and the soft glass from Security 14.2.1-261211.0.1. Newer versions no longer show the incompatibility message.
- The home page shows whether the module is active, which apps are missing from its scope and which ones have to be restarted.
- After an update, the home page asks for a restart only when the hooks have changed.
- Added first-run pages with a legal and privacy statement. The app does not go online before you agree. You can withdraw your agreement on the About page, which turns all features off.
- Added a troubleshooting page, which checks the module step by step and lists hooks that failed. Tap the status card on the home page seven times to open it.
- The logs and a diagnostic report can be exported to the Download folder from the troubleshooting page, or with seven taps on the app icon on the About page.
- Added update checks with a stable and a nightly channel. The app can download an update, check the file and open the installer.
- Added a status page with the versions of the apps, and an open source licenses page.
- Added a switch that hides the VoWiFi icon in the status bar.
- Added Traditional Chinese. The language can be changed under Personalization.
- Rewrote the hooks in smaller parts. Each one is installed on its own, so one that does not fit no longer stops the others.
