# Android file-saving checks

These checks load production classes from a supplied VibeToon APK. They do not install the APK, open the app, or access its private data. Each run uses a new directory under `/data/local/tmp` and removes only that directory afterwards. Build output and logs remain under the repository's ignored `build/android-checks` directory by default.

## Requirements

- A built, unminified VibeToon APK containing the saving fixes.
- JDK 17 with `javac` and `jar` available through `JAVA_HOME` or `PATH`.
- Android SDK platform 35, Build Tools 35.0.0, and Platform Tools. Existing installations are used. The runner downloads nothing and does not accept licenses.
- PowerShell 5.1 or 7 on Windows. The runner can also select extensionless SDK tools on other PowerShell hosts, but those hosts have not been tested.
- A connected Android device or emulator, API 26 or later, with ADB shell UID 2000. A root shell bypasses the real permission failure check and is rejected.

## Run

Build the APK with the repository's usual build command first. Set `ANDROID_SDK_ROOT` and `JAVA_HOME`, then run from the repository root.

```powershell
./tools/android-checks/run.ps1 -Serial emulator-5556
```

An explicit SDK and APK can also be supplied.

```powershell
./tools/android-checks/run.ps1 -SdkRoot $env:ANDROID_HOME -Serial $env:ANDROID_SERIAL -Apk ./app/build/outputs/apk/debug/app-debug.apk
```

Use `-Suite save` or `-Suite liquify` to select one group. `-CompileOnly` builds the Java probes without accessing a device or requiring an APK. `-BuildToolsVersion`, `-Platform`, `-JavaHome`, and `-OutputDirectory` override the tool and output locations. `-KeepDeviceFiles` preserves the unique device directory for investigating a failure.

The runner records the APK SHA256 and command output in `results.log`. A failed command or assertion causes a terminating error. Both groups together should report `RESULT 6/6` and `RESULT 10/10`.

## Coverage

The save group checks initial publication, 25 replacements of an existing target, missing temporary files, failure to replace a nonempty directory, and export publication. It verifies preservation of existing files on failure.

The Liquify group checks immutable snapshots, a real Android EACCES failure, successful retry after restoring permissions, exact decoded PNG pixels, a new snapshot arriving during a write, separate drawings of a layer, version-path remapping, project isolation, and discard followed by a new session. It also tests every valid premultiplied alpha/channel pair through the raw RGBA and ARGB snapshot PNG writers, including decoding and four resaves of each path, and rejects invalid raw pixel ranges.

The Liquify writer callback intentionally completes synchronously. These checks exercise the production queue and PNG writer, including Android file and bitmap APIs. They do not run the editor UI or MainViewModel, simulate every coroutine scheduling order, or prove recovery after process termination. Run the normal unit tests and UI regression checklist as well.

## First Liquify stroke on a PSD layer

1. Import the bundled test PSD into a fresh project. Choose layer 53 (чолка) before any raster edits exist.
2. Activate Liquify. After the texture loads, drag across the layer once. Check that Undo is enabled and autosave creates assets/liq_53.png without changing the PSD.
3. Undo and redo the stroke. Check that the edited image returns, then close and reopen the project and make another stroke.
4. Repeat on a fresh copy, switching layers during loading. Check that only the final layer changes. On a disposable emulator, deny writes to its assets folder for one stroke, restore access and verify the retry without another stroke.
