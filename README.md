# Notification Demo

Native Android notification demo with a Vue message console and a WebSocket backend.

## Structure

- `src/web`: Vue + Vite browser console for sending messages and seeing Android selections.
- `src/server`: Node.js WebSocket backend.
- `src/android`: native Android Gradle project.
- `src/android/app/src/main/java/com/liet/notification`: Android app and foreground WebSocket service.

## Requirements

- Node.js with pnpm enabled through Corepack.
- Android Studio or Android SDK/Gradle for Android builds.
- Android device/emulator on the same network as the backend when testing notifications.

## Install

```bash
pnpm install
```

## Run

Start the WebSocket backend:

```bash
pnpm dev
```

Start the Vue console in another terminal:

```bash
pnpm web
```

Open the printed Vite URL in a browser. The console defaults to:

```text
ws://localhost:8787/ws
```

For Android:

- Emulator: use `ws://10.0.2.2:8787/ws`.
- Physical device: use the LAN URL printed by the backend, for example `ws://192.168.x.x:8787/ws`.

Build the Android APK:

```bash
pnpm android:build
```

Install it on a connected device:

```bash
pnpm android:install
```

## Notes

- The Android app is now native Java UI plus a foreground service. The old Capacitor WebView page and plugin code were removed.
- The backend keeps messages in memory only, so restarting it clears the message list.
