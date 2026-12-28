# AGENTS.md

Notes for coding agents working in this repository. The user-facing documentation is
[README.md](README.md) (Chinese).

## Local builds

- Do not build or test locally unless the user explicitly asks for it. This covers every Gradle task,
  including unit tests. Permission for one build does not cover later ones. Otherwise, say clearly that
  the change has not been built or tested.
- Do not download or install a toolchain (JDK, Gradle, Android SDK packages) without asking first.
- The build number follows the same rule as CI: the highest `refs/build-number/<number>` on `origin`
  plus one, the number that CI would take for the next commit. Read it, but never create the ref locally:

  ```sh
  git ls-remote origin 'refs/build-number/*' | sed 's|.*/||' | sort -n | tail -n 1
  ```

  Pass the next number to Gradle in `BUILD_VERSION_CODE`.
- The version name of a local build always ends in `-debug`, never in `-nightly` or `-stable`.
  `app/build.gradle.kts` adds the suffix to every build outside GitHub Actions. Name a copy of the APK
  `HyperBackport-v<version>-debug.<number>.apk`, such as `HyperBackport-v1.0.0-debug.1003.apk`.
- Sign local builds, debug builds included, with the release key, so that they can replace an installed CI
  build. Gradle reads it from `signing.*` in `local.properties`, which Git ignores. Without these entries it
  falls back to the debug key: stop and tell the user instead. Never commit or print signing material.
