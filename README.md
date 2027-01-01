# MongoIA — Android app

Voice assistant with a 3D figure at the centre, speech transcription (STT), DeepSeek answers and reading the answer aloud with TTS.

## Versioning (task before every build)

`versionName` (`appVersionName` in `app/build.gradle`) is `X.Y.Z` (Major.Minor.Patch) and is bumped **on every real code change, before compiling**:

| Change | Bump |
|---|---|
| patch (bug fix, tweak, small adjustment) | `Z+1` (`1.0.0` → `1.0.1`) |
| minor (new feature or noticeable change) | `Y+1`, `Z=0` (`1.0.1` → `1.1.0`) |
| major (big change, new subsystem) | `X+1`, `Y=0`, `Z=0` (`1.1.0` → `2.0.0`) |

`versionCode` is derived from `versionName` in `app/build.gradle` (`major * 10000 + minor * 100 + patch`, e.g. `2.2.2` → `20202`), so only `appVersionName` is edited.

That number is the app's version (`PackageManager` / `BuildConfig.VERSION_NAME`) and the one the label at the bottom of the start screen shows: `MongoIA Android Assistant vX.Y.Z`.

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
- `app/src/main/res/values-ca/`, `values-es/`, `values-fr/`, `values-it/`, `values-pt/`, `values-de/` — translations of the UI strings (the same 76 keys in every locale).
- `preview/` — offline preview scripts with moderngl (not part of the APK).

## Phone control (tool calls)

- The Chat Completions API has no *deferred loading*, so the app uses the `search_tool` pattern:
  - On every request, `tools` contains only `search_tool` + the tools already loaded in this session.
  - The model calls `search_tool(query)`, the client searches the catalog and returns the matching tools (name, signature, description).
  - The returned tools are marked as loaded and become part of the `tools` of the next request; then the model can call them.
