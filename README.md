# MongoIA — Android app

Voice assistant with a 3D figure at the centre, speech transcription (STT), DeepSeek answers and reading the answer aloud with TTS.

## Structure

- `app/src/main/java/com/mongoia/app/MainActivity.java` — UI, STT, TTS, location, settings, chat log, streaming.
- `app/src/main/java/com/mongoia/app/DeepSeekClient.java` — HTTP calls to the DeepSeek API + session history + tool-call loop + vision call.
- `app/src/main/java/com/mongoia/app/PhoneTools.java` — phone-control tool catalog and search (`search_tool`).
- `app/src/main/java/com/mongoia/app/Markdown.java` — minimal Markdown renderer for the view + plain-text conversion for TTS.
- `app/src/main/java/com/mongoia/app/DeviceAccess.java` — detection of the device control options (accessibility, notification access, WRITE_SETTINGS).
- `app/src/main/java/com/mongoia/app/MongoAccessibilityService.java` — accessibility service (global actions, screen inspection, tapping, typing).
- `app/src/main/java/com/mongoia/app/MongoNotificationListener.java` — notification listener (read / clear notifications).
- `app/src/main/java/com/mongoia/app/GLRenderer.java` — JNI bridge to the native renderer.
- `app/src/main/cpp/renderer.c` — OpenGL ES 2.0 renderer (shader of the hexagon/waves/trail).
- `app/src/main/res/values/strings.xml` — UI strings in **English** (default).
- `app/src/main/res/values-ca/strings.xml`, `values-es/strings.xml` — Catalan and Spanish translations of the UI strings.
- `preview/` — offline preview scripts with moderngl (not part of the APK).

## Phone control (tool calls)

- The Chat Completions API has no *deferred loading*, so the app uses the `search_tool` pattern:
  - On every request, `tools` contains only `search_tool` + the tools already loaded in this session.
  - The model calls `search_tool(query)`, the client searches the catalog and returns the matching tools (name, signature, description).
  - The returned tools are marked as loaded and become part of the `tools` of the next request; then the model can call them.
- Tool-call loop in `DeepSeekClient`: up to **50 rounds** (`MAX_TOOL_ROUNDS`); the tool calls and results (`role: "tool"`) are added to the session history as the API requires (an `assistant` message with `tool_calls` immediately followed by the `tool` messages with the same `tool_call_id`).
- `thinking` is disabled in the requests to reduce latency (voice assistant); if the API returns `reasoning_content`, it is stored and sent back in the history.
- Catalog tools: `open_app`, `list_apps`, `open_url`, `dial_number`, `send_sms`, `navigate_to`, `set_timer`, `set_alarm`, `set_volume`, `set_brightness`, `toggle_flashlight`, `open_settings`, `media_control`, `open_camera`, `analyze_image`, `get_device_status`, `get_accessibility_status`, `accessibility_action`, `inspect_screen`, `tap_text`, `tap_xy`, `type_text`, `press_key`, `read_notifications`, `clear_notifications`, `show_image`, `list_sessions`, `read_session`, `search_sessions`.
- `analyze_image` understands images with DeepSeek's vision model (**`deepseek-flash`** accepts images; `deepseek-v4-pro` does not): it READS the image (http(s) URL, local path/`content://` URI, or the latest screenshot/photo via MediaStore), sends it as base64 to `POST /chat/completions` with `content` blocks `{type:"text"}` + `{type:"image_url", image_url:{url:"data:image/png;base64,...", detail}}` and returns the answer. Formats: JPEG, PNG, GIF, WebP (detected by magic bytes). Permission `READ_EXTERNAL_STORAGE` (≤32) / `READ_MEDIA_IMAGES` (33+) to read images from the phone (requested when the app starts).
- When an image is analysed, the chat shows a **thumbnail** (`ImageSpan`, bitmap scaled to 200×110 dp max.) through the `PhoneTools.ImagePreviewListener` registered by MainActivity in `onCreate`.
- Every tool declares a requirement (`REQ_A11Y` for the accessibility ones, `REQ_NOTIF` for the notification ones). If the option is not enabled, the tool is **not exposed** to the model (`toolsForRequest` filters it and `search_tool` does not load it): it returns a message saying what is disabled and how to enable it, and the LLM tells the user instead of calling it.
- Permissions: `MODIFY_AUDIO_SETTINGS` (volume) and `WRITE_SETTINGS` (brightness; requires special authorisation, the app opens the permissions screen if needed). `queries` with `MAIN/LAUNCHER` to be able to list/open apps on Android 11+.
- **Accessibility & notifications**:
  - `MongoAccessibilityService` (accessibility service, must be enabled in Settings > Accessibility > MongoIA) allows global actions (`back`, `home`, `recents`, `notifications`, `quick_settings`, `lock_screen`, `screenshot`, `power_dialog`, `split_screen`), inspecting the active window (`inspect_screen`), tapping by text (`tap_text`) or by coordinates (`tap_xy`), typing text (`type_text`) and pressing keys (`press_key`).
  - `MongoNotificationListener` (must be enabled in Settings > Notifications > Notification access > MongoIA) allows reading (`read_notifications`) and clearing (`clear_notifications`) the active notifications.
  - `DeviceAccess` detects whether each option is enabled. If a tool needs it and it is disabled, it returns a message to the LLM with the option name and the steps to enable it (and the LLM explains it to the user). `get_accessibility_status` returns the status of all options.

