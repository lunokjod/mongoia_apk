# Informe d'anàlisi — MongoIA APK

**Data:** 2027-01-01
**Abast:** anàlisi completa del codi (`app/src/main/java`, `app/src/main/cpp/renderer.c`, manifest, recursos, Gradle i README). ~7.600 línies llegides.
**Verificacions fetes:**

- ✅ **Build net** amb Gradle 8.11.1 + JDK 21 (`assembleDebug --offline`), `appVersionName = 2.4.27` → `versionCode` 20427.
- ✅ Totes les cadenes `R.string.*` (74) existeixen als 7 idiomes (`values`, `values-ca`, `-es`, `-fr`, `-it`, `-pt`, `-de`).
- ✅ Els format specifiers (`%1$s`, `%1$d`) són coherents entre l'idioma per defecte i totes les traduccions (cap risc de crash de format).
- ✅ No queden referències a la classe esborrada `VoiceRecorder.java`.
- ✅ Recursos XML (accessibilitat, voice interaction, data-extraction-rules) ben formats i coherents amb el manifest.

---

## Resum executiu

| Severitat | Nombre | Situació |
|---|---|---|
| 🔴 Funcionals importants | 3 | 1) assistent mut des del pany de bloqueig · 2) `press_key("back")` esborra la conversa · 3) TTS fixat a català |
| 🟠 Mitjans / robustesa | 9 | emojis, http cleartext, SSRF, dades obsoletes, curses, Keystore a la UI, etc. |
| 🟡 Menors / qualitat | 13 | micro-bugs, documentació desfasada, detalls d'UX i rendiment |

---

## 🔴 Bugs funcionals importants

### 1. L'assistent no es pot invocar des de la pantalla de bloqueig

