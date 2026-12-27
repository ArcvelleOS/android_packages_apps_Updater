<!--
SPDX-FileCopyrightText: The LineageOS Project
SPDX-License-Identifier: Apache-2.0
-->

Arcvelle Updater
================

Official and stable builds read updates from the [vertex branch of ArcvelleOS/OTA](https://github.com/ArcvelleOS/OTA/tree/vertex).
Each device has two feeds and one shared changelog.

- `<device>/gapps.json` for builds with Google apps
- `<device>/vanilla.json` for vanilla builds, including those with separately installed Google apps or microG
- `<device>/changelog.txt` for release notes

A verified release build writes the feed to `$OUT/arcvelle-ota/<device>/`
and updates the matching file in the local `OTA` checkout when present.
Upload the full signed ZIP to SourceForge and verify its size and SHA-256
before publishing the feed. An empty array offers no updates.
Local imports also check the published feed and require a network connection.

Build with Android Studio
-------------------------
Updater needs access to the system API, therefore it can't be built only using
the public SDK. You first need to generate the libraries with all the needed
classes. The application also needs elevated privileges, so you need to sign
it with the right key to update the one in the system partition. To do this:

 - Place this directory anywhere in the Android source tree
 - Generate a keystore and keystore.properties using `gen-keystore.sh`
 - Build the platform artifacts that provide the non-public classes used by
   the app. At minimum, the jars copied by `pull-system-libs.sh` must exist
   under `out/soong/.intermediates/`
 - Run `./pull-system-libs.sh` from this directory. By default it reads from
   `../../../out` relative to this repository path and will populate
   `system_libs/` with the jars Gradle expects:
   - `framework.jar`
   - `SettingsLib.jar`
   - `SpaLib.jar`
 - If your build output lives somewhere else, pass it explicitly:
   `./pull-system-libs.sh /path/to/out`

You need to do the above once, unless Android Studio can't find some symbol.
In that case, rebuild the relevant platform targets and rerun
`./pull-system-libs.sh`.
