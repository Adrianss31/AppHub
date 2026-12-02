# AppHub

Personal Android App Hub for managing your GitHub Releases apps, creating encrypted app-data backups (`.apphub`), and performing fast full migrations to a new phone without root.

## Modules
- `:app` — AppHub Android client (Jetpack Compose, Material 3, Room, OkHttp, WorkManager, `PackageInstaller`, AES-256-GCM encrypted `.apphub` archives).
- `:backup-sdk` — Drop-in `AppHubBackupProvider` (`ContentProvider`) verifying caller signing certificates against AppHub's release certificate SHA-256.

## Supported Apps
- Low-Freq Hunter (`Adrianss31/low-freq-hunter-android`)
- Mithril (`Adrianss31/mithril`)
- Rewards Auto (`Adrianss31/microsoft-rewards-android`)
- Sottovoce (`Adrianss31/sottovoce`)
- Spese (`Adrianss31/spese`)
- SwitchPulse (`Adrianss31/SwitchPulse`)
- Parkspot (`Adrianss31/park-spot`)
- Foglia (`Adrianss31/foglia`)
- AppHub (`Adrianss31/AppHub`)
