<div align="center">
  <img src="app/src/main/res/drawable/ic_langchat_logo.png" alt="LangChat App Icon" width="112" />
  <h1>LangChat</h1>
  <p><strong>100% On-Device Multilingual Speech Interpreter, Phonetic Romanizer &amp; Distributed 3-Phone Wi-Fi AI Cluster for Android</strong></p>

  <p>
    <img src="https://img.shields.io/badge/Android-API%2024%2B-0A0A0A?style=flat-square" alt="Android API 24+" />
    <img src="https://img.shields.io/badge/Kotlin-2.4-0A0A0A?style=flat-square" alt="Kotlin" />
    <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-0A0A0A?style=flat-square" alt="Jetpack Compose Material 3" />
    <img src="https://img.shields.io/badge/Runtime-LiteRT--LM%20%2B%20Sherpa--ONNX-D92D20?style=flat-square" alt="LiteRT-LM + Sherpa-ONNX" />
    <img src="https://img.shields.io/badge/Inference-100%25%20Local%20%2F%20LAN-0A0A0A?style=flat-square" alt="100% Local / LAN" />
  </p>
</div>

---

**LangChat** listens to spoken conversations in another language, transcribes them locally, translates and **phonetically romanizes** what was said into easy-to-pronounce English letters, and suggests ready-to-speak replies with Text-to-Speech—completely offline with **zero cloud APIs**.

Got spare Android phones on the same Wi-Fi? Turn up to 3 phones into a **distributed local AI cluster** with zero-config mDNS discovery and real-time Server-Sent Events (SSE) token streaming so speech recognition, translation, and reply generation run **in parallel**.

---

## Table of Contents

