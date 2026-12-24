# TV Guard

An Android app that checks a TV box for apps with the same names as known malware. It is made for cheap or uncertified boxes and works with a TV remote.

**Status:** early development. It has run on one TV box, and there is no release yet.

## What it does

- Compares the names of all installed apps with a short list of known TV box malware, such as XCPE, Vo1d, and BADBOX 3.0.
- Shows which app matched, why, and which research report the name comes from.
- Downloads a newer list each time it opens, and accepts it only if it is signed with this project's key.

## What it does not do

- It cannot prove that a box is clean. Malware hidden in the firmware, or using a new name, is not found.
- The list covers only a few names per malware family. For BADBOX it has two, both from version 3.0.
- It does not remove or disable anything, and it does not need root.
- It sends nothing about your box. Downloading the list shows GitHub your IP address, like any download.

## Build

You need JDK 17 and the Android SDK with platform 36. Set `sdk.dir` in `local.properties` to your SDK folder.

- `./gradlew check` runs the tests and linters.
- `./gradlew assembleDebug` writes `app/build/outputs/apk/debug/app-debug.apk`.

It runs on Android 10 and up.

## The malware list

The list is `app/src/main/assets/threat-db.json`. Every name in it cites the research it comes from. `threat-db/threat-db.signed` is the signed copy that the app downloads.

## License

No license has been chosen yet, so all rights are reserved for now.