- Tool-call loop in `DeepSeekClient`: up to the rounds set in Settings > *Max tool calls* (preference `max_tool_rounds`, **50** by default via `DeepSeekClient.DEFAULT_MAX_TOOL_ROUNDS`); the tool calls and results (`role: "tool"`) are added to the session history as the API requires (an `assistant` message with `tool_calls` immediately followed by the `tool` messages with the same `tool_call_id`).
- `thinking` is disabled in the requests to reduce latency (voice assistant); if the API returns `reasoning_content`, it is stored and sent back in the history.
- Every tool call shows a line in the chat log in white and very small (`RelativeSizeSpan(0.55)`), one line per call, through `DeepSeekClient.Callback.onToolCall` (logcat gets only the shape: `tool <name> args=<n> chars -> <m> chars`, never the arguments or the result — they carry the user's screen, notifications and searches). The text is **not** the raw call: `ToolChat.describe()` turns it into a plain sentence for non-technical users, localized in the three `strings.xml` (`tc_*`): `open_app("Calculadora")` → «Obrir Calculadora», `set_volume(50)` → «Canviar el volum al 50%», `accessibility_action("back")` → «Tornar enrere»… `search_tool` returns `null` and is **not** shown (it is an internal lookup, not an action); an unknown tool falls back to «Fer una acció al telèfon». `open_app` resolves the package to the app's launcher name and texts are cut at 40 chars.
- Catalog tools: `open_app`, `list_apps`, `find_app`, `open_url`, `dial_number`, `send_sms`, `navigate_to`, `set_timer`, `set_alarm`, `set_volume`, `set_brightness`, `toggle_flashlight`, `open_settings`, `media_control`, `open_camera`, `analyze_image`, `get_device_status`, `get_accessibility_status`, `accessibility_action`, `inspect_screen`, `tap_text`, `tap_xy`, `type_text`, `press_key`, `read_notifications`, `clear_notifications`, `show_image`, `list_sessions`, `read_session`, `search_sessions`, `delete_session`, `web_search`, `web_fetch`, `app_background`.
- **Writing into views that ignore `ACTION_SET_TEXT`** (terminals): `type_text` checks the field's text after `ACTION_SET_TEXT` (`textLanded(node, expected, before)`: empty → not landed; equal to the expected text, or changed from what the field had before → landed, which covers fields with input filters and masked passwords; **and the field must be visible to the user** (`isVisibleToUser()`) or the screen digest must have changed — Termux's hidden toolbar `EditText` accepts `ACTION_SET_TEXT` and keeps the text while nothing reaches the terminal, so a `visible=false screenChanged=false` result is treated as not landed); when the node took the action and stayed empty (Termux's `terminal_toolbar_text_input` does exactly that), the text is typed **key by key on the soft keyboard** (`typeViaKeyboard`: letters, digits/symbols via the `?123` page, uppercase via `shift`, `space`). The result is verified again: `refreshNode()` + `textLanded()` or a change of the whole screen digest (`screenFingerprint()`: bounded BFS over 400 nodes, `length:hashCode`), because terminals show the typed text in another view. Typing and Enter are reported separately (`Typed with the keyboard: … and Enter sent` / `… — but Enter could not be sent` / `Sent the keys of the keyboard for: … (the text could not be confirmed on the screen)`). A line `type_text target <pkg> <class> id=… editable=… offersSetText=… ok=… landed=…` is written to logcat on every call.
- **Enter / Search key** (`press_key`): there is no public accessibility API to inject key events, so the order is: 1) **the real Enter/Search key of the soft keyboard**, which lives in its own window (`TYPE_INPUT_METHOD`): looked up by its label ("Enter", "Intro", "Send", "Done", "Next", "Search"… in 7 languages), then by the right-most node of the keyboard's bottom-right corner, and if the keyboard exposes no key nodes at all, by tapping where that key sits (90 % width / 90 % height of a full-width keyboard); 2) the IME action of a text field (`ACTION_IME_ENTER`, API 30+), **only when the field advertises it** in `getActionList()` — performing it blindly returns true and does nothing in fields without an editor action. Custom views such as terminal emulators have no editable node and no IME action, so the keyboard key is what makes them work. `type_text` with a trailing newline (`\n`) writes the text and then sends Enter through the same path; `type_text` with only a newline just presses Enter. `press_key(key: delete)` removes the last character of the focused editable field with `ACTION_SET_TEXT` and, when there is no editable field with text (terminals), presses the keyboard's **delete/backspace key** (`DELETE_KEY_LABELS`: `del`, `delete`, `backspace`, `esborrar`, `borrar`, `supprimer`, `cancella`, `löschen`, `entf`, `apagar`, `⌫`…); the keyboard key lookup is the same as for Enter. `type_text`/`press_key` also accept a focused node that advertises `ACTION_SET_TEXT` even when it does not report `isEditable()` (terminals, WebViews). The keyboard key is looked for up to 3 times (250 ms apart) because the keyboard may still be animating in right after `open_app`. Error messages and `get_accessibility_status` report whether the accessibility service is connected and whether the keyboard is open.
- **`inspect_screen` on terminals / WebViews**: those views expose their whole content as one `contentDescription`; the node text is no longer cut at 80 chars (up to 1200 chars, keeping the end — what just happened — with line breaks as `⏎`), and nodes that advertise `ACTION_SET_TEXT` are marked `[text field]`.
- **Approximate app names** (`find_app`): the user may say an app wrong and the voice transcription may misspell it (`"termoux"` instead of `Termux`). `find_app(name)` scores every installed launcher app against the name (exact → 100, prefix → 90, contains → 78/74, then Damerau-Levenshtein similarity up to 84) on the label, the package tail and each word of the label, and returns the closest ones with their percentage so the model can call `open_app` with the exact name. `open_app` itself falls back to the same matcher: when the match is strong (≥ 80 %) and clearly ahead of the next one (≥ 10 points) it opens it and says so in the result; otherwise it answers `No app named '…'` with the closest candidates.
- `analyze_image` understands images with DeepSeek's vision model (**`deepseek-flash`** accepts images; `deepseek-v4-pro` does not): it READS the image (http(s) URL, local path/`content://` URI, or the latest screenshot/photo via MediaStore), sends it as base64 to `POST /chat/completions` with `content` blocks `{type:"text"}` + `{type:"image_url", image_url:{url:"data:image/png;base64,...", detail}}` and returns the answer. Formats: JPEG, PNG, GIF, WebP (detected by magic bytes). Permission `READ_EXTERNAL_STORAGE` (≤32) / `READ_MEDIA_IMAGES` (33+) to read images from the phone (requested only when `analyze_image`/`show_image` need a local image, never at app start).
- When an image is analysed, the chat shows a **thumbnail** (`ImageSpan`, bitmap scaled to 200×110 dp max.) through the `PhoneTools.ImagePreviewListener` registered by MainActivity in `onCreate`.
- Every tool declares a requirement (`REQ_A11Y` for the accessibility ones, `REQ_NOTIF` for the notification ones). If the option is not enabled, the tool is **not exposed** to the model (`toolsForRequest` filters it and `search_tool` does not load it): it returns a message saying what is disabled and how to enable it, and the LLM tells the user instead of calling it.
- **Protected apps** (`ProtectedApps`): every app is protected by default — **except MongoIA itself, which is never protected** (hard-coded in `isProtected()`: the assistant can always read its own screen and notifications); the user unprotects the ones the assistant may read in Settings > Protected apps (one toggle per app + `Protect all`). Protection filters the data the model receives: notifications (`read_notifications`/`clear_notifications` skip protected packages) and accessibility (`inspect_screen`, `tap_text`, `tap_xy`, `type_text`, `press_key` and `accessibility_action(screenshot)` refuse to work when the foreground app is protected, using `MongoAccessibilityService.foregroundPackage()`). Protected apps can still be **launched**: `open_app` reports "PROTECTED: you can only launch it" vs "controllable", and `list_apps` marks them `[protected]`. Changing any toggle starts a new session.
- Permissions: `MODIFY_AUDIO_SETTINGS` (volume) and `WRITE_SETTINGS` (brightness; requires special authorisation, the app opens the permissions screen if needed). `queries` with `MAIN/LAUNCHER` to be able to list/open apps on Android 11+.
- **Accessibility & notifications**:
  - `MongoAccessibilityService` (accessibility service, must be enabled in Settings > Accessibility > MongoIA) allows global actions (`back`, `home`, `recents`, `notifications`, `quick_settings`, `lock_screen`, `screenshot`, `power_dialog`, `split_screen`), inspecting the active window (`inspect_screen`), tapping by text (`tap_text`) or by coordinates (`tap_xy`), typing text (`type_text`) and pressing keys (`press_key`).
  - `MongoNotificationListener` (must be enabled in Settings > Notifications > Notification access > MongoIA) allows reading (`read_notifications`) and clearing (`clear_notifications`) the active notifications.
  - `DeviceAccess` detects whether each option is enabled. If a tool needs it and it is disabled, it returns a message to the LLM with the option name and the steps to enable it (and the LLM explains it to the user). `get_accessibility_status` returns the status of all options.

