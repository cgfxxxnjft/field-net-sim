# FieldNet Sim — On-Device Android Network Condition Simulator

Zero-root Android app (`minSdk 26`, `targetSdk 34`, `compileSdk 35`) for field diagnostics and live-streaming network stress testing.

## Architecture
- **Go Packet Engine (`go-engine/`)**: Uses `gVisor netstack` + a custom microsecond-accurate packet impairment pipeline (Silent Blackout, Latency, Jitter, Packet Loss + Gilbert-Elliott Burst Loss, Upload/Download Bandwidth Cap, and exact millisecond Auto-Recovery Timer). Cross-compiled as static ELF binaries into `app/src/main/jniLibs/{arm64-v8a,armeabi-v7a}/libnetengine.so`.
- **Android VPN Service (`FieldNetVpnService.kt`)**: Local `VpnService` TUN tunnel with per-app targeting (`addAllowedApplication`) and `VpnService.protect(fd)` over an abstract `LocalServerSocket` (`SCM_RIGHTS`).
- **Floating On-Screen Overlay (`FloatingOverlayManager.kt`)**:
  - **Field Pill Mode** (simple 1-tap toggle + live ms countdown + quick preset drawer).
  - **Stream Deck Mini-Dock** (4 instant keys: `NORM`, `JITTER`, `LOW UP`, `DROP` + collapsible header).
- **Jetpack Compose UI**: Control Dashboard, Custom Lab (A-to-Z sliders + exact ms input), Per-App Target Picker, and built-in Plain-English Simple Guide.

## Rebuild Commands
```bash
# 1. Test & cross-compile Go engine
cd go-engine
go test -v ./...
CGO_ENABLED=0 GOOS=linux GOARCH=arm64 go build -trimpath -ldflags="-s -w" -o ../app/src/main/jniLibs/arm64-v8a/libnetengine.so .
CGO_ENABLED=0 GOOS=linux GOARCH=arm GOARM=7 go build -trimpath -ldflags="-s -w" -o ../app/src/main/jniLibs/armeabi-v7a/libnetengine.so .

# 2. Run Android unit tests & build release APK
cd ..
./gradlew testReleaseUnitTest assembleRelease
```