- [Core Features](#core-features)
- [Architecture & 3-Phone Wi-Fi Cluster](#architecture--3-phone-wi-fi-cluster)
- [Models Used & Curated Catalog](#models-used--curated-catalog)
- [Real-World Examples](#real-world-examples)
- [Prompt Studio & Output Modes](#prompt-studio--output-modes)
- [Wi-Fi Worker HTTP & SSE API](#wi-fi-worker-http--sse-api)
- [Supported Languages](#supported-languages)
- [Getting Started](#getting-started)
- [Permissions & Privacy](#permissions--privacy)
- [Performance Tuning & Troubleshooting](#performance-tuning--troubleshooting)
- [Tech Stack](#tech-stack)

---

## Core Features

### 1. Five-Stage Conversational Pipeline
- **`01 HEARD` (Speech Recognition)**: Choose between three local ASR modes directly from the main screen:
  - **Android Speech (`MIC`)**: Built-in on-device `SpeechRecognizer` (ready immediately with zero model downloads).
  - **Sherpa-ONNX (`ONNX`)**: Ultra-fast offline encoders (**Whisper**, **Moonshine**, **SenseVoice**) at `70–400 ms`.
  - **LiteRT Audio (`WAV`)**: Captures 16 kHz mono WAV audio and sends it to a local or LAN multimodal `.litertlm` model.
- **`02 MEANING` (Translate & Romanize)**: Detects the spoken language, preserves the native script, produces natural **English phonetic romanization**, and translates into crisp English.
- **`03 REPLIES` (Suggested Responses)**: Generates 3 short, natural spoken replies (**Friendly**, **Neutral**, **Polite**) with phonetic romanization, native script, English gloss, and one-tap **Android TTS** playback.
- **`04 MY REPLY` (Custom English Reply Composer)**: Always available on the Interpret screen—type or **dictate in English** what you want to say, pick any target language (e.g., Hindi, Swedish, Japanese), and instantly get speakable phonetic romanization, native script, and TTS playback.
- **`05 CONTEXT REPLY` (Persistent Chat History & Last-N Dispatch)**:
  - Saves bilingual conversation turns (`Speaker` + `You`) locally in app-private storage (up to 200 turns).
  - Configure a **Last-N** turn window (`1–30`, default `6`) and dispatch it to your local Coordinator or **any connected LAN Worker phone** to recommend context-aware next replies.

### 2. Distributed 1–3 Phone Wi-Fi Compute Cluster
- **Device Roles**: Assign each phone as **Coordinator**, **Worker: Transcribe (`01 ASR`)**, **Worker: Translate (`02 TRN`)**, or **Worker: Replies (`03 RPL`)**.
- **Per-Stage Hybrid Routing**: On the Coordinator, pin each stage independently to `AUTO`, `THIS PHONE` (`LOCAL_ONLY`), or `LAN` (`LAN_ONLY`).
- **True Parallel Dispatch**: Whenever `02 TRN` and `03 RPL` resolve to different physical devices (for example, Coordinator + 1 Worker phone, or 2 separate Worker phones), both stages execute **concurrently** and stream tokens live over Wi-Fi via SSE.
- **Zero-Config Discovery + Manual IP**: Uses Android NSD/mDNS (`_langchat._tcp.`, default port `8766`) with live RTT health pings and a Manual IP dialog for networks where routers block multicast mDNS.
- **Foreground Worker Service**: Runs an embedded coroutine HTTP/1.1 + SSE server inside a foreground `dataSync` service with partial `WakeLock` and low-latency `WifiLock`.

### 3. Low-Latency Engineering
- **Pipe-Delimited Fast Mode (Default)**: Uses compact `Romanized|NativeScript|English` formatting (~60% fewer output tokens than JSON) with automatic raw-output fallback so small 1B–2B models stay fast and reliable.
- **Thinking-Mode Suppression**: Strips `<thought>...</thought>` and `<think>...</think>` reasoning blocks and enforces tight, configurable max-token budgets (`48–1024` tokens).
- **Single-Phone Shared LLM Mode**: Shares one loaded local `.litertlm` model across `02 TRN` and `03 RPL` to prevent out-of-memory crashes on single-device setups.
- **GPU & CPU Backend Switching**: Toggle hardware acceleration per device in the Models tab.

### 4. Editorial Monochrome UI & Adaptive Layout
- High-contrast **Obsidian & Chalk** monochrome design system (`Light` / `Dark` / `System`) with a single functional **Signal Vermilion** (`#D92D20`) accent reserved for live microphone capture and critical errors.
- Custom bundled typography (`Space Grotesk`, `Inter`, `JetBrains Mono`), live audio waveform canvas, and responsive `NavigationBar` (phones) / `NavigationRail` (tablets & foldables).
- Standalone package ID (`com.aistudio.applet.langchat`) and isolated mDNS service/port (`_langchat._tcp.` / `8766`) for conflict-free side-by-side installation.

---

## Architecture & 3-Phone Wi-Fi Cluster

```text
┌────────────────────────────────────────────────────────────────────────────┐
│                        COORDINATOR PHONE (UI + MIC + TTS)                  │
│  ┌──────────────┐    ┌──────────────────────────────────────────────────┐  │
│  │ Audio Capture│───►│ PipelineOrchestrator (Per-Stage AUTO/LOCAL/LAN)  │  │
│  │ (Mic / WAV)  │    └───────────┬──────────────────────────┬───────────┘  │
│  └──────────────┘                │                          │              │
│                        [01 ASR: Local / LAN]      [Persistent Chat History]│
│                                  │                          │              │
│                      ┌───────────┴───────────┐              │ (Last-N)     │
│                      ▼ (Parallel SSE Stream) ▼              ▼              │
└──────────────────────┼───────────────────────┼──────────────┼──────────────┘
                       │ Wi-Fi LAN (HTTP/SSE)  │              │
                       │ mDNS: _langchat._tcp. │              │
                       │ Default Port: 8766    │              │
         ┌─────────────▼─────────────┐   ┌─────▼──────────────▼────────┐
         │  WORKER PHONE 2 (02 TRN)  │   │   WORKER PHONE 3 (03 RPL)   │
         │  POST /translate/stream   │   │   POST /replies/stream      │
         │  LiteRT-LM (1B–2B GPU)    │   │   POST /context-reply/stream│
         │  Qwen 2.5 / Gemma 3       │   │   LiteRT-LM (1.5B–4B GPU)   │
         └───────────────────────────┘   └─────────────────────────────┘
```

> **Single-Phone Mode**: No extra phones are required. When no LAN workers are connected (or when stages are pinned to `THIS PHONE`), LangChat runs the entire pipeline locally on one device.

---

## Models Used & Curated Catalog

LangChat includes an in-app **Curated Model Catalog** (`Models` tab) with one-tap downloads, automatic `.tar.bz2` extraction for Sherpa-ONNX archives, local file import (`.litertlm`, `.task`, `.tar.bz2`), and custom URL downloads.

### Stage 1: Speech-to-Text (ASR — Sherpa-ONNX)

| Model | Engine | Size | Typical Latency | Notes |
| :--- | :--- | :---: | :---: | :--- |
| **Whisper Base Multilingual (INT8)** ⭐ | Sherpa-ONNX | ~140 MB | 200–400 ms | 99+ languages with auto-detection. Best balance of speed and accuracy. |
| **Whisper Tiny Multilingual (INT8)** | Sherpa-ONNX | ~75 MB | 120–250 ms | Smallest multilingual Whisper model for older phones and ultra-fast ASR. |
| **SenseVoice Small (ZH/EN/JA/KO/YUE)** ⭐ | Sherpa-ONNX | ~160 MB | 70–180 ms | Non-autoregressive encoder: 5x–15x faster than Whisper for CJK + English. |
| **Moonshine Tiny (INT8 · EN)** | Sherpa-ONNX | ~95 MB | 80–160 ms | Variable-length encoder (no 30 s padding). Ultra-low latency for English. |
| **Moonshine Base (INT8 · EN)** | Sherpa-ONNX | ~180 MB | 140–280 ms | Higher-accuracy variable-length English encoder. |

*Alternatively, use built-in **Android SpeechRecognizer** (0 MB download) or load a multimodal **Gemma 3n E2B** `.litertlm` model in **LiteRT Audio** mode.*

### Stage 2: Translate & Romanize LLMs (LiteRT-LM)

| Model | Runtime | Size | Typical Latency | HF Token Required? | Notes |
| :--- | :--- | :---: | :---: | :---: | :--- |
| **Qwen 2.5 1.5B Instruct (INT8)** ⭐ | LiteRT-LM (`.task`) | ~1.6 GB | 300–600 ms | **No** (Open) | Strong non-Latin phonetic romanization for Hindi, Arabic, CJK & Korean. |
| **Gemma 3 1B IT (INT4)** ⭐ | LiteRT-LM (`.litertlm`) | ~555 MB | 250–500 ms | Yes | Ultra-light GPU model reaching 50–100+ tok/s on mobile devices. |
| **Gemma 3n E2B IT (INT4)** | LiteRT-LM (`.litertlm`) | ~2.9 GB | 450–800 ms | Yes | High-accuracy multimodal edge model (also works for Stage 1 LiteRT Audio). |

### Stage 3: Contextual Replies & Context Advisor LLMs (LiteRT-LM)

| Model | Runtime | Size | Typical Latency | HF Token Required? | Notes |
| :--- | :--- | :---: | :---: | :---: | :--- |
| **Qwen 2.5 1.5B Instruct (INT8)** ⭐ | LiteRT-LM (`.task`) | ~1.6 GB | 450–800 ms | **No** (Open) | Open download; fast parallel reply generation in Pipe-Delimited mode. |
| **Gemma 3n E2B IT (INT4)** ⭐ | LiteRT-LM (`.litertlm`) | ~2.9 GB | 550–900 ms | Yes | Natural conversational replies; great on a 2nd/3rd phone in parallel. |
| **Gemma 3n E4B IT (INT4)** | LiteRT-LM (`.litertlm`) | ~4.4 GB | 900–1500 ms | Yes | Highest conversational nuance; ideal on dedicated Phone 3 so Stage 2 never waits. |

⭐ = *Recommended in catalog.* Gated Hugging Face models (Gemma family) require accepting the model license on Hugging Face and pasting a read-only Hugging Face Access Token (`hf_...`) into the download dialog in the **Models** tab.

---

## Real-World Examples

### Example 1: Live Hindi → English Interpretation (`01 HEARD` → `02 MEANING` → `03 REPLIES`)

1. **Speaker says (Hindi):**
   > `"नमस्ते, क्या आप मुझे स्टेशन का रास्ता बता सकते हैं?"`
2. **`01 HEARD` (Sherpa-ONNX Whisper Base — ~240 ms):**
   - Detected Language: `Hindi` (`hi-IN`)
   - Native Transcript: `नमस्ते, क्या आप मुझे स्टेशन का रास्ता बता सकते हैं?`
3. **`02 MEANING` (Qwen 2.5 1.5B — Pipe-Delimited output):**
   ```text
   Hindi|Namaste, kya aap mujhe station ka rasta bata sakte hain?|Hello, could you tell me the way to the station?
   ```
   - **Romanized:** `Namaste, kya aap mujhe station ka rasta bata sakte hain?`
   - **English:** `Hello, could you tell me the way to the station?`
4. **`03 REPLIES` (Streamed in parallel — tap any card to hear via TTS):**
   | Tone | Say Aloud (Romanized) | Native Script | English Meaning |
   | :--- | :--- | :--- | :--- |
   | **Friendly** | `Haan, bilkul! Seedha jaaiye aur baayein mudiye.` | `हाँ, बिल्कुल! सीधा जाइए और बाएँ मुड़िए।` | Yes, of course! Go straight and turn left. |
   | **Neutral** | `Station yahan se paanch minute door hai.` | `स्टेशन यहाँ से पाँच मिनट दूर है।` | The station is five minutes from here. |
   | **Polite** | `Maaf kijiye, mujhe theek se pata nahi hai.` | `माफ़ कीजिए, मुझे ठीक से पता नहीं है।` | Sorry, I'm not completely sure. |

---

### Example 2: Swedish Conversation & Custom English Reply (`04 MY REPLY`)

Suppose someone asks you in Swedish: **`"Ursäkta, får jag sitta här vid fönstret?"`** (*"Excuse me, may I sit here by the window?"*).

Using **`04 MY REPLY`**, you tap the English dictation mic (or type) and enter:
- **Your English Reply:** `"Of course, please go ahead! I'll move my bag."`
- **Target Language:** `Swedish (Svenska · sv-SE)`
- **Model Output (Pipe-Delimited):**
  ```text
  Självklart, varsågod! Jag flyttar min väska.|Självklart, varsågod! Jag flyttar min väska.
  ```
- **Action:** Read the phrasing directly, tap **Speak** to play native Swedish TTS, or tap **Save** to log it into your local Chat History.

---

### Example 3: Multi-Turn Context Dispatch (`05 CONTEXT REPLY`)

With Chat History enabled and **Last-N** set to `3` turns:

```text
Speaker (Japanese): Welcome! · romanized: Irasshaimase
You (Japanese): Table for two. · romanized: Futari desu
Speaker (Japanese): Non-smoking seat? · romanized: Kin'en-seki desu ka?
```

Tap **`SEND LAST 3 → RECOMMEND REPLY`** and select either `THIS PHONE` or a connected LAN Worker (e.g., `Phone 3 · 192.168.1.21:8766`). The worker streams 3 context-aware continuations:

```text
Hai, kin'en-seki de onegaishimasu.|はい、禁煙席でお願いします。|Yes, non-smoking please.
Dochira demo daijoubu desu.|どちらでも大丈夫です。|Either is fine.
Mado-gawa no seki wa aite imasu ka?|窓側の席は空いていますか？|Is a window seat available?
```

---

## Prompt Studio & Output Modes

Open the **Prompts** tab to switch parsing modes or customize any of the 5 prompt templates (`01 ASR`, `02 TRN`, `03 RPL`, `04 MY REPLY`, `05 CONTEXT`).

| Mode | Format | Best For |
| :--- | :--- | :--- |
| **`PIPE_DELIMITED`** *(Default)* | `Romanized\|NativeScript\|English` | Lowest latency (~60% fewer decode tokens than JSON) on 1B–2B models. |
| **`JSON_WITH_RAW_FALLBACK`** | Strict JSON object with automatic raw fallback | Larger models (2B–4B+) when structured tone labels are preferred. |
| **`FREEFORM_TEXT`** | Plain natural text | Custom experimental prompts; displays output verbatim and extracts speakable lines for TTS. |

**Supported Template Variables:**
- `{{DETECTED_LANG}}` — Language name detected in Stage 1 or chosen by the user.
- `{{RAW_TRANSCRIPT}}` — Raw speech transcript from Stage 1.
- `{{NATIVE_TEXT}}` — Native-script transcript.
- `{{ENGLISH_TRANSLATION}}` — English translation produced in Stage 2.
- `{{TARGET_LANG}}` — Target language selected for Custom Reply or Context Recommendations.
- `{{USER_ENGLISH_REPLY}}` — User's typed or dictated English reply.
- `{{CHAT_HISTORY}}` — Formatted Last-N conversation history block.

---

## Wi-Fi Worker HTTP & SSE API

When a phone is running in any Worker role, `MeshHttpServer` exposes a lightweight local HTTP/1.1 + SSE API on port `8766` (configurable):

| Method | Endpoint | Description |
| :--- | :--- | :--- |
| `GET` | `/health` | Returns node role, loaded model, ASR engine (`SHERPA_ONNX` / `LITERT_AUDIO`), and `streaming: true`. |
| `POST` | `/transcribe` | Accepts base64-encoded 16 kHz WAV (`audio_base64`) and returns transcript + detected language. |
| `POST` | `/translate` | Runs Stage 2 translation/romanization and returns a JSON response. |
| `POST` | `/translate/stream` | Streams Stage 2 tokens live over `text/event-stream` (`{"delta": "..."}` frames + final `{"done": true}`). |
| `POST` | `/replies` | Runs Stage 3 reply generation and returns a JSON response. |
| `POST` | `/replies/stream` | Streams Stage 3 reply tokens live over `text/event-stream`. |
| `POST` | `/context-reply` | Generates context-aware replies from a `history` array or rendered prompt. |
| `POST` | `/context-reply/stream` | Streams context-aware replies live over `text/event-stream`. |

**Quick Health Check from another device on the same Wi-Fi:**
```bash
curl http://<WORKER_PHONE_IP>:8766/health
```

---

## Supported Languages

Built-in quick-select language chips include:
**Auto Detect**, **Hindi (`हिन्दी`)**, **Swedish (`Svenska`)**, **Japanese (`日本語`)**, **Spanish (`Español`)**, **Arabic (`العربية`)**, **Korean (`한국어`)**, **Mandarin (`中文`)**, **French (`Français`)**, **German (`Deutsch`)**, **Russian (`Русский`)**, **Tamil (`தமிழ்`)**, **Thai (`ไทย`)**, **Portuguese (`Português`)**, **Italian (`Italiano`)**, **Turkish (`Türkçe`)**, **Vietnamese (`Tiếng Việt`)**, and **English**.

With **Whisper Base / Tiny**, Stage 1 supports **99+ languages** via automatic language detection.

---

## Getting Started

### Prerequisites
- **Android Studio** (Meerkat / Narwhal or newer) with Android SDK 36
- **JDK 11+**
- **Android device** running **Android 7.0 (API 24)+** (6–8 GB+ RAM recommended for local LiteRT-LM models)

### Build & Test
```bash
# Clone the repository
git clone <your-repo-url>
cd <your-repo-directory>

# Build Debug APK
./gradlew :app:assembleDebug

# Run unit tests (response parsers, Sherpa WAV/model detection, chat history, parallel routing)
./gradlew :app:testDebugUnitTest --tests com.example.PipelineAndParserTest
```

### First-Launch Setup (Single Phone)
1. Install and launch **LangChat** (`applicationId = com.aistudio.applet.langchat`).
2. Open the **Models** tab → tap **Curated Model Catalog**.
3. Download **Qwen 2.5 1.5B Instruct (INT8)** (no token required) into **02 TRN**, then tap **LOAD**.
   - Keep **Shared Local Model** enabled so `03 RPL` automatically reuses the same loaded model in RAM.
4. *(Optional)* Download **Whisper Base Multilingual** (or **SenseVoice Small**) for offline `ONNX` transcription, or use **Android Speech (`MIC`)** right away.
5. Return to **Interpret**, select a language (or `Auto Detect`), and tap **LISTEN**.

### Multi-Phone Wi-Fi Cluster Setup (2–3 Phones)
1. Connect all phones to the **same Wi-Fi network**.
2. On **Phone 2**, open **Mesh** → select **Worker: Translate (`02 TRN`)**, load a Stage 2 model in **Models**, and tap **Start Worker Node**.
3. *(Optional)* On **Phone 3**, open **Mesh** → select **Worker: Replies (`03 RPL`)**, load a Stage 3 model (e.g., Gemma 3n E2B or E4B), and tap **Start Worker Node**.
4. On **Phone 1 (Coordinator)**, open **Mesh** → tap **Scan LAN** (or **Add Manual IP** using port `8766`).
5. Once healthy peers appear, Stage 2 and Stage 3 automatically display **`PARALLEL DISPATCH ARMED`** and stream concurrently on every turn.

---

## Permissions & Privacy

LangChat runs **100% offline during conversations**—no audio, transcripts, translations, or chat logs are ever sent to external servers. Internet access is used only when you explicitly download models from GitHub/Hugging Face or communicate over your private local Wi-Fi LAN.

| Permission | Purpose |
| :--- | :--- |
| `RECORD_AUDIO` | Captures live speech for Stage 1 ASR and English dictation in `04 MY REPLY`. |
| `INTERNET` & `ACCESS_NETWORK_STATE` | Downloads on-device models on demand and sends LAN HTTP/SSE requests to local Worker phones. |
| `ACCESS_WIFI_STATE` & `CHANGE_WIFI_MULTICAST_STATE` | Reads local Wi-Fi IP and enables mDNS (`_langchat._tcp.`) peer discovery. |
| `FOREGROUND_SERVICE` & `FOREGROUND_SERVICE_DATA_SYNC` | Keeps the Worker HTTP/SSE server alive while the screen is off. |
| `POST_NOTIFICATIONS` | Displays the ongoing `LangChat Worker Active` notification on Android 13+. |
| `WAKE_LOCK` | Prevents CPU sleep during active Worker inference sessions (4-hour safety timeout). |

---

## Performance Tuning & Troubleshooting

- **mDNS peers not showing up on Wi-Fi?** Some hotel, campus, or mesh routers block multicast UDP (`mDNS`). Tap **Add Manual IP** on the Coordinator and enter the Worker phone's IP address shown on its Mesh screen with port `8766`.
- **Slow first response?** Tap **LOAD** (or **WARM UP** in Mesh) before starting a conversation so weights are pre-loaded into RAM/GPU before you tap **LISTEN**.
- **GPU initialization error on older devices?** Switch **Hardware Backend** from `GPU` to `CPU` in the **Models** tab.
- **401 / 403 error downloading Gemma models?** Gemma 3 / 3n weights are gated on Hugging Face. Accept the license on the model's Hugging Face page and paste a valid `hf_...` read token in the download dialog, or choose **Qwen 2.5 1.5B Instruct** which requires no token.
- **Reducing latency further:** Keep **Pipe-Delimited Fast (`|`)** mode enabled, keep **Disable Thinking Mode** ON, keep **Wi-Fi SSE Streaming** ON, and keep `Translate Max Tokens` around `96–128`.

---

## Tech Stack

- **UI & Architecture**: Kotlin `2.4`, Jetpack Compose + Material 3, MVVM (`ViewModel` + `StateFlow`), Navigation Compose
- **On-Device LLM Runtime**: Google AI Edge **LiteRT-LM** (`com.google.ai.edge.litertlm:litertlm-android:0.18.0`)
- **On-Device ASR Runtime**: **Sherpa-ONNX** (`com.k2fsa.sherpa.onnx:sherpa-onnx:2.0.3`) + Apache Commons Compress (`1.27.1`) for `.tar.bz2` archive extraction
- **Networking & LAN Cluster**: OkHttp `4.10.0` (SSE client + model downloads), custom Kotlin Coroutines HTTP/1.1 + SSE `ServerSocket`, Android `NsdManager` (mDNS)
- **Persistence**: Jetpack DataStore Preferences (`langchat_prefs`) & atomic local JSON storage (`langchat_chat_history.json`)
- **Audio**: Android `SpeechRecognizer`, `AudioRecord` (16 kHz PCM/WAV), and Android `TextToSpeech`