## Design decisions

### Interface
- Theme `Theme.Black.NoTitleBar` (not fullscreen, so the system status bar stays visible).
- Black background; the 3D drawing fills the whole screen.
- The conversation log fills **the whole screen** (`ScrollView` over the 3D drawing, with padding at the top for the settings button and at the bottom for the input bar). The chat **starts anchored at the bottom** (above the input bar) and grows upwards until it fills the screen; auto-scroll to the end only if the user is already there.
- **Question in yellow (#FFD54F)** and **answer in white with rendered Markdown** (bold, italics, code, headings, lists, quotes, links) — to visually tell who is speaking.
- The answer arrives as a **stream** (SSE): the text is shown as it is received; the TTS synthesizes sentence by sentence when each sentence is complete (see TTS).
- No status messages ("Listening...", "Transcribing...") are shown in the log: only question and answer.
- Styled text box: #1E1E1E background, rounded corners, #444444 border, white text, grey hint.
- Send icon (blue arrow #7FB3FF) inside the text box, on the right.
- Settings button (gear, vector `ic_gear`) in the top-right corner, **hidden by default**: a swipe down in the top half of the window (above the waveform) shows it and a swipe up hides it again.
- A swipe up in the bottom half shows the chat (log + input bar) and a swipe down hides both (and the keyboard); the app starts with everything hidden, only the waveform on screen.
- Everything in the chat log that crosses the waveform band becomes transparent (alpha 0) and recovers its full opacity when it moves away: the text and questions (`FadeSpan` `ForegroundColorSpan` whose alpha follows the curve `smoothstep((d - band*0.25) / (band*0.75))`, 0 at the centre and **1.0** once `d >= band = 22 %` of the height — the drop shadow's alpha follows the same factor) and the images (`FadeImageSpan`, an `ImageSpan` that sets the drawable alpha from the line it sits on, so the thumbnails fade like the text).
- The scroll indicator is drawn by the GL renderer (under the waveform lines) and hidden together with the chat.

### Settings panel
- **Full screen view** (not a dialog): black background, header with a `‹ Back` button and the title, then the fields and the actions. It is added as an overlay on top of the root layout; Back closes it.
- Fields: DeepSeek API key (password) and language selector.
- Action buttons: **Protected apps** (opens its own full screen view), Save and Cancel. Saving stores the key/language (and recreates the activity when the language changes).
- **Protected apps** view: a `Protect all` toggle on top, then the installed apps loaded in a **background thread** (never blocks the UI), one row each: `[toggle] [icon] [name]`. The toggle widget is `ToggleSwitch`, drawn by hand — the platform `android.widget.Switch` does not render with `Theme.Black.NoTitleBar`. Changing any toggle (or `Protect all`) also starts a new session, so the model cannot lean on what was said before about an app.
- The language selector drives **both** the voice recognition language and the **UI language** (`ca-ES` → Catalan, `es-ES` → Spanish, `fr-FR`, `it-IT`, `pt-PT`, `de-DE`; anything else → English). Strings live in `res/values/` (English, default) plus the six `values-xx/` folders; the locale is applied in `MainActivity.attachBaseContext` and the activity is recreated when the language changes.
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
- **Where an image may come from**: an http(s) URL, a `content://` URI (MediaStore, file providers), MongoIA's own storage (`cacheDir`/`filesDir`: the assistant screenshot and the images shown in the chat) or shared storage (photos and screenshots). Any other local path — other apps' private data, system paths, `..` traversal — is refused before anything is read (`PhoneTools.isAllowedImagePath`: canonical path checked against those roots); `file://` URLs are resolved to their path and checked the same way.
- `analyze_image` calls the vision model (`DeepSeekClient.visionSync`) with the image as a `data:` URL; the thumbnail is added to the chat log when the image is loaded.
- `show_image` (url, path/content://, or `latest=screenshot|photo|any`, plus optional `caption`) only displays the image in the chat, no vision model involved. It goes through the same `PhoneTools.ImagePreviewListener`.
- The thumbnail is an `ImageSpan` + `ClickableSpan`, **centred on its own line** (`AlignmentSpan.ALIGN_CENTER` over the line); the bytes are kept in `cacheDir/shown` (last 30 pruned) and served by `SharedImageProvider` (`content://com.mongoia.app.images/<name>`, not exported, `grantUriPermissions`). Tapping it launches `ACTION_VIEW` with `FLAG_GRANT_READ_URI_PERMISSION`, so the phone's gallery/photo viewer opens the file; if nothing handles it the chat shows "No app can open this image." 

### TTS
- **Sentence by sentence while streaming**: the Markdown text is accumulated and, when a complete sentence exists (`.`, `!`, `?`, `…` or line break; without splitting list numbers like `1.`), it is converted to plain text and sent to the synthesizer with `QUEUE_ADD`.
- Sentences are played **one after another** (the TTS queue prevents overlapping). When the stream ends the last pending fragment is flushed.
- Sending a new question calls `tts.stop()` to stop the previous voice.
- Before synthesizing, Markdown is converted to plain text (`Markdown.toPlainText()`): `**`, `*`, `#`, bullet and numbered list markers (`- `, `1. `, `2) `), quotes, links (`[text](url)` → `text`), code and inline markers are removed, so the voice never reads symbols or list numbers.
- Language: Catalan (ca-ES), with fallback to Spanish if the device does not support it.

### Context & prompt
- The conversation history lives in memory for the running app; every app start begins a **new session** (clean conversation).
- **Sessions on disk** (`Sessions.java`, `filesDir/sessions/<id>.json`, max. 100 kept): id = creation timestamp, `title` = the user's first message (cut to 60 chars), `created` = time of the first message, `updated` = time of the last one, plus the messages (tool traffic included). A session is written on the first turn, so an app start with no questions leaves no file.
- `list_sessions` (id, title, first/last date, turns), `search_sessions` (text in titles and messages, accents/case ignored, returns snippets), `delete_session` (deletes the file; if it is the active one the chat on screen is cleared — `MainActivity.selfClearLog()`, without cancelling the answer in flight — the session is flagged `deleted` so the `commit()` of the running request does not write the file back, and the next message starts a new conversation) and `read_session` (transcript of the conversation lines, without tool traffic, capped at 12 000 chars). `read_session` also **resumes** that session: the pending switch is applied once the current turn has been saved, so the next message continues the old conversation. `id` can also be the day of its first message (`2027-01-01`).
- Every message sent to the LLM carries a context line:
  `[time: yyyy-MM-dd HH:mm | origin: audio (transcribed voice) / text typed in the box | location: lat, lon]`
- Location: last known GPS/network position, rounded to 3 decimals (low resolution). Permissions `ACCESS_FINE_LOCATION` and `ACCESS_COARSE_LOCATION`.
- System prompt (English): "You are a helpful assistant. Always answer in the language indicated below (the one chosen in the app Settings) and keep it short: a sentence or two, or a few short lines when that is clearer. Do not extend yourself." — plus the origin rule: in **voice** mode the answer is read aloud *"so write plain speech (no lists, no symbols, no Markdown)"*, in **text** mode *"you may use Markdown (short lists, bold, code, links) as long as it stays brief"*. Then the tool/option/past-sessions instructions + a **LANGUAGE** block built per request from the `lang` preference (`ca-ES` → Catalan, `es-ES` → Spanish, `en-US` → English, `fr-FR`, `it-IT`, `pt-PT`, `de-DE`): "the user's language (Settings) is X (code). Write your answer to the user ALWAYS in X, even if the question, the tool results or the tool arguments are in another language." So the model no longer has to guess the language from the question.

### 3D renderer (OpenGL ES 2.0)
A stack of **horizontal spectrum lines** with GL post-processing. Everything lives in `app/src/main/cpp/renderer.c` (JNI bridge in `GLRenderer`): one full-screen quad and three programs.
- `FS_WAVE` — draws **9 lines**: 5 originals plus 4 mirrored copies (the centre line is not duplicated) doing the exact negative, so the shape is symmetric above and below the centre line (`cy = mid * 0.065`). The lines are thin (`smoothstep` core, half-thickness 0.0028 + 0.0026 * level) with two exponential glows; the centre line is whiter, the outer ones bluer, and a faint blue haze fills the band. The **chat scroll indicator** is drawn here first (right edge, `uScroll`/`uSpan`) so the lines pass over it.
- `FS_BLUR` — separable gaussian (9 taps) at 1/4 resolution, two ping-pong rounds → bloom.
- `FS_COMP` — scene + bloom, chromatic aberration towards the edges, vignette, film grain and a soft tone map.
- **Real spectrum, fixed in x (no scrolling)**: 40 bands in a `NBANDS = 40` buffer uploaded as a 40×1 `GL_LUMINANCE` texture and sampled at `p.x * 0.5 + 0.5` with a 5-tap average across x (0.30 / 0.20 / 0.20 / 0.15 / 0.15), so every x is always the same band and the profile is smooth. `AudioScope` (`android.media.audiofx.Visualizer` on the output mix, 8-bit waveform capture) computes its **own radix-2 FFT** (1024 samples, Hann window — the byte FFT of `getFft()` saturates) and folds it into 40 bands with a **voice-centred layout**: the middle of the strip is the frequency where a voice carries most energy (`fCentre ≈ 450 Hz`), the edges are the extremes (90 Hz left, 11 kHz right), logarithmic with exponent 1.5 so the bands are denser near the centre. RMS per band, `log1p` dB curve with a slow automatic gain control, fast attack / slow release (`spec *= 0.88` per frame). The microphone only gives a level (`onRmsChanged` → `setRecording`), so a synthetic spectrum with the same centred shape is built from it. Watch out: the Visualizer reports the sampling rate in **milliHertz** (`44100000` = 44.1 kHz), so `nyq = rate / 2000f`.
- Displacement: `s * (0.150 + 0.195 * w)` and fan-out `cy * (1 + s * 0.85)`, with `env = 1.0` (no segments: the spectrum runs from tip to tip). The level also drives thickness and glow.
- **Idle dance**: three smooth harmonics per line (0.0238 / 0.0130 / 0.0065) along the whole line with no fade at the tips.
- **Listening**: `GLRenderer.setListening(true)` (set when recording starts) tints the lines cyan-white and makes the band breathe (`1 + 0.85 * 0.5 + 0.5 sin(5t)`), so it is obvious the microphone is open.
- **Thinking**: `GLRenderer.setThinking(true)` (set when a question is sent, cleared on result/error) mixes the palette towards pure white and adds long rolling waves (`(sin(x·3.4 + 2.1t) + 0.55 sin(x·6.1 − 2.8t)) * 0.5 * 0.12`), with a slow pulse (`0.55 + 1.35·(0.5+0.5 sin(t·1.15 + 0.7j))²`) so some waves are much taller than the rest.
- **View resize**: the shader works in units of half the view width (`p.y = (vUv.y - 0.5) * 2 * (uRes.y / uRes.x)`, `uPx = 2 / sceneW`), so opening the keyboard only recentres the drawing; the lines keep their size and thickness.
- On a new EGL context (`initGL` runs again after the surface is recreated) the FBO/texture handles are reset so `makeTargets` rebuilds them; otherwise a stale target renders black.
- Targets are recreated on `nativeResize` (scene = view size, bloom = view/4); opaque black clear (transparent mode with `setZOrderOnTop` caused crashes on some devices).

### Web tools
- `web_search(query, count?, need_content?)` → `POST https://api.deepseek.com/v1/tools/search` (`type:"text"`, `count` 1-10, `need_content`, optional `ori_question`); the answer is formatted with title, URL, site, date and `summary` (or `snippet`), plus the page `content` when asked.
- `web_fetch(url)` → `POST https://api.deepseek.com/v1/tools/fetch`; returns `# title` + the page as Markdown (capped at 12 000 chars).
- Both are in `DeepSeekClient` (`webSearch`/`webFetch`) with the same bearer auth as the chat.

### latest_reminder
- Before every `user` message a message with role `latest_reminder` is sent with `date,weekday,location,platform,language` (e.g. `2027-01-01,Divendres,41.413 2.149,App,català`), the format DeepSeek Chat uses (see the guide): the weekday is **capitalised** (the API rejects `divendres`) and the language is the native name from the Settings code (`català`, `español`, `English`, `français`, `italiano`, `português`, `Deutsch`); the location is the GPS string with the comma replaced by a space.
- The reminder is stored in the session history, but **only the newest one travels**: `DeepSeekClient.historyWindow()` drops the old `latest_reminder` entries (their date and place are no longer true) and, once the history exceeds `HISTORY_MAX_CHARS = 24000` characters, drops the oldest turns, always resuming at a `user` message so an `assistant` with `tool_calls` never travels without its `tool` results. The session file on disk keeps the full history (only the request is trimmed). The user message keeps `[time: HH:mm | origin: …] [mode: …]` for the hour and the voice/text mode, which the reminder cannot carry.

### Background
- `app_background(close?)`: `false` sends MongoIA itself to the background (`moveTaskToBack(true)`), `true` closes it (`finishAndRemoveTask()`), through `MainActivity.selfTaskAction` (weak reference to the running activity). The conversation is kept.
- Nothing else runs in the background: the assistant lives in the app process.

### Assistant role
- `MainActivity` declares `android.intent.action.ASSIST` + `CATEGORY_DEFAULT` (and the ASSIST `<queries>` entry), so it can be chosen in Settings > Apps > Default apps > Digital assistant app; the Settings screen also has a button that calls `RoleManager.createRequestRoleIntent(ROLE_ASSISTANT)` (Android 10+).
- **Voice interaction service** (`MongoVoiceInteractionService`, metadata `@xml/voice_interaction_service` + `MongoVoiceInteractionSessionService` / `MongoVoiceInteractionSession`): what the system binds while MongoIA is the assistant. On invocation the session collects the assist data the system hands over (`AssistStructure`/`AssistContent`, and the screenshot on Android 10+) and opens `MainActivity` with `ACTION_ASSIST` through `startAssistantActivity()`. The session has no UI of its own and calls `finish()` right after.
- `@xml/voice_interaction_service` must declare `android:recognitionService` (`MongoRecognitionService`, a stub `RecognitionService`): without it the system rejects the assistant as "unqualified" and, on Android 11 and older, **crashes the system process** (`VoiceInteractionManagerService` → `ComponentName` with a null class) when the assistant is switched. MongoIA keeps doing its own STT with the device's `SpeechRecognizer`.
- `ACTION_ASSIST` in `MainActivity` (`handleAssistIntent`, from `onCreate` and `onNewIntent`): shows the chat panel, stores the assist data (`AssistContext`) and starts listening. `showWhenLocked` + `turnScreenOn` let it appear over the lock screen.
- `AssistContext` turns the structure into one line — app, URL/data, the visible texts (no password fields, no duplicates) and the path of the screenshot — which `DeepSeekClient` appends to the user message as `[screen context: …]` (consumed once) and the system prompt explains; the screenshot path can be passed to `analyze_image`.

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
- **API key**: entered in Settings and stored encrypted by `SecretStore` (`api_key_enc` in the `mongoia` preferences): AES-256-GCM with a non-exportable key generated in the Android Keystore (alias `mongoia_api_key`); the old plain-text `api_key` preference is migrated on first read, and the value is never built into the APK (there is no `DEEPSEEK_API_KEY` build-time field any more).
- `allowBackup="false"` plus `@xml/data_extraction_rules`: the API key (`shared_prefs/mongoia.xml`) and the chat history (`files/sessions`) are excluded from cloud backup and from device-to-device transfer.
- Permissions: INTERNET, RECORD_AUDIO, ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION, MODIFY_AUDIO_SETTINGS, WRITE_SETTINGS, READ_EXTERNAL_STORAGE (≤32), READ_MEDIA_IMAGES.

## Privacy of the logs

- `adb logcat -s MongoIA` prints **structure, never content**: tool names with the length of the arguments and of the result
  (`tool inspect_screen args=0 chars -> 812 chars`; the *diagnostic* lines — `draw frame`, `onSurfaceCreated done`, `type_text target …`, `keyboard 'enter' key tapped by position` — only appear when the app is started with `adb shell setprop log.tag.MongoIA DEBUG`, see `Diag`), the size of every sentence sent to the TTS (`TTS: 74 chars`), the package,
  class and id of the field `type_text` writes into (`type_text target com.termux android.widget.EditText
  id=com.termux:id/terminal_toolbar_text_input editable=true offersSetText=true visible=false screenChanged=false ok=true landed=false`),
  the number of tool rounds, and status/error lines (accessibility connected, STT errors, protected apps toggles).
- The API key is never logged.