## Design decisions

### Interface
- Theme `Theme.Black.NoTitleBar` (not fullscreen, so the system status bar stays visible).
- Black background; the 3D drawing fills the whole screen.
- The text lines that cross the waveform band (the vertical middle of the GL surface) fade out and get their colour back when they move away: `applyTextFade()` measures every layout line against the surface centre and applies a `FadeSpan` (a `ForegroundColorSpan` whose alpha goes from 0 inside the band to 1 at 10 % of the surface height); it is refreshed on every log change, on scroll and on layout changes (keyboard).
- The conversation log fills **the whole screen** (`ScrollView` over the 3D drawing, with padding at the top for the settings button and at the bottom for the input bar). The chat **starts anchored at the bottom** (above the input bar) and grows upwards until it fills the screen; auto-scroll to the end only if the user is already there.
- **Question in grey (#888888)** and **answer in white with rendered Markdown** (bold, italics, code, headings, lists, quotes, links) — to visually tell who is speaking.
- The answer arrives as a **stream** (SSE): the text is shown as it is received; the TTS synthesizes sentence by sentence when each sentence is complete (see TTS).
- No status messages ("Listening...", "Transcribing...") are shown in the log: only question and answer.
- Styled text box: #1E1E1E background, rounded corners, #444444 border, white text, grey hint.
- Send icon (blue arrow #7FB3FF) inside the text box, on the right.
- Settings button (gear) in the top-right corner.

### Settings panel
- Dark #1E1E1E dialog with rounded corners and border; styled buttons (#2A2A2A, blue/grey text, no forced capitals). The default AlertDialog button panel background is set to #1E1E1E so no silver area shows under the buttons.
- Fields: DeepSeek API key (password) and language selector.
- The language selector drives **both** the voice recognition language and the **UI language** (`ca-ES` → Catalan, `es-ES` → Spanish, anything else → English). Strings live in `res/values/` (English, default), `values-es/` and `values-ca/`; the locale is applied in `MainActivity.attachBaseContext` and the activity is recreated when the language changes.
- Languages in the selector: Catalan, Spanish, English, French, Italian, Portuguese, German (shown as endonyms). Default: Catalan (`ca-ES`).

### Voice (STT)
- There is no record button: **holding** for 350 ms on the chat text list (or the 3D drawing) starts recording; releasing stops it and sends (the UP event is consumed so the long press does not trigger links). Moving the finger (scroll) cancels the recording and scrolls. A short tap does nothing.
- The transcription uses the system speech recognition service (`android.speech.SpeechRecognizer` → the device's `RecognitionService`, i.e. Google's voice services). Gboard is not involved: its microphone is a separate voice-typing UI.
- The `SpeechRecognizer` is created once and reused; only when the service reports a broken binder (`ERROR_CLIENT`, `ERROR_RECOGNIZER_BUSY`, `ERROR_SERVER_DISCONNECTED`) is it rebuilt for the next press.
- Recognition language configurable from settings (`EXTRA_LANGUAGE`).
- Partial results are never shown nor spoken.
- If an `onError` arrives after `onResults` (typical residual error of `stopListening`) or after the gesture was cancelled, it is ignored.
- Failures are shown in the chat with the error name (`network`, `no match`, `busy`, `language not supported`, `language unavailable`, …) and logged: `adb logcat -s MongoIA` prints, on every start, the language, `SpeechRecognizer.isRecognitionAvailable()` and the `voice_recognition_service` in use.
- **Android 11 (API 30)**: package visibility hides the recognition service unless the manifest declares `<queries><intent><action android:name="android.speech.RecognitionService"/></intent></queries>` (it does). Beyond that, recognition needs a default voice input service on the phone (Google) with microphone permission and a supported language — Catalan (`ca-ES`) is the app default.
- When `SpeechRecognizer.isRecognitionAvailable()` is false (no recognizer bound to the app), the hold gesture falls back to the system voice input dialog (`RecognizerIntent.ACTION_RECOGNIZE_SPEECH` + `onActivityResult`): the same voice service, opened by our gesture instead of the keyboard microphone. If no activity handles it, the "speech recognition is not available" message is shown.
- Leaving the app (permission dialog, home) cancels the recording instead of sending a half utterance.

### Images
- `analyze_image` calls the vision model (`DeepSeekClient.visionSync`) with the image as a `data:` URL; the thumbnail is added to the chat log when the image is loaded.
- `show_image` (url, path/content://, or `latest=screenshot|photo|any`, plus optional `caption`) only displays the image in the chat, no vision model involved. It goes through the same `PhoneTools.ImagePreviewListener`.
- The thumbnail is an `ImageSpan` + `ClickableSpan`; the bytes are kept in `cacheDir/shown` (last 30 pruned) and served by `SharedImageProvider` (`content://com.mongoia.app.images/<name>`, not exported, `grantUriPermissions`). Tapping it launches `ACTION_VIEW` with `FLAG_GRANT_READ_URI_PERMISSION`, so the phone's gallery/photo viewer opens the file; if nothing handles it the chat shows "No app can open this image." 

### TTS
- **Sentence by sentence while streaming**: the Markdown text is accumulated and, when a complete sentence exists (`.`, `!`, `?`, `…` or line break; without splitting list numbers like `1.`), it is converted to plain text and sent to the synthesizer with `QUEUE_ADD`.
- Sentences are played **one after another** (the TTS queue prevents overlapping). When the stream ends the last pending fragment is flushed.
- Sending a new question calls `tts.stop()` to stop the previous voice.
- Before synthesizing, Markdown is converted to plain text (`Markdown.toPlainText()`): `**`, `*`, `#`, lists, links (`[text](url)` → `text`), code, etc. are removed.
- Language: Catalan (ca-ES), with fallback to Spanish if the device does not support it.

### Context & prompt
- The conversation history lives in memory for the running app; every app start begins a **new session** (clean conversation).
- **Sessions on disk** (`Sessions.java`, `filesDir/sessions/<id>.json`, max. 100 kept): id = creation timestamp, `title` = the user's first message (cut to 60 chars), `created` = time of the first message, `updated` = time of the last one, plus the messages (tool traffic included). A session is written on the first turn, so an app start with no questions leaves no file.
- `list_sessions` (id, title, first/last date, turns), `search_sessions` (text in titles and messages, accents/case ignored, returns snippets) and `read_session` (transcript of the conversation lines, without tool traffic, capped at 12 000 chars). `read_session` also **resumes** that session: the pending switch is applied once the current turn has been saved, so the next message continues the old conversation. `id` can also be the day of its first message (`2027-01-01`).
- Every message sent to the LLM carries a context line:
  `[time: yyyy-MM-dd HH:mm | origin: audio (transcribed voice) / text typed in the box | location: lat, lon]`
- Location: last known GPS/network position, rounded to 3 decimals (low resolution). Permissions `ACCESS_FINE_LOCATION` and `ACCESS_COARSE_LOCATION`.
- System prompt (English): "You are a helpful assistant. ALWAYS answer in a single short sentence, in the language indicated below (the one chosen in the app Settings)." + tool/option/past-sessions instructions + a **LANGUAGE** block built per request from the `lang` preference (`ca-ES` → Catalan, `es-ES` → Spanish, `en-US` → English, `fr-FR`, `it-IT`, `pt-PT`, `de-DE`): "the user's language (Settings) is X (code). Write your answer to the user ALWAYS in X, even if the question, the tool results or the tool arguments are in another language." So the model no longer has to guess the language from the question.

### 3D renderer (OpenGL ES 2.0)
A stack of **horizontal waveform lines** (5), drawn analytically with SDFs in a fragment shader and post-processed with GL filters. Everything lives in `app/src/main/cpp/renderer.c` (JNI bridge in `GLRenderer`), one full-screen quad and three programs:
- `FS_WAVE` — 5 stacked lines around the middle band (`cy = mid * 0.062`), each one a sum of three sines (`k = 2.4 + 0.45*i`) modulated by a `cos²` envelope so the waves fade out at both sides. Anti-aliased core (`smoothstep`, half-thickness 0.0013 + 0.0012 * level, ~2 px) plus two exponential glows; the centre line is whiter and brighter, the outer ones bluer. A faint blue haze fills the band.
- `FS_BLUR` — separable gaussian (9 taps), run at 1/4 resolution in two ping-pong rounds → bloom.
- `FS_COMP` — scene + bloom, chromatic aberration towards the edges, vignette, film grain and a soft tone map.
- **Real spectrum, fixed in x (no scrolling)**: 128 frequency bands stored in a `NSIG = 128` buffer and uploaded every frame as a 32×1 `GL_LUMINANCE` texture with linear filtering; the shader samples it at `p.x + 0.5`, so every x position is always the same band. `AudioScope` (`android.media.audiofx.Visualizer` on the output mix, 8-bit waveform capture) computes its **own radix-2 FFT** (1024 samples, Hann window; the byte FFT of `getFft()` saturates) and folds it into 128 **linear** bands 100 Hz–11 kHz (RMS per band, `log1p` dB curve with a slow automatic gain control), then calls `GLRenderer.setSpectrum(float[])`. Watch out: the Visualizer reports the sampling rate in **milliHertz** (`44100000` = 44.1 kHz), so `nyq = rate / 2000f`. The microphone only gives a level (`onRmsChanged` → `setRecording`), so a synthetic spectrum with fixed band positions is built from it (`0.55 + 0.45 · sin(x·9 + 3.1 t) · sin(x·4.3 − 2.3 t)`). Heights use fast attack / slow release (`spec *= 0.88` per frame).
- Each line sits at `cy = mid * 0.030` and fans out with the signal (`cy * (1 + s * 2.6 * env)`) plus a large common displacement `s * (0.24 + 0.30 * w) * env`, where `s` is the **real audio envelope** (it scrolls right to left as new samples arrive, each line a bit behind the previous one); a smooth idle dance (three harmonics with a different speed and phase per line, amplitude ~0.02) runs along the **whole line** (envelope `1 - smoothstep(0.88, 1.0, |x|)`, only fading at the very screen edges), while the audio waveform stays confined to the middle half. The level also drives the thickness and the glow, and the palette shifts to violet while the assistant speaks.
- **View resize**: the shader works in units of half the view width (`p.y = (vUv.y - 0.5) * 2 · (uRes.y / uRes.x)`, `uPx = 2 / sceneW`), so opening the keyboard only recentres the drawing: the lines keep the same size and thickness instead of being squashed.
- **Thinking state**: `GLRenderer.setThinking(true)` is set when a question is sent and cleared on the result/error; `uThink` fades in/out (`smoothThink`) and mixes the palette to a slow hue rotation (`0.62 + 0.38 * cos(2π · (t·0.13 + w·0.22 + j·0.05 + phase))`), so the lines drift through other colours while the model is working and come back to white/blue when it answers. While thinking the lines also get restless: two fast sines (`sin(x·37 + 23t + 3.1j) + sin(x·61 − 17t + 1.7j)`) add a ~13 px jitter that fades out with `uThink`.
- When uploading, the signal is smoothed with a 7-tap moving average and kept as a plain `0..1` amplitude (no centring: measuring the range made a hole in the middle when the sound started). The shader draws **9 lines**: the 5 original ones move up with the signal and 4 mirrored copies (the centre line is not duplicated) do exactly the negative, so the waveform opens symmetrically above and below the centre line inside the middle third. Amplitude `0.10 + 0.13 * w`, the stack fans out with `s * 1.15 * env`; the vertical band is ±0.80.
- On a new EGL context (`initGL` again after the surface is recreated) the FBO/texture handles are reset so `makeTargets` rebuilds them; otherwise a stale target renders black.
- Targets are recreated on `nativeResize` (scene = view size, bloom = view/4); opaque black clear (transparent mode with `setZOrderOnTop` caused crashes on some devices).

### Home app
- `MainActivity` declares `MAIN` + `CATEGORY_HOME` + `CATEGORY_DEFAULT` (in addition to `MAIN`/`LAUNCHER`), so it can be chosen as the default Home app: Settings > Apps > Default apps > Home app, or the chooser that appears when pressing Home while no default launcher is set. On a computer: `adb shell cmd package set-home-activity com.mongoia.app`.
- `launchMode="singleTask"`: coming back to the Home app resumes the same instance, so the conversation is kept. Apps opened from the tools are started with `FLAG_ACTIVITY_NEW_TASK`, i.e. in their own task.
- Back does nothing while MongoIA is the default Home app (`onBackPressed()` checks the resolved `MAIN`/`HOME` activity, which needs the `HOME` entry in `<queries>`).

### New conversation
- The **Back gesture starts a new session**: the current session is closed (already saved), the chat log is cleared and the next message opens a new session. When MongoIA is not the Home app, Back also leaves the app (as before).
- The assistant's own `accessibility_action(back)` is not taken for that gesture: `MongoAccessibilityService.noteSelfBack()` marks it and `onBackPressed()` ignores it for one second.
- Accessibility detection (`DeviceAccess.isAccessibilityEnabled`): the `AccessibilityManager` service list comes back empty while a UiAutomation (uiautomator/adb) is connected and right after the service is re-enabled, so the secure setting (`enabled_accessibility_services` + `accessibility_enabled`) is checked first; the service list and `MongoAccessibilityService.isRunning()` are the fallbacks. When the option is enabled but the service is not connected yet, the tools wait up to 1.5 s and, if it is still down, answer "enabled but not connected" instead of "disabled".
- Reinstalling the APK (`adb install -r`) or force-stopping the app leaves the accessibility service in the system's *crashed* state: it has to be switched off and on again in Settings > Accessibility.

### Other
- `usesCleartextTraffic="false"`.
- Permissions: INTERNET, RECORD_AUDIO, ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION, MODIFY_AUDIO_SETTINGS, WRITE_SETTINGS, READ_EXTERNAL_STORAGE (≤32), READ_MEDIA_IMAGES.
