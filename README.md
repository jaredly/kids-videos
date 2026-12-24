# Kids Videos Android App

A simple Android app that allows you to browse and play videos from your device's storage.

for kids.
selecting & modifying the "folders to search" is behind pin/biometric lock.


## Development

Needs JDK 17 and the Android SDK. `./setup.sh` checks the setup and writes `local.properties`.

- `./build.sh` builds a debug APK
- `./gradlew testDebugUnitTest` runs the tests

| Class | Role |
|---|---|
| `MainActivity` | Video grid, menu and parental lock |
| `LibraryViewModel` | Video list, sorting and progress; survives rotation |
| `VideoRepository` | Chosen folders, scanning and saved settings |
| `MediaMetadataLoader` | Thumbnails and durations, with a disk cache |
| `VideoPlayerActivity` | Playback; `PlaybackPositions` remembers where you left off |