**Fitxer:** [`app/src/main/java/com/mongoia/app/MongoVoiceInteractionService.java#L31`](app/src/main/java/com/mongoia/app/MongoVoiceInteractionService.java#L31)

```java
@Override
public void onLaunchVoiceAssistFromKeyguard() {
    android.util.Log.i("MongoIA", "assistant launched from keyguard");
}
```

El manifest declara `supportsLaunchVoiceAssistFromKeyguard="true"` ([`AndroidManifest.xml`](app/src/main/AndroidManifest.xml)) i el README diu que l'assistent es pot llançar des de la pantalla de bloqueig, però la implementació només escriu un log. El codi font d'AOSP (`android14-release`, `VoiceInteractionService`) diu explícitament:

> *"A valid implementation must start a new activity that should use `FLAG_SHOW_WHEN_LOCKED` to display on top of the lock screen."*

**Conseqüència:** prémer el micròfon a la pantalla de bloqueig no fa res.
**Correcció proposada:** llançar `MainActivity` amb `ACTION_ASSIST` + `FLAG_ACTIVITY_NEW_TASK` dins del callback (l'activitat ja té `showWhenLocked` i `turnScreenOn`).

### 2. `press_key("back")` esborra la conversa actual

**Fitxer:** [`app/src/main/java/com/mongoia/app/PhoneTools.java#L1842`](app/src/main/java/com/mongoia/app/PhoneTools.java#L1842)

```java
if ("back".equals(key) || "home".equals(key) || "recents".equals(key)) {
    int code = "back".equals(key) ? AccessibilityService.GLOBAL_ACTION_BACK ...
    return svc.performGlobalAction(code) ? "Done: " + key : "Could not press " + key;
}
```

`accessibility_action("back")` sí que marca el gest amb `MongoAccessibilityService.noteSelfBack()` ([`PhoneTools.java#L1229`](app/src/main/java/com/mongoia/app/PhoneTools.java#L1229)), però el camí `press_key` no. Si MongoIA és a primer pla i el model prem «back», [`MainActivity.onBackPressed()`](app/src/main/java/com/mongoia/app/MainActivity.java#L1684) l'interpreta com el gest d'usuari «conversa nova» i **esborra el xat i reinicia la sessió** de cop.

**Correcció proposada:** cridar `MongoAccessibilityService.noteSelfBack()` abans de `performGlobalAction(GLOBAL_ACTION_BACK)` també a `press_key`.

### 3. L'idioma del TTS està fixat a català

**Fitxer:** [`app/src/main/java/com/mongoia/app/MainActivity.java#L326`](app/src/main/java/com/mongoia/app/MainActivity.java#L326)

```java
int r = tts.setLanguage(new Locale("ca", "ES"));
if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
    tts.setLanguage(new Locale("es", "ES"));
}
```

El selector d'idioma de Settings controla la UI i l'STT (i el model respon en l'idioma triat gràcies a `languageRule`), però la **veu** sempre és catalana (amb *fallback* castellà). Si l'usuari tria alemany/anglès/francès…, la resposta escrita és correcta però es llegeix amb veu catalana/castellana. El README ho documenta com a decisió, però és un forat funcional evident.

**Correcció proposada:** derivar el `Locale` del TTS de la preferència `lang`, igual que ja fa l'STT.

---

## 🟠 Bugs mitjans i de robustesa

### 4. Emojis (caràcters fora del BMP) trencats en escriure/esborrar

- [`PhoneTools.java#L1863`](app/src/main/java/com/mongoia/app/PhoneTools.java#L1863): `press_key(delete)` fa `s.substring(0, s.length() - 1)`, que parteix una parella *surrogate* i deixa mig emoji corrupte al camp. Cal `offsetByCodePoints(s.length(), -1)`.
- [`PhoneTools.java#L1663`](app/src/main/java/com/mongoia/app/PhoneTools.java#L1663): `typeViaKeyboard` itera amb `charAt(i)` → els emojis no es poden teclejar mai per aquest camí de *fallback*.

### 5. Les imatges `http://` no funcionen mai

El manifest posa `android:usesCleartextTraffic="false"` ([`AndroidManifest.xml#L22`](app/src/main/AndroidManifest.xml#L22)), de manera que `downloadImage` ([`PhoneTools.java#L2297`](app/src/main/java/com/mongoia/app/PhoneTools.java#L2297)) falla amb «Cleartext HTTP traffic not permitted» per qualsevol URL `http://`, tot i que les descripcions d'`analyze_image`/`show_image` anuncien «http(s) URL». L'error que rep l'usuari («could not download the image») no explica la causa real.

**Opcions:** dir només «https URL» a les eines, o habilitar cleartext selectivament amb una network security config.

### 6. SSRF / privacitat a `downloadImage`

L'aplicació descarrega des del dispositiu qualsevol URL que demani el model — incloent xarxes locals (`192.168.x.x`, routers, serveis de la LAN, `localhost`) — i n'envia els bytes a l'API de visió de DeepSeek. Un contingut web llegit amb `web_fetch` podria induir el model a «llegir» URL internes (prompt injection) i exfiltrar-ne contingut.

**Correcció proposada:** bloquejar IPs privades/loopback/link-local i el *scheme* `file:` abans de descarregar.

### 7. `AssistContext` amb dades obsoletes

Invocar l'assistent sense dades d'assist noves no neteja la descripció prèvia; només es consumeix a la pregunta següent ([`AssistContext.java#L82`](app/src/main/java/com/mongoia/app/AssistContext.java#L82)). Si l'usuari no pregunta immediatament, un context de pantalla antic (i el camí d'una captura que potser ja no existeix a la cache) s'adjunta a una pregunta molt posterior.

### 8. Cursa a `AudioScope.stop()`

`stop()` es crida des del fil de UI (`resetSpeech`) i des del fil de callbacks del TTS (`speechFinished`). Tots dos poden veure `visualizer != null` i alliberar-lo; si la carrera deixa l'instància alliberada però no-null, `start()` fa *early-return* i l'espectre de veu queda mort fins a reiniciar l'app.

### 9. Operacions de Keystore al fil de UI

`SecretStore.getApiKey` es crida des del fil principal a cada `ask` ([`DeepSeekClient.java#L189`](app/src/main/java/com/mongoia/app/DeepSeekClient.java#L189)) i en obrir Settings ([`MainActivity.java#L561`](app/src/main/java/com/mongoia/app/MainActivity.java#L561)). La generació inicial de la clau AES al Keystore pot trigar centenars de ms → jank/ANR. Convindria desar-la en memòria (o llegir-la en un fil de fons) després del primer accés.

### 10. `max_tool_rounds` sense límit superior

[`DeepSeekClient.java#L62`](app/src/main/java/com/mongoia/app/DeepSeekClient.java#L62) accepta qualsevol valor positiu de Settings. Un `999999999` converteix un bucle del model en desenes de milers de crides d'API (cost econòmic i de temps). Cal un màxim raonable (p. ex. 100).

### 11. Error confús per imatges massa grans

`readUpTo` retorna `null` quan se superen 32 MiB, i `loadImage` ho tradueix com «could not download the image from the URL». L'avís real «the image is too large (max 32 MiB)» és codi mort perquè `bytes` mai arriba a tenir més de 32 MiB.

### 12. Creixement il·limitat del log del xat

`logContent` ([`MainActivity.java`](app/src/main/java/com/mongoia/app/MainActivity.java)) mai es retalla i cada *partial* re-renderitza **tot** el Markdown de la resposta ([`MainActivity.java#L1056`](app/src/main/java/com/mongoia/app/MainActivity.java#L1056)). En converses molt llargues és un risc de jank i de memòria (`historyWindow` limita el context de l'API, però no la UI).

---

## 🟡 Menors i qualitat

| # | Tema | Fitxer | Detall |
|---|---|---|---|
| 13 | Snippets de cerca desplaçats | [`Sessions.java#L274`](app/src/main/java/com/mongoia/app/Sessions.java#L274) | El mapa d'índexs de `normalizedSpan` reserva 2 codepoints per caràcter, però caràcters com `ỵ` normalitzen a 3 → posició del snippet lleugerament errònia (sense crash). |
| 14 | `fetchLocation()` al fil de UI | [`MainActivity.java#L1101`](app/src/main/java/com/mongoia/app/MainActivity.java#L1101) | `getLastKnownLocation` no garanteix ser instantani i es crida a cada `send`. |
| 15 | Gravació i diàleg de permisos | [`MainActivity.java#L1497`](app/src/main/java/com/mongoia/app/MainActivity.java#L1497) | Si el dit s'aixeca mentre el diàleg de micròfon és obert, la gravació no comença (`fingerDown == false`). El mateix passa en invocar l'assistent. |
| 16 | STT trepitja text escrit | [`MainActivity.java#L373`](app/src/main/java/com/mongoia/app/MainActivity.java#L373) | `startRecording` es programa 350 ms després d'obrir el xat; si l'usuari ja escrivia, el resultat de l'STT sobreescriu `input.setText(...)`. |
| 17 | Torns que fallen es perden | [`DeepSeekClient.java`](app/src/main/java/com/mongoia/app/DeepSeekClient.java) | Si falta la clau o hi ha un error HTTP, `Sessions.commit` no s'executa i la pregunta de l'usuari no queda enlloc a disc. |
| 18 | Timeout de 400 ms a la sessió d'assist | [`MongoVoiceInteractionSession.java#L64`](app/src/main/java/com/mongoia/app/MongoVoiceInteractionSession.java#L64) | Si el sistema lliura tard l'`AssistStructure`, l'app s'obre sense context de pantalla. El `Bitmap` de la captura tampoc es recicla. |
| 19 | Id de sessió = `currentTimeMillis()` | [`Sessions.java#L62`](app/src/main/java/com/mongoia/app/Sessions.java#L62) | Col·lisió teòrica de fitxers si dues sessions es creen al mateix ms. |
| 20 | `prune` ordena per `lastModified` | [`Sessions.java#L113`](app/src/main/java/com/mongoia/app/Sessions.java#L113) | No per l'`updated` guardat; després d'una còpia/restauració pot esborrar sessions més recents. |
| 21 | Espera de fins a 1,5 s al fil únic del xat | [`PhoneTools.java#L1158`](app/src/main/java/com/mongoia/app/PhoneTools.java#L1158) | `accessibilityService()` bloqueja l'únic fil de conversa esperant el servei. |
| 22 | Heurística de la tecla Enter | [`PhoneTools.java#L1725`](app/src/main/java/com/mongoia/app/PhoneTools.java#L1725) | El *fallback* de posició (90% × 90% de la finestra del teclat) pot tocar una tecla equivocada en teclats inusuals (documentat al README). |
| 23 | Documentació desfasada | [`README.md`](README.md) | Diu «localized in the three `strings.xml`» (ara són 7 idiomes) i descriu el context del missatge com `[time: yyyy-MM-dd HH:mm | origin: … | location: lat, lon]`, però el codi hi posa `HH:mm` i la ubicació viatja a `latest_reminder`. |
| 24 | Cursa benigna al renderer C | [`renderer.c#L17`](app/src/main/cpp/renderer.c#L17) | `speaking`/`speakingActive` sense `volatile` entre fils (sense conseqüències pràctiques). |
| 25 | Render continu | [`MainActivity.java#L176`](app/src/main/java/com/mongoia/app/MainActivity.java#L176) | `RENDERMODE_CONTINUOUSLY` sempre actiu (consum de bateria; assumit pel disseny). |

---

## ✅ Punts forts (no tocar)

- **Build i recursos**: net amb Gradle 8.11.1 + JDK 21; 7 idiomes complets i coherents.
- **`SecretStore`**: AES-256-GCM amb clau no exportable al Keystore, IV prefixat, i migració automàtica del valor en pla.
- **`ProtectedApps`**: fail-closed — paquet desconegut o no resolt = protegit; MongoIA mateix mai protegit; els toggles inicien sessió nova per no enganyar el model.
- **Gestió de sessió/concurrència**: `requestGen` descarta callbacks de converses velles, l'executor de xat és d'un sol fil, i `Sessions.commit` respecta la marca `deleted`.
- **Seguretat de rutes**: `isAllowedImagePath` (canònica, contra roots permeses) impedeix llegir dades d'altres apps; camps de contrasenya exclosos de `AssistContext`.
- **Cicle d'eines**: patró `search_tool`, detecció de repetició (REPEAT_LIMIT) i missatges clars per opcions desactivades.

---

## Proposta d'ordre de correcció

1. 🔴 Bug 1 (assistent des del pany de bloqueig) — 5 línies.
2. 🔴 Bug 2 (`noteSelfBack()` a `press_key`) — 1 línia.
3. 🔴 Bug 3 (idioma TTS segons Settings) — ~10 línies.
4. 🟠 Bug 4 (emojis: `offsetByCodePoints` + iteració per codepoints).
5. 🟠 Bug 6 (bloqueig d'IPs privades a `downloadImage`) + Bug 5 (https o network config).
6. Resta segons disponibilitat.

> Nota: segons `.github/copilot-instructions.md`, qualsevol canvi de codi requereix pujar `appVersionName` a `2.4.28` (patch) abans de compilar.
