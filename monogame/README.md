# 东夷蛮荒 — MonoGame Android mainline

This is the C# / MonoGame Android implementation track. It is intentionally
separate from the existing Kotlin resource-test harness so the previous
prototype remains available for comparison.

## Fixed product settings

- Display name: 东夷蛮荒
- Application ID: `com.mir2.android`
- Logical render size: 800x600 (original client coordinates)
- Runtime assets: user-provided 10th Anniversary client folder at
  `/storage/emulated/0/mir2/`
- First milestone: offline-only resource loading and rendering, then the
  local simulated account/character flow and controllable Bichon city scene.

## Current status

This commit is only the Android/MonoGame host scaffold. It does not claim
WIL/WIX, MAP, animation, login flow, or movement acceptance. No proprietary
client assets are copied into this repository.

## Build prerequisites

- .NET 8 SDK with Android workload
- Java JDK and Android SDK
- MonoGame.Framework.Android 3.8.6.1

Build from this directory with:

```sh
dotnet workload install android
dotnet build Mir2.MonoGame.Android.csproj -c Debug
```
