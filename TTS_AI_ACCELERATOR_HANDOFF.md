# TTS and AI accelerator handoff

Updated: 2026-08-30

## Current state

- App checkout: `skald/` (not the sibling `skald-ui-fixes/` or `skald-oxfix/` copies).
- App unit tests pass with `./gradlew :app:testDebugUnitTest --no-daemon`.
- The bundled `sherpa-onnx-1.13.5.aar` contains ARM32/ARM64 libraries and a callable NNAPI path. Its ORT binary contains XNNPACK code, but sherpa's provider wrapper has no XNNPACK attach branch; the previous `provider="xnnpack"` UI was therefore removed rather than labeling silent CPU fallback as acceleration. GPU/QNN are not callable TTS providers in this AAR.
- TTS supports system/vendor engines plus Kokoro, Matcha, Piper, Kitten, and Pocket. Neural engines share the same provider/thread configuration and fall back to CPU if provider session creation fails.
- LLM acceleration uses proven llama.cpp accelerators only; Vulkan probing and generation are isolated so a bad driver cannot crash the main process. LiteRT-LM bundles use GPU with bounded CPU fallback.

## Changes made in this pass

1. `Application.kt`: accelerator warm-up now runs only in the main process. Previously `:llamavk` also launched the warm-up and could bind/probe recursively from inside the crash-isolation process.
2. `OnDeviceLlm.kt`: removed `runBlocking` from the model-load path. The GPU preference is now read suspending before entering the model monitor.
3. `AudiobookGenerator.kt`: synthesis failures are no longer ignored. A failed sentence now aborts the temporary WAV and leaves a resumable failed job instead of publishing a chapter with missing audio.
4. `TtsEngineProvider.kt`: serialized engine reloads, restored the active voice after hardware probes, used warmed median provider timings, rejected invalid provider strings, and made settings changes recreate the effective session immediately.
5. `PocketTtsEngine.kt`: replaced a broken big-endian/reference WAV parser. Valid RIFF files previously always fell back to a sine wave; stereo was also truncated. Invalid clips are now rejected, valid PCM/float clips are downmixed correctly, and tests cover the parser.
6. `NarrationPlayer.kt`: handles partial `AudioTrack.write()` results without dropping sample tails and surfaces write failures instead of silently skipping sentences.
7. `AndroidManifest.xml` / `VendorTtsEngine.kt`: declared Android 11+ TTS-service visibility, detect whether a vendor engine really exists, and fixed fallback order so a nonexistent vendor engine cannot hide installed neural voices.
8. `ComputeReport.kt`: XNNPACK-style CPU optimization is no longer described as dedicated hardware acceleration; NNAPI/GPU are the only hardware-accelerated winners.

## Runtime policy

- Do not infer acceleration from the device name. Keep the hardware probe as the authority.
- TTS Auto races CPU against NNAPI using a warm-up and three-run median. NNAPI must beat CPU by at least 5%; a requested-provider label is never accepted as proof because ORT may partition unsupported nodes back to CPU.
- Generic sherpa GPU, Vulkan/OpenCL, Qualcomm QNN, RKNN and Core ML routes are unavailable in the shipped Android AAR. Do not add provider strings without a runtime compiled to attach them.
- Vendor TTS is an independent route and may use an OEM NPU internally, but the Android API does not expose that fact. Report its measured RTF, not an unverified NPU badge.
- For live narration, optimize time-to-first-audio and keep one warm engine. For conversion, optimize measured real-time factor and thread count.
- llama.cpp GPU layers must remain gated by a successful allocation probe. Never force Vulkan in the main process.
- Keep the 90-second warm llama.cpp handle window for follow-up questions; it avoids reloading/offloading the model on every turn.

## Device verification still required

### Pocket voice cloning (implemented)

Pocket now accepts user reference clips from the Voice settings tab. The picker
copies the selected WAV into app-private storage (`files/tts/pocket-references`),
validates RIFF/WAVE format and a 0.5–15 second duration, and never uploads the
audio. Imported clips load alongside bundled samples after an engine reload.
The remaining device test is to install/download the Pocket model, import a
real sample, and measure clone quality and real-time factor on hardware.

The settings flow was simplified with the local `frontend-design` guidance for
task-focused copy/hierarchy and `m3-expressive` guidance for accessible controls.
Expressive APIs were not introduced globally because this focused redesign does
not require a theme migration.

Run the instrumentation benchmark on representative ARM64 devices:

```bash
./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.skald.data.tts.TtsEngineBenchmarkTest
```

Capture, per model/provider: session load time, first-audio latency, warm RTF, selected provider, thread count, and whether fallback occurred. Test at least one Snapdragon/Adreno, Tensor, Exynos/Mali, and a low-memory device. Host unit tests cannot prove vendor NNAPI/GPU driver behavior.

### Hardware backlog

1. Install at least Piper, Matcha and Pocket, then run the benchmark above on each device. Confirm NNAPI is selected only when its median is at least 5% faster.
2. Exercise provider switching while narration is playing; verify the buffered sentence finishes and the next sentence uses the rebuilt session without an error.
3. Verify Samsung/Xiaomi/Huawei vendor voices are visible on Android 11+ and record their RTF. Do not assume their implementation uses the NPU.
4. For Snapdragon-only QNN, build a separate sherpa/ORT flavor with the Qualcomm QNN EP and required Qualcomm runtime libraries, then validate model operator coverage and redistribution terms. The stock AAR cannot test this path.
5. A generic GPU TTS flavor requires a different inference runtime/model export (for example a proven LiteRT GPU-compatible TTS graph). Validate dynamic-shape/operator coverage and audio parity before adding it; passing `gpu`, `vulkan`, or `opencl` to the current sherpa config only falls back.

## Known unrelated failure

The aggregate `testDebugUnitTest` task currently fails two `material-mascot` tests with `NoSuchMethodError`. The app-only suite passes; the mascot failure predates and is separate from the TTS/AI path.
