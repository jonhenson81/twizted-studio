# Twizted Studio — CoreAI integration

Twizted Studio consumes the shared CoreAI JVM SDK from the separate private
`jonhenson81/CoreAI` repository. The SDK is pinned as a Git submodule at
`third_party/CoreAI`; the Android Gradle build includes
`third_party/CoreAI/platforms/jvm/coreai-sdk` as `:coreai-sdk`.

## Ownership boundary

- CoreAI owns the shared application-scoped inference API.
- Twizted Studio owns the book/project context, writing prompts, model selection,
  local GGUF file access, JNI lifecycle, and native llama.cpp implementation.
- `TwiztedCoreAIInferenceProvider` adapts the existing `nativeGenerate` JNI
  entry point to CoreAI's `InferenceProvider` interface. It does not bundle a
  second model runtime or copy CoreAI SDK source.
- Writing assistant and Ideas Studio generation now call
  `CoreAIClient.generate()`; the existing prompt content and model path are
  passed through the host adapter.
- Model discovery, downloads, project storage, and writing-specific orchestration
  remain app-owned until their dedicated CoreAI host adapters are implemented.

## Build access

CoreAI is a private repository. A local checkout needs GitHub read access for
the submodule. GitHub Actions needs a read-only fine-grained PAT secret named
`COREAI_READ_TOKEN` with Contents: Read access to `jonhenson81/CoreAI`.
The workflow checks out the exact reviewed CoreAI commit
`96aa465442f0cec842f7d037e4c17133f03bc488`; it does not follow a moving branch.
Never put the token in source files, Gradle configuration, or app resources.

The llama.cpp submodule remains independently pinned and is checked out
separately so the private CoreAI token is not used to access the public native
engine source.

## Verification boundary

Android unit tests, lint, and APK build must pass after the
`COREAI_READ_TOKEN` secret is configured. Physical-device model loading,
generation, cancellation, and memory-pressure behavior still require device
testing.
