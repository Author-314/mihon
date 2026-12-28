# Mihon for Windows

Mihon for Windows is a desktop manga reader for Windows 11 x64. It has its own Kotlin and Compose interface and runs a bundled Suwayomi extension engine on the same PC.

## Install and read

1. Download the Windows x64 MSI from the fork’s [GitHub releases](https://github.com/Author-314/mihon/releases).
2. Run the installer and open **Mihon for Windows** from Start. Windows may warn about or block an unsigned installer. [Microsoft SmartScreen guidance](https://learn.microsoft.com/en-us/windows/apps/package-and-deploy/smartscreen-reputation)
3. Open **Extensions** and select **Add Keiyoushi**, or use **Add store** to paste a repository URL. Install the extensions you want to use.
4. Open **Sources**, choose a source, and search for a series. Open a chapter or add the series to your library.
5. Use **Continue reading** from the library to return to the last page you read. In the reader, the arrow keys change pages and Escape returns to the series.

The engine stores the library and progress in the current user’s local app data. It may download browser components on first launch for extensions that require them.

## Build from source

Use Windows 11 x64 with JDK 21. The desktop build uses the fork’s Gradle wrapper and is configured independently of the Android build.

Prepare the pinned [Suwayomi](https://github.com/Suwayomi/Suwayomi-Server/releases/tag/v2.4.2373) and [libavif](https://github.com/AOMediaCodec/libavif/releases/tag/v1.4.2) Windows binaries. The script checks the archives and stages the license notices.

~~~powershell
$dependencies = .\desktop\prepare-windows.ps1
$env:MIHON_SUWAYOMI_BUNDLE = $dependencies.Suwayomi
$env:MIHON_LIBAVIF_BUNDLE = $dependencies.LibAvif
.\gradlew.bat -p desktop check run
.\gradlew.bat -p desktop packageMsi "-PsuwayomiBundle=$env:MIHON_SUWAYOMI_BUNDLE" "-PlibavifBundle=$env:MIHON_LIBAVIF_BUNDLE"
~~~

The installer is written under `desktop\build\compose\binaries\main\msi`.

## Licenses

Mihon uses the [Apache License 2.0](../LICENSE). The bundled Suwayomi engine uses the [Mozilla Public License 2.0](https://github.com/Suwayomi/Suwayomi-Server/blob/v2.4.2373/LICENSE). Its corresponding source is available at the [v2.4.2373 tag](https://github.com/Suwayomi/Suwayomi-Server/tree/v2.4.2373). The installer includes notices for the [libavif image decoder](https://github.com/AOMediaCodec/libavif/tree/v1.4.2) and the bundled Java runtime.
