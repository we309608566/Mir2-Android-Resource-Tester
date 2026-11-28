# Mir2 Android Resource Tester

An early Android test harness for inspecting a locally selected Legend of Mir resource folder.

## Use
1. Install the debug APK from the GitHub Actions artifact.
2. Launch the app and choose the `mir2` folder in Android's system folder picker.
3. The app stores the granted folder permission and scans WIX/WIL/MAP/WAV files.

The app does not silently access all storage. On Android 11+, select the `mir2` subfolder rather than the storage root if the picker blocks the root.

## Current scope
- Recursively counts WIX, WIL, MAP and WAV files.
- Performs preliminary WIX index checks against sibling WIL file names and lengths.
- Checks MAP dimensions and a tentative 12-byte-per-cell layout hypothesis.
- Does **not** yet decode WIL images or render maps.

This repository contains only the Android tester source. Do not commit proprietary client assets, executables, DLLs, server credentials, or private configuration.

## Build
GitHub Actions builds a debug APK on pushes and manual dispatch.
