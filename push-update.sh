#!/bin/sh

# SPDX-FileCopyrightText: The LineageOS Project
# SPDX-License-Identifier: Apache-2.0

# Local imports must pass the same verification as downloaded updates.
set -eu
if [ "$#" -lt 1 ] || [ ! -f "$1" ]; then
    echo "Usage: $0 ZIP [SERIAL]" >&2
    exit 1
fi
if [ -n "${2:-}" ]; then
    export ANDROID_SERIAL="$2"
fi
adb push "$1" /sdcard/Download/
adb shell am start -n org.arcvelle.updater/.UpdatesActivity
echo "Select the ZIP from Downloads with Local update."
