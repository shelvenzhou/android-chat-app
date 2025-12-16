# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

Android chat application with TEE (Trusted Execution Environment) verification capabilities. Built with Kotlin and Jetpack Compose, the app features dual chat modes (normal and incognito) with hardware attestation verification for incognito sessions.

## Build and Test Commands

### Environment Setup
The project requires a custom ANDROID_HOME path:
```bash
export ANDROID_HOME=/mnt/nvme0/home/shelven/Documents/demo-vivo/android_home
```

### Running Tests
```bash
export ANDROID_HOME=/mnt/nvme0/home/shelven/Documents/demo-vivo/android_home && /mnt/nvme0/home/shelven/.local/opt/gradle/gradle-9.2.1/bin/gradle testDebugUnitTest
```

### Common Gradle Tasks
```bash
# Build debug APK
./gradlew assembleDebug

# Install on connected device
./gradlew installDebug

# Run all tests
./gradlew test

# Clean build
./gradlew clean
```

## Architecture

### Package Structure
- `com.example.androidchatapp` - Root package
  - `network/` - API services (OpenAIService, RedpillService)
  - `tee/` - TEE verification logic (TeeVerifier, QuoteParser)
  - `ui/` - Compose UI components (ChatScreen, Theme)

### Core Components

**ChatViewModel** ([ChatViewModel.kt](app/src/main/java/com/example/androidchatapp/ChatViewModel.kt))
- Manages chat state and message histories (separate for normal/incognito modes)
- Handles API configuration (base URL, API key, model selection)
- Orchestrates TEE verification flow when entering incognito mode
- Uses coroutines for async network operations

**Network Services**
- **OpenAIService**: Configurable chat completions endpoint (can point to any OpenAI-compatible API)
- **RedpillService**: Fixed endpoint at `api.redpill.ai` for model enumeration and attestation reports

**TEE Verification** ([TeeVerifier.kt](app/src/main/java/com/example/androidchatapp/tee/TeeVerifier.kt))
- Verifies Nvidia GPU attestations (JWT format with Base64-encoded payloads)
- Parses Intel TDX/SGX quotes (binary format) to extract:
  - MRTD (Measurement Root of Trust for TD)
  - RTMR0-RTMR3 (Runtime Measurement Registers)
- QuoteParser follows TDX 1.0 specification with hardcoded offsets for binary parsing

### Key Architectural Patterns

**Dual Chat Mode System**
The app maintains completely separate message histories for normal and incognito modes:
- Switching to incognito: Preserves normal messages, starts fresh incognito history
- Switching from incognito to normal: Clears incognito messages (privacy feature)
- Each mode uses the same API endpoint but different message contexts

**TEE Verification Flow**
When entering incognito mode, the app:
1. Calls RedpillService.getModels() to enumerate available models
2. Finds the model matching the configured model ID
3. Fetches the attestation report for that model (GET /v1/attestation/report)
4. Parses the report containing:
   - `nvidia_payload`: JSON with evidence_list array of JWT tokens
   - `intel_quote`: Hex-encoded binary TDX/SGX quote
5. Validates both attestations and displays verification status in UI

**Binary Quote Parsing**
The QuoteParser implements manual binary parsing of Intel TDX quotes:
- Header: 48 bytes (version, attestation key type, TEE type, etc.)
- Body offsets calculated from TDX 1.0 spec:
  - MRTD at offset 184 (48 bytes)
  - RTMR0 at offset 376 (48 bytes each for RTMR0-3)
- Uses little-endian ByteBuffer for correct byte ordering

## Dependencies

- **UI**: Jetpack Compose with Material3
- **Networking**: Retrofit + OkHttp with logging interceptor
- **Async**: Kotlin Coroutines
- **Serialization**: Gson
- **Testing**: JUnit 4, org.json for test data parsing

## Configuration Notes

- **Namespace**: `com.example.androidchatapp`
- **Min SDK**: 26 (Android 8.0)
- **Target SDK**: 34 (Android 14)
- **Kotlin**: 1.9.23
- **Compose Compiler**: 1.5.11
- **Java Version**: 1.8

## Testing

Tests are located in [app/src/test/](app/src/test/java/com/example/androidchatapp/):
- **TeeVerifierTest**: Uses real attestation data from Redpill API to verify parsing logic
- Tests validate hex parsing, quote structure parsing, and full verification flow
- Real data constants embedded in test file for reproducible testing

## Important Implementation Details

**API Key Handling**
The default API key is hardcoded in ChatViewModel.kt for development. In production builds, this should be externalized or removed.

**Service Initialization**
- RedpillService is initialized once at ViewModel creation with fixed base URL
- OpenAIService is recreated when baseUrl changes via updateOpenAIService()
- HTTP logging interceptor is enabled for debugging

**State Management**
- Uses Compose mutableStateOf and mutableStateListOf for reactive UI updates
- ViewModel survives configuration changes
- Message lists are maintained in memory only (no persistence)

**Quote Parsing Offsets**
If working with different TEE types or TDX versions, the hardcoded offsets in QuoteParser.parse() may need adjustment. The current implementation assumes TDX 1.0 format (teeType == 0x81).
