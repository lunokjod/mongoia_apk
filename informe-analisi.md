# Informe d'anàlisi — MongoIA APK

**Data:** 2027-01-01
**Abast:** anàlisi completa del codi (`app/src/main/java`, `app/src/main/cpp/renderer.c`, manifest, recursos, Gradle i README). ~7.600 línies llegides.
**Verificacions fetes:**

- ✅ **Build net** amb Gradle 8.11.1 + JDK 21 (`assembleDebug --offline`), `appVersionName = 2.4.27` → `versionCode` 20427 (anàlisi inicial).
- ✅ **Correcció 1 verificada** amb build net a `appVersionName = 2.4.28` → `versionCode` 20428 (`aapt2 dump badging`).
- ✅ **Correcció 2 verificada** amb build net a `appVersionName = 2.4.29` → `versionCode` 20429.
- ✅ **Correcció 3 verificada** amb build net a `appVersionName = 2.4.30` → `versionCode` 20430.
- ✅ **Correcció 4 verificada** amb build net a `appVersionName = 2.4.31` → `versionCode` 20431.
- ✅ **Correcció 5 (bug 6: SSRF) verificada** amb build net a `appVersionName = 2.4.32` → `versionCode` 20432; `isPublicAddress` provada a la JVM amb 24 casos (IPv4/IPv6 privades, loopback, link-local, CGNAT, multicast, IPv4-mapped, públiques) — tots correctes.
- ✅ **Correcció 6 (bug 5: `http://`) verificada** amb build net a `appVersionName = 2.4.33` → `versionCode` 20433.
- ✅ **Correcció 7 (bug 7: `AssistContext` obsolet) verificada** amb build net a `appVersionName = 2.4.34` → `versionCode` 20434.
- ✅ **Correcció 8 (bug 8: cursa a `AudioScope`) verificada** amb build net a `appVersionName = 2.4.35` → `versionCode` 20435.
- ✅ **Correcció 9 (bug 9: Keystore al fil de UI) verificada** amb build net a `appVersionName = 2.4.36` → `versionCode` 20436.
- ✅ **Correcció 10 (bug 10: `max_tool_rounds`) verificada** amb build net a `appVersionName = 2.4.37` → `versionCode` 20437; `parseToolRounds` provada a la JVM amb 11 casos (`999999999` → 100, buit/invàlid/negatiu → 50, `2147483648` → 50) — tots correctes.
- ✅ **Correcció 11 (bug 11: imatge massa gran) verificada** amb build net a `appVersionName = 2.4.38` → `versionCode` 20438 (`ImageTooLargeException` present al dex).
- ✅ **Correcció 12 (bug 12: log del xat) verificada** amb build net a `appVersionName = 2.4.39` → `versionCode` 20439; lògica de retall provada a la JVM (5 casos: multilínia 30 000 → 19 998 començant a principi de línia, línia única 30 000 → 20 000, exacte 20 000 → sense retall, text curt, salt a la vora).
- ✅ **Correcció 13 (bug 13: snippets de cerca) verificada** amb build net a `appVersionName = 2.4.40` → `versionCode` 20440; `normalizedSpan` provada a la JVM (abans el snippet sortia desplaçat, ara encertat).
- ✅ **Correcció 14 (bug 14: `fetchLocation()` al fil de UI) verificada** amb build net a `appVersionName = 2.4.41` → `versionCode` 20441.
- ✅ **Correcció 15 (bug 15: gravació i diàleg de permisos) verificada** amb build net a `appVersionName = 2.4.42` → `versionCode` 20442.
- ✅ **Correcció 16 (bug 16: l'STT trepitja el text escrit) verificada** amb build net a `appVersionName = 2.4.43` → `versionCode` 20443.
- ✅ **Correcció 17 (bug 17: torns que fallen) verificada** amb build net a `appVersionName = 2.4.44` → `versionCode` 20444.
- ✅ **Correcció 18 (bug 18: sessió d'assist) verificada** amb build net a `appVersionName = 2.4.45` → `versionCode` 20445.
- ✅ **Correcció 19 (bug 19: id de sessió) verificada** amb build net a `appVersionName = 2.4.46` → `versionCode` 20446; `freeId` provada a la JVM (id lliure → igual; 1000 ocupat → 1001; 1000 i 1001 ocupats → 1002).
- ✅ **Correcció 20 (bug 20: `prune` per `lastModified`) verificada** amb build net a `appVersionName = 2.4.47` → `versionCode` 20447; `updatedOf` provada a la JVM (llegeix `updated` del cap del fitxer encara que el `lastModified` sigui un altre; sense el camp cau a `lastModified`).
- ✅ **Correcció 21 (bug 21: espera d'1,5 s al fil del xat) verificada** amb build net a `appVersionName = 2.4.48` → `versionCode` 20448.
- ✅ **Correcció 22 (bug 22: heurística de la tecla Enter) verificada** amb build net a `appVersionName = 2.4.49` → `versionCode` 20449.
- ✅ **Correcció 23 (bug 23: documentació desfasada)** — només `README.md`: sense canvi de codi, sense build ni bump de versió; comprovat que les 77 claus de `strings.xml` coincideixen als 7 idiomes.
- ✅ **Correcció 24 (bug 24: `volatile` al renderer C) verificada** amb build net a `appVersionName = 2.4.50` → `versionCode` 20450 (`.so` regenerades).
- ✅ **Correcció 25 (bug 25: render continu)** — decisió de disseny documentada (comentari a `MainActivity` + README): sense canvi de comportament, sense bump; build de comprovació OK a `2.4.50`.
- ✅ Totes les cadenes `R.string.*` (74) existeixen als 7 idiomes (`values`, `values-ca`, `-es`, `-fr`, `-it`, `-pt`, `-de`).
- ✅ Els format specifiers (`%1$s`, `%1$d`) són coherents entre l'idioma per defecte i totes les traduccions (cap risc de crash de format).
- ✅ No queden referències a la classe esborrada `VoiceRecorder.java`.
- ✅ Recursos XML (accessibilitat, voice interaction, data-extraction-rules) ben formats i coherents amb el manifest.

---

## Resum executiu

| Severitat | Nombre | Situació |
|---|---|---|
| 🔴 Funcionals importants | 3 → **0** | ~~1) assistent mut des del pany de bloqueig~~ ✅ 2.4.28 · ~~2) `press_key("back")` esborra la conversa~~ ✅ 2.4.29 · ~~3) TTS fixat a català~~ ✅ 2.4.30 |
| 🟠 Mitjans / robustesa | 9 → **0** | ~~emojis~~ ✅ 2.4.31 · ~~SSRF/privades a `downloadImage`~~ ✅ 2.4.32 · ~~`http://` a les imatges~~ ✅ 2.4.33 · ~~`AssistContext` obsolet~~ ✅ 2.4.34 · ~~cursa a `AudioScope`~~ ✅ 2.4.35 · ~~Keystore al fil de UI~~ ✅ 2.4.36 · ~~`max_tool_rounds` sense límit~~ ✅ 2.4.37 · ~~imatge massa gran~~ ✅ 2.4.38 · ~~log il·limitat~~ ✅ 2.4.39 |
| 🟡 Menors / qualitat | 13 → **0** | ~~snippets de cerca~~ ✅ 2.4.40 · ~~`fetchLocation()`~~ ✅ 2.4.41 · ~~gravació i permisos~~ ✅ 2.4.42 · ~~STT trepitja text~~ ✅ 2.4.43 · ~~torns que fallen~~ ✅ 2.4.44 · ~~timeout assist~~ ✅ 2.4.45 · ~~id de sessió~~ ✅ 2.4.46 · ~~`prune`~~ ✅ 2.4.47 · ~~espera d'accessibilitat~~ ✅ 2.4.48 · ~~heurística Enter~~ ✅ 2.4.49 · ~~documentació desfasada~~ ✅ (README) · ~~`volatile` al renderer~~ ✅ 2.4.50 · ~~render continu~~ ✅ (decisió documentada) |

**Progrés de correccions:** 25 fetes — **tots els punts de l'informe resolts** (v2.4.28–v2.4.50 + canvis només de documentació) · 0 pendents.

---

## 🔴 Bugs funcionals importants

### 1. L'assistent no es pot invocar des de la pantalla de bloqueig — ✅ resolt a la v2.4.28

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

**✅ Solució aplicada (v2.4.28):**
- `MongoVoiceInteractionService.onLaunchVoiceAssistFromKeyguard()` llança `MainActivity` amb `ACTION_ASSIST` + `FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_SINGLE_TOP` (dins d'un `try/catch` amb log), de manera que `handleAssistIntent` obre el xat i comença a escoltar.
- Verificat a AOSP `android14-release` que el `startActivity` no el bloqueja el BAL: `VoiceInteractionManagerServiceImpl` enllaça el servei amb `Context.BIND_ALLOW_BACKGROUND_ACTIVITY_STARTS` (línies 992-995).
- `MainActivity.handleAssistIntent()` afegeix `FLAG_SHOW_WHEN_LOCKED | FLAG_TURN_SCREEN_ON` a la finestra quan `SDK_INT < 27` (els atributs del manifest `showWhenLocked`/`turnScreenOn` són API 27+ i el `minSdk` és 24).
- README actualitzat (secció *Assistant role*) i `appVersionName` pujat a `2.4.28`.

### 2. `press_key("back")` esborra la conversa actual — ✅ resolt a la v2.4.29

**Fitxer:** [`app/src/main/java/com/mongoia/app/PhoneTools.java#L1842`](app/src/main/java/com/mongoia/app/PhoneTools.java#L1842)

```java
if ("back".equals(key) || "home".equals(key) || "recents".equals(key)) {
    int code = "back".equals(key) ? AccessibilityService.GLOBAL_ACTION_BACK ...
    return svc.performGlobalAction(code) ? "Done: " + key : "Could not press " + key;
}
```

`accessibility_action("back")` sí que marca el gest amb `MongoAccessibilityService.noteSelfBack()` ([`PhoneTools.java#L1229`](app/src/main/java/com/mongoia/app/PhoneTools.java#L1229)), però el camí `press_key` no. Si MongoIA és a primer pla i el model prem «back», [`MainActivity.onBackPressed()`](app/src/main/java/com/mongoia/app/MainActivity.java#L1684) l'interpreta com el gest d'usuari «conversa nova» i **esborra el xat i reinicia la sessió** de cop.

**Correcció proposada:** cridar `MongoAccessibilityService.noteSelfBack()` abans de `performGlobalAction(GLOBAL_ACTION_BACK)` també a `press_key`.

**✅ Solució aplicada (v2.4.29):**
- `PhoneTools.pressKey()` crida `MongoAccessibilityService.noteSelfBack()` quan la tecla és `back`, abans de `performGlobalAction(GLOBAL_ACTION_BACK)` — el mateix que ja feia `accessibility_action`.
- README actualitzat (secció *New conversation*: el marcatge cobreix `accessibility_action(back)` i `press_key(back)`, i el gest s'ignora el primer Back dins de 1,5 s, consumit un sol cop).
- `appVersionName` pujat a `2.4.29`.

### 3. L'idioma del TTS està fixat a català — ✅ resolt a la v2.4.30

**Fitxer:** [`app/src/main/java/com/mongoia/app/MainActivity.java#L326`](app/src/main/java/com/mongoia/app/MainActivity.java#L326)

```java
int r = tts.setLanguage(new Locale("ca", "ES"));
if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
    tts.setLanguage(new Locale("es", "ES"));
}
```

El selector d'idioma de Settings controla la UI i l'STT (i el model respon en l'idioma triat gràcies a `languageRule`), però la **veu** sempre és catalana (amb *fallback* castellà). Si l'usuari tria alemany/anglès/francès…, la resposta escrita és correcta però es llegeix amb veu catalana/castellana. El README ho documenta com a decisió, però és un forat funcional evident.

**Correcció proposada:** derivar el `Locale` del TTS de la preferència `lang`, igual que ja fa l'STT.

**✅ Solució aplicada (v2.4.30):**
- `MainActivity.speechLocale(lang)` converteix la preferència (`ca-ES`) en un `Locale` (`ca_ES`) i `applyTtsLanguage()` (cridat al callback d'inicialització del `TextToSpeech`) l'aplica amb la cadena de *fallback*: locale exacte (`ca_ES`) → només idioma (`ca`) → castellà si l'idioma triat és català; si cap no és al motor, es queda el *default* del motor. Es registra a logcat `TTS language <lang> -> <locale> (ok|not available, engine default)`.
- L'activitat ja es recrea en canviar l'idioma a Settings (`recreate()`), de manera que el sintetitzador nou agafa el `Locale` nou.
- README actualitzat (secció *TTS*) i `appVersionName` pujat a `2.4.30`.

---

## 🟠 Bugs mitjans i de robustesa

### 4. Emojis (caràcters fora del BMP) trencats en escriure/esborrar — ✅ resolt a la v2.4.31

- [`PhoneTools.java#L1863`](app/src/main/java/com/mongoia/app/PhoneTools.java#L1863): `press_key(delete)` fa `s.substring(0, s.length() - 1)`, que parteix una parella *surrogate* i deixa mig emoji corrupte al camp. Cal `offsetByCodePoints(s.length(), -1)`.
- [`PhoneTools.java#L1663`](app/src/main/java/com/mongoia/app/PhoneTools.java#L1663): `typeViaKeyboard` itera amb `charAt(i)` → els emojis no es poden teclejar mai per aquest camí de *fallback*.

**✅ Solució aplicada (v2.4.31):**
- `press_key(delete)`: el tall amb `ACTION_SET_TEXT` fa `s.substring(0, s.offsetByCodePoints(s.length(), -1))`, o sigui un **code point** sencer (una parella *surrogate* marxa tota de cop).
- `typeViaKeyboard()`: el bucle recorre el text amb `codePointAt(i)` + `Character.charCount(cp)`, i la cerca de tecla fa servir `Character.toChars(...)` — un emoji es busca com una sola tecla i no es parteix mai en dues meitats. Si el caràcter no és a la pàgina principal, es prova la de símbols (`?123`/`sym`) i, com a novetat, la **pàgina d'emoji** (`EMOJI_PAGE_LABELS`: `emoji`, `emojis`, `smileys`, `emoticons`, `😀`, `😊`, `☺`), on cal que el glif sigui etiqueta o `contentDescription` d'una tecla; si el teclat no exposa cap tecla així, l'eina retorna error en lloc d'escriure mig *surrogate*. En tots dos casos es torna a la pàgina de lletres (`abc`).
- Nota: la supressió és per code point, no per *grapheme cluster*: un emoji compost (pell + ZWJ) es pot quedar amb la modificadora.
- README actualitzat (secció d'Enter/Search i `press_key`) i `appVersionName` pujat a `2.4.31`.

### 5. Les imatges `http://` no funcionen mai — ✅ resolt a la v2.4.33

El manifest posa `android:usesCleartextTraffic="false"` ([`AndroidManifest.xml#L22`](app/src/main/AndroidManifest.xml#L22)), de manera que `downloadImage` ([`PhoneTools.java#L2297`](app/src/main/java/com/mongoia/app/PhoneTools.java#L2297)) falla amb «Cleartext HTTP traffic not permitted» per qualsevol URL `http://`, tot i que les descripcions d'`analyze_image`/`show_image` anuncien «http(s) URL». L'error que rep l'usuari («could not download the image») no explica la causa real.

**Opcions:** dir només «https URL» a les eines, o habilitar cleartext selectivament amb una network security config.

**✅ Solució aplicada (v2.4.33) — opció «només https»:**
- `downloadImage()` rebutja `http://` de seguida amb un missatge explícit (`http:// is not allowed: the app blocks unencrypted traffic, use an https:// URL`) i les eines (`analyze_image`, `show_image`) ja anuncien «https:// URL» (descripció i esquema del paràmetre `url`).
- S'ha triat aquesta opció i no obrir cleartext: la network security config no permet un comodí per a tots els dominis, i `usesCleartextTraffic="true"` debilitaria també la resta del trànsit de l'app. A més, encaixa amb el bloqueig d'SSRF del bug 6 (l'error surt abans de resoldre el DNS).
- README actualitzat (seccions d'`analyze_image` i d'imatges) i `appVersionName` pujat a `2.4.33`.

### 6. SSRF / privacitat a `downloadImage` — ✅ resolt a la v2.4.32

L'aplicació descarrega des del dispositiu qualsevol URL que demani el model — incloent xarxes locals (`192.168.x.x`, routers, serveis de la LAN, `localhost`) — i n'envia els bytes a l'API de visió de DeepSeek. Un contingut web llegit amb `web_fetch` podria induir el model a «llegir» URL internes (prompt injection) i exfiltrar-ne contingut.

**Correcció proposada:** bloquejar IPs privades/loopback/link-local i el *scheme* `file:` abans de descarregar.

**✅ Solució aplicada (v2.4.32):**
- `PhoneTools.downloadImage()` ara fa els redirects a mà (`setInstanceFollowRedirects(false)`, `MAX_IMAGE_REDIRECTS = 5`, `Location` resolt amb `new URL(u, location)`) i valida **cada salt**: només `http`/`https` (qualsevol altre *scheme*, `file:` inclòs, dona `only http/https URLs are allowed (got file://)`), host present, i `checkPublicHost(host)`.
- `checkPublicHost()` resol el nom (`InetAddress.getAllByName`) i `isPublicAddress()` rebutja `0/8`, `10/8`, `127/8`, `169.254/16`, `172.16/12`, `192.168/16`, CGNAT `100.64/10`, `224/4` i superiors, IPv6 `::1`, `::`, `fc00::/7`, `fe80::/10` i IPv4-mapped `::ffff:a.b.c.d` (que es jutja per la IPv4 incrustada). Si qualsevol adreça resolta és no pública, es refusa.
- L'error arriba al model amb la causa (`the host '…' resolves to a local or private address (…)`), via el `catch` de `loadImage`.
- Provat a la JVM amb 24 casos (vegeu *Verificacions fetes*).
- Límit conegut: el DNS es resol dues vegades (validació i connexió), així que un *resolver* amb DNS rebinding no queda cobert; README actualitzat (secció d'imatges) i `appVersionName` pujat a `2.4.32`.

### 7. `AssistContext` amb dades obsoletes — ✅ resolt a la v2.4.34

Invocar l'assistent sense dades d'assist noves no neteja la descripció prèvia; només es consumeix a la pregunta següent ([`AssistContext.java#L82`](app/src/main/java/com/mongoia/app/AssistContext.java#L82)). Si l'usuari no pregunta immediatament, un context de pantalla antic (i el camí d'una captura que potser ja no existeix a la cache) s'adjunta a una pregunta molt posterior.

**✅ Solució aplicada (v2.4.34):**
- `AssistContext.reset()` neteja descripció, captura i marca de temps. Es crida a l'inici de cada invocació: a `MongoVoiceInteractionSession.openApp()` abans de desar les dades pròpies, i a `MainActivity.handleAssistIntent()` quan l'`ACTION_ASSIST` no porta extres. La sessió marca el seu intent amb `AssistContext.EXTRA_ALREADY_STORED` perquè l'activitat **no** esborri les dades que la sessió acaba de desar (el camí sessió → activitat continua funcionant).
- Caducitat: `storedAt` (via `SystemClock.elapsedRealtime()`) i `MAX_AGE_MS = 2 min`; `takeDescription()` descarta el context si és més vell, de manera que una pregunta molt posterior no arrossega la pantalla d'una invocació antiga.
- La captura es guarda com a `File` en lloc d'un `String`, i `takeDescription()` només n'inclou el camí si el fitxer encara és a la cache (`isFile()`).
- README actualitzat (secció *Assistant role*) i `appVersionName` pujat a `2.4.34`.

### 8. Cursa a `AudioScope.stop()` — ✅ resolt a la v2.4.35

`stop()` es crida des del fil de UI (`resetSpeech`) i des del fil de callbacks del TTS (`speechFinished`). Tots dos poden veure `visualizer != null` i alliberar-lo; si la carrera deixa l'instància alliberada però no-null, `start()` fa *early-return* i l'espectre de veu queda mort fins a reiniciar l'app.

**✅ Solució aplicada (v2.4.35):**
- `AudioScope.start()` i `AudioScope.stop()` són ara `synchronized`: el camp `visualizer` només es toca amb el pany de la instància, així que no es pot alliberar dues vegades ni quedar alliberat però no-null. `spectrum()` (fil de callback del `Visualizer`) no agafa el pany, per tant `release()` no es pot bloquejar amb si mateix.
- De pas, una fuita de la mateixa funció: si `start()` falla a mig camí (p. ex. `setDataCaptureListener` llança després de `new Visualizer(0)`), la instància local es `release()` abans de deixar `visualizer = null`; abans quedava viva al servidor d'àudio.
- `appVersionName` pujat a `2.4.35` (README sense canvis: la secció d'espectre no descrivia la concurrència).

### 9. Operacions de Keystore al fil de UI — ✅ resolt a la v2.4.36

`SecretStore.getApiKey` es crida des del fil principal a cada `ask` ([`DeepSeekClient.java#L189`](app/src/main/java/com/mongoia/app/DeepSeekClient.java#L189)) i en obrir Settings ([`MainActivity.java#L561`](app/src/main/java/com/mongoia/app/MainActivity.java#L561)). La generació inicial de la clau AES al Keystore pot trigar centenars de ms → jank/ANR. Convindria desar-la en memòria (o llegir-la en un fil de fons) després del primer accés.

**✅ Solució aplicada (v2.4.36):**
- **Memòria cau a `SecretStore`**: la clau es llegeix del Keystore **un sol cop** (`cached` + `loaded`, guardats pel `synchronized`); els accessos següents són una lectura de camp. `putApiKey()` actualitza la memòria cau (també quan s'esborra la clau).
- **Escalfament en segon pla**: `SecretStore.warmUp(ctx)` fa la primera lectura en un fil propi (`mongoia-api-key`) i es crida des de `MainActivity.onCreate`; obrir Settings després ja troba la clau a la memòria.
- **`DeepSeekClient.ask()`** ara llegeix la clau **dins del fil del xat** (`CHAT_POOL`) en lloc de fer-ho al fil de qui crida (la UI).
- Nota: `SecretStore.putApiKey()` (desar la clau a Settings) continua xifrant al fil de UI, però només un cop i per acció de l'usuari; la generació de la clau AES al Keystore també queda per a aquest moment (no es crea cap clau si l'usuari no en desa cap).
- README actualitzat (secció de l'API key) i `appVersionName` pujat a `2.4.36`.

### 10. `max_tool_rounds` sense límit superior — ✅ resolt a la v2.4.37

[`DeepSeekClient.java#L62`](app/src/main/java/com/mongoia/app/DeepSeekClient.java#L62) accepta qualsevol valor positiu de Settings. Un `999999999` converteix un bucle del model en desenes de milers de crides d'API (cost econòmic i de temps). Cal un màxim raonable (p. ex. 100).

**✅ Solució aplicada (v2.4.37):**
- Nou `DeepSeekClient.MAX_TOOL_ROUNDS = 100` i `parseToolRounds(String)` (buit, invàlid, no numèric o ≤ 0 → `DEFAULT_MAX_TOOL_ROUNDS` = 50; qualsevol valor positiu es limita a 100). `maxToolRounds(ctx)` ara és un embolcall d'aquest parser.
- El valor també es **retalla en desar-lo** a Settings (`MainActivity`): el camp queda amb el número que realment s'usa (p. ex. `999999999` → `100`), i si el camp és buit es continua desant buit (s'aplica el *default*).
- Provat a la JVM amb 11 casos (vegeu *Verificacions fetes*).
- README actualitzat (secció del bucle d'eines) i `appVersionName` pujat a `2.4.37`.

### 11. Error confús per imatges massa grans — ✅ resolt a la v2.4.38

`readUpTo` retorna `null` quan se superen 32 MiB, i `loadImage` ho tradueix com «could not download the image from the URL». L'avís real «the image is too large (max 32 MiB)» és codi mort perquè `bytes` mai arriba a tenir més de 32 MiB.

**✅ Solució aplicada (v2.4.38):**
- `readUpTo()` ara llança `PhoneTools.ImageTooLargeException` (subclasse d'`IOException`, amb el text `Error: the image is too large (max 32 MiB).`) en comptes de retornar `null`, i els tres camins (URL, `file://`, `content://`) passen `MAX_IMAGE_BYTES` (abans `MAX_IMAGE_BYTES + 1`).
- `loadImage()` captura aquesta excepció abans del `catch` genèric i posa `img.error = IMAGE_TOO_LARGE`; així el model rep «the image is too large (max 32 MiB)» tant si ve d'una descàrrega com d'un fitxer o `content://`. El `could not download the image from the URL` queda només per a errors HTTP/redirect reals.
- La comprovació final `img.bytes.length > MAX_IMAGE_BYTES` es manté com a xarxa de seguretat i fa servir la mateixa constant `IMAGE_TOO_LARGE`.
- README actualitzat (secció d'imatges, nou punt de límit de mida; també s'ha corregit «accepts only `http`/`https`» → «only `https`») i `appVersionName` pujat a `2.4.38`.

### 12. Creixement il·limitat del log del xat — ✅ resolt a la v2.4.39

`logContent` ([`MainActivity.java`](app/src/main/java/com/mongoia/app/MainActivity.java)) mai es retalla i cada *partial* re-renderitza **tot** el Markdown de la resposta ([`MainActivity.java#L1056`](app/src/main/java/com/mongoia/app/MainActivity.java#L1056)). En converses molt llargues és un risc de jank i de memòria (`historyWindow` limita el context de l'API, però no la UI).

**✅ Solució aplicada (v2.4.39):**
- **Retall del log**: `MAX_LOG_CHARS = 20000` i `trimLog()` (cridat des de `refreshLog()`): quan `logContent` supera el límit s'esborra la part més vella tallant **en un salt de línia** (`cut` avança fins al següent `\n`), i `streamStart` es desplaça `cut` posicions. Els spans de la part esborrada (inclosos els `FadeImageSpan` amb el bitmap) els elimina el mateix `SpannableStringBuilder`. La conversa completa continua al fitxer de sessió.
- **Throttle del *partial***: el Markdown de la resposta es torna a renderitzar com a molt cada `STREAM_RENDER_MS = 120 ms`; `renderStreamAnswer()` programa `streamRenderFlush` amb el pendent i `streamRenderNow()` (amb memòria de `lastRenderedMd` per no repetir feina) fa la substitució. `endStreamAnswer()`/`clearStreamAnswer()` cancel·len el render pendent (`resetStreamRender()`, també cridat a `selfClearLog()` i `startNewSession()`), de manera que el text final sempre s'escriu.
- Provada la lògica de retall a la JVM (vegeu *Verificacions fetes*).
- README actualitzat (secció del xat) i `appVersionName` pujat a `2.4.39`.

---

## 🟡 Menors i qualitat

| # | Tema | Fitxer | Detall |
|---|---|---|---|
| 13 | Snippets de cerca desplaçats | [`Sessions.java#L274`](app/src/main/java/com/mongoia/app/Sessions.java#L274) | El mapa d'índexs de `normalizedSpan` reserva 2 codepoints per caràcter, però caràcters com `ỵ` normalitzen a 3 → posició del snippet lleugerament errònia (sense crash). **✅ resolt a la v2.4.40:** el mapa creix a demanda (`Arrays.copyOf`) i els índexs del snippet surten de `map[at]`/`map[endNorm]` sense retallar; provat a la JVM amb 20 caràcters U+AC01 (3 chars cadascun) + «aquí»: abans el snippet era `'각'`, ara `'aquí'`. |
| 14 | `fetchLocation()` al fil de UI | [`MainActivity.java#L1101`](app/src/main/java/com/mongoia/app/MainActivity.java#L1101) | `getLastKnownLocation` no garanteix ser instantani i es crida a cada `send`. **✅ resolt a la v2.4.41:** `fetchLocation()` fa la lectura al fil `mongoia-location` i completa un `CompletableFuture`; `send()` passa `this::locationForQuestion` a `DeepSeekClient.ask()` (nova sobrecarrega amb `Supplier<String>`), que es resol al fil del xat amb una espera màxima de `LOCATION_WAIT_MS = 400 ms` i cau a l'últim valor conegut (`locationStr`, `volatile`). |
| 15 | Gravació i diàleg de permisos | [`MainActivity.java#L1497`](app/src/main/java/com/mongoia/app/MainActivity.java#L1497) | Si el dit s'aixeca mentre el diàleg de micròfon és obert, la gravació no comença (`fingerDown == false`). El mateix passa en invocar l'assistent. **✅ resolt a la v2.4.42:** `onRequestPermissionsResult(REQ_AUDIO)` arrenca la gravació sempre que el permís s'atorgui (sense mirar `fingerDown`), i el camp `fingerDown` (que ja no llegia ningú) s'ha eliminat. |
| 16 | STT trepitja text escrit | [`MainActivity.java#L373`](app/src/main/java/com/mongoia/app/MainActivity.java#L373) | `startRecording` es programa 350 ms després d'obrir el xat; si l'usuari ja escrivia, el resultat de l'STT sobreescriu `input.setText(...)`. **✅ resolt a la v2.4.43:** `mergeWithTypedText()` — si la caixa ja té text, la transcripció s'hi **afegeix** darrere amb un espai, el cursor va al final i no s'envia res automàticament (comprovat a `onResults` i a l'`onActivityResult` de `REQ_SPEECH`). |
| 17 | Torns que fallen es perden | [`DeepSeekClient.java`](app/src/main/java/com/mongoia/app/DeepSeekClient.java) | Si falta la clau o hi ha un error HTTP, `Sessions.commit` no s'executa i la pregunta de l'usuari no queda enlloc a disc. **✅ resolt a la v2.4.44:** `commitFailedTurn()` desa el `latest_reminder` + `user` del torn quan falta la clau o quan el `try` falla (només aquests dos missatges: res de la petició fallida), amb títol derivat de la pregunta. |
| 18 | Timeout de 400 ms a la sessió d'assist | [`MongoVoiceInteractionSession.java#L64`](app/src/main/java/com/mongoia/app/MongoVoiceInteractionSession.java#L64) | Si el sistema lliura tard l'`AssistStructure`, l'app s'obre sense context de pantalla. El `Bitmap` de la captura tampoc es recicla. **✅ resolt a la v2.4.45:** `lateOrLaunch()` publica a `AssistContext` les dades que arriben després del llançament (`publish()`), el `Bitmap` es comprimeix i es recicla (`recycle()`, també a `onHide()` si no s'arriba a desar), i `AssistContext.store()` ja no esborra la captura ja desada. |
| 19 | Id de sessió = `currentTimeMillis()` | [`Sessions.java#L62`](app/src/main/java/com/mongoia/app/Sessions.java#L62) | Col·lisió teòrica de fitxers si dues sessions es creen al mateix ms. **✅ resolt a la v2.4.46:** `freeId()` incrementa l'id mentre el fitxer `<id>.json` existeixi (`created` guarda el temps real) i `commit()` és `synchronized`. |
| 20 | `prune` ordena per `lastModified` | [`Sessions.java#L113`](app/src/main/java/com/mongoia/app/Sessions.java#L113) | No per l'`updated` guardat; després d'una còpia/restauració pot esborrar sessions més recents. **✅ resolt a la v2.4.47:** `prune()` ordena per `updatedOf(file)`, que llegeix el camp `updated` del cap del fitxer (4 KB) amb una regex, fa el parse complet si no hi és i cau a `lastModified` com a últim recurs. |
| 21 | Espera de fins a 1,5 s al fil únic del xat | [`PhoneTools.java#L1158`](app/src/main/java/com/mongoia/app/PhoneTools.java#L1158) | `accessibilityService()` bloqueja l'únic fil de conversa esperant el servei. **✅ resolt a la v2.4.48:** després d'una espera fallida no se'n fa cap altra durant 60 s (`A11Y_WAIT_COOLDOWN_MS`, així un servei mort no bloqueja el fil del xat a cada eina) i el cooldown es neteja quan el servei torna; constants `A11Y_WAIT_TRIES`/`A11Y_WAIT_STEP_MS`. |
| 22 | Heurística de la tecla Enter | [`PhoneTools.java#L1725`](app/src/main/java/com/mongoia/app/PhoneTools.java#L1725) | El *fallback* de posició (90% × 90% de la finestra del teclat) pot tocar una tecla equivocada en teclats inusuals (documentat al README). **✅ resolt a la v2.4.49:** només es fa el toc cec si la finestra IME és ampla (≥90% de l'amplada) **i** alta (≥20% de l'alçada, `IME_MIN_HEIGHT_FRACTION` — una tira de suggeriments o una barra d'eines ja no es toca); `tapImeKey` retorna `KEY_NONE`/`KEY_NODE`/`KEY_POSITION` i el toc cec (`KEY_POSITION`) no es repeteix en el bucle de reintents. |
| 23 | Documentació desfasada | [`README.md`](README.md) | Diu «localized in the three `strings.xml`» (ara són 7 idiomes) i descriu el context del missatge com `[time: yyyy-MM-dd HH:mm | origin: … | location: lat, lon]`, però el codi hi posa `HH:mm` i la ubicació viatja a `latest_reminder`. **✅ resolt (només README):** «the `tc_*` strings of all seven locales», context del missatge com `[time: HH:mm \| origin: …] [mode: …]` (+ `[screen context: …]`) amb data/ubicació a `latest_reminder`, i el recompte de claus de `strings.xml` corregit de 76 a **77** (verificat que coincideixen als 7 idiomes). |
| 24 | Cursa benigna al renderer C | [`renderer.c#L17`](app/src/main/cpp/renderer.c#L17) | `speaking`/`speakingActive` sense `volatile` entre fils (sense conseqüències pràctiques). **✅ resolt a la v2.4.50:** `speaking` ara és `volatile` (com `thinking`/`listening`); `speakingActive` ja ho era des del commit que va afegir `audioLock`, i `level` es llegeix i s'escriu dins del mutex. Els setters van per `queueEvent` al fil GL, així que avui les lectures del frame són al mateix fil. |
| 25 | Render continu | [`MainActivity.java#L176`](app/src/main/java/com/mongoia/app/MainActivity.java#L176) | `RENDERMODE_CONTINUOUSLY` sempre actiu (consum de bateria; assumit pel disseny). **✅ resolt (decisió documentada):** la figura es mou sempre (`uTime`, `dt` real), així que no es pot passar a `RENDERMODE_WHEN_DIRTY` sense congelar l'animació; el fil GL només dibuixa amb l'activitat en primer pla (`onPause`→`surface.onPause()`, `onResume`→`surface.onResume()`), així que no es renderitza en segon pla ni amb la pantalla apagada. Comentari a `MainActivity` + README. |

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

1. ✅ ~~🔴 Bug 1 (assistent des del pany de bloqueig)~~ — fet a la v2.4.28.
2. ✅ ~~🔴 Bug 2 (`noteSelfBack()` a `press_key`)~~ — fet a la v2.4.29.
3. ✅ ~~🔴 Bug 3 (idioma TTS segons Settings)~~ — fet a la v2.4.30.
4. ✅ ~~🟠 Bug 4 (emojis: `offsetByCodePoints` + iteració per codepoints)~~ — fet a la v2.4.31.
5. ✅ ~~🟠 Bug 6 (bloqueig d'IPs privades a `downloadImage`)~~ — fet a la v2.4.32; ✅ ~~🟠 Bug 5 (https o network config)~~ — fet a la v2.4.33.
6. ✅ ~~Resta segons disponibilitat~~ — tots els punts 7–25 resolts entre les v2.4.34 i la v2.4.50 (vegeu el *Registre de correccions*).

> Nota: segons `.github/copilot-instructions.md`, qualsevol canvi de codi requereix pujar `appVersionName` (patch) abans de compilar: el proper canvi serà `2.4.51`.

---

## Registre de correccions

| # bug | Data | Versió | Canvi |
|---|---|---|---|
| 1 | 2027-01-01 | 2.4.28 | `MongoVoiceInteractionService.onLaunchVoiceAssistFromKeyguard()` llança `MainActivity` amb `ACTION_ASSIST` + `FLAG_ACTIVITY_NEW_TASK`; `MainActivity.handleAssistIntent()` afegeix `FLAG_SHOW_WHEN_LOCKED \| FLAG_TURN_SCREEN_ON` per sota d'API 27; README actualitzat |
| 2 | 2027-01-01 | 2.4.29 | `PhoneTools.pressKey()` crida `MongoAccessibilityService.noteSelfBack()` abans de `performGlobalAction(GLOBAL_ACTION_BACK)` (un `press_key("back")` propi ja no es pren pel gest d'usuari «conversa nova»); README actualitzat |
| 3 | 2027-01-01 | 2.4.30 | El `Locale` del `TextToSpeech` surt de la preferència `lang` (`speechLocale` + `applyTtsLanguage`: locale exacte → idioma sol → castellà per al català → default del motor) en lloc de `ca-ES`/`es-ES` fixos; README actualitzat |
| 4 | 2027-01-01 | 2.4.31 | `press_key(delete)` talla per code point (`offsetByCodePoints`) i `typeViaKeyboard()` recorre el text per code points amb pàgina d'emoji (`EMOJI_PAGE_LABELS`) com a darrer recurs; README actualitzat |
| 6 | 2027-01-01 | 2.4.32 | `downloadImage()` valida cada salt de redirecció (màx. 5) i només permet `http`/`https` amb hosts que resolguin a adreces públiques (`isPublicAddress`: privades, loopback, link-local, CGNAT, multicast, IPv6 local i IPv4-mapped); README actualitzat |
| 5 | 2027-01-01 | 2.4.33 | Les imatges només per `https://`: `downloadImage()` refusa `http://` amb un missatge explícit (el manifest bloqueja el cleartext) i `analyze_image`/`show_image` anuncien «https:// URL»; README actualitzat |
| 7 | 2027-01-01 | 2.4.34 | `AssistContext.reset()` a cada invocació (sessió i `handleAssistIntent`, amb `EXTRA_ALREADY_STORED` per al camí sessió → activitat), caducitat de 2 min a `takeDescription()` i captura inclosa només si el fitxer existeix; README actualitzat |
| 8 | 2027-01-01 | 2.4.35 | `AudioScope.start()`/`stop()` sincronitzats (el `Visualizer` no es pot alliberar dues vegades ni quedar alliberat però no-null) i `release()` de la instància local si `start()` falla a mig camí |
| 9 | 2027-01-01 | 2.4.36 | `SecretStore` amb memòria cau de la clau (`cached`/`loaded`), `warmUp()` en un fil de fons des de `onCreate` i `DeepSeekClient.ask()` llegint la clau dins del fil del xat; README actualitzat |
| 10 | 2027-01-01 | 2.4.37 | `max_tool_rounds` limitat a `MAX_TOOL_ROUNDS = 100` (`parseToolRounds`, també retallat en desar a Settings); README actualitzat |
| 11 | 2027-01-01 | 2.4.38 | `readUpTo()` llança `ImageTooLargeException` (en lloc de `null`) i `loadImage()` el tradueix a «the image is too large (max 32 MiB)» per a URL, `file://` i `content://`; README actualitzat |
| 12 | 2027-01-01 | 2.4.39 | `trimLog()` retalla el log a `MAX_LOG_CHARS = 20000` (tallant en un salt de línia, ajustant `streamStart`) i el *partial* es re-renderitza com a molt cada `STREAM_RENDER_MS = 120 ms` amb `streamRenderFlush`/`resetStreamRender()`; README actualitzat |
| 13 | 2027-01-01 | 2.4.40 | `Sessions.normalizedSpan()` amb mapa d'índexs que creix a demanda (`Arrays.copyOf`) i sense retalls: el snippet de `search_sessions` surt a la posició correcta encara que un caràcter normalitzi a 3+ caràcters |
| 14 | 2027-01-01 | 2.4.41 | `fetchLocation()` llegeix la ubicació al fil `mongoia-location` (CompletableFuture) i `DeepSeekClient.ask()` accepta un `Supplier<String>` resolt al fil del xat amb espera màxima de 400 ms; README actualitzat |
| 15 | 2027-01-01 | 2.4.42 | `onRequestPermissionsResult(REQ_AUDIO)` inicia la gravació quan el permís de micròfon s'atorga encara que el gest s'hagi perdut amb el diàleg; camp `fingerDown` eliminat; README actualitzat |
| 16 | 2027-01-01 | 2.4.43 | `mergeWithTypedText()`: la dictació s'afegeix al text que l'usuari ja havia escrit en lloc de sobreescriure'l, i no s'envia sol; README actualitzat |
| 17 | 2027-01-01 | 2.4.44 | `DeepSeekClient.commitFailedTurn()`: el torn (reminder + pregunta) es desa a la sessió encara que falti la clau o la petició falli; README actualitzat |
| 18 | 2027-01-01 | 2.4.45 | `MongoVoiceInteractionSession`: les dades d'assist que arriben després del timeout de 400 ms es publiquen igualment a `AssistContext` (`lateOrLaunch`/`publish`), el `Bitmap` de la captura es recicla i `AssistContext.store()` conserva la captura ja desada; README actualitzat |
| 19 | 2027-01-01 | 2.4.46 | `Sessions.freeId()`: l'id de sessió (nom del fitxer) s'incrementa mentre existeixi `<id>.json` i `commit()` passa a ser `synchronized`; README actualitzat |
| 20 | 2027-01-01 | 2.4.47 | `Sessions.prune()` ordena pel camp `updated` desat dins de cada fitxer (`updatedOf()`, només el cap del fitxer) en lloc de `lastModified`; README actualitzat |
| 21 | 2027-01-01 | 2.4.48 | `PhoneTools.accessibilityService()`: espera màxima 1,5 s com abans, però després d'una espera fallida no torna a esperar durant 60 s (cooldown) fins que el servei connecta; README actualitzat |
| 22 | 2027-01-01 | 2.4.49 | `tapImeKey()` retorna `KEY_NONE`/`KEY_NODE`/`KEY_POSITION`; el *fallback* de posició exigeix una finestra IME alta (≥20% de la pantalla) a més d'ampla i no es repeteix en els reintents; README actualitzat |
| 23 | 2027-01-01 | — (README) | README: «three `strings.xml`» → set locales, context del missatge `[time: HH:mm | origin: …] [mode: …]` amb la data i la ubicació a `latest_reminder`, i 76 → 77 claus per idioma; sense canvi de codi |
| 24 | 2027-01-01 | 2.4.50 | `renderer.c`: `speaking` passa a `volatile` (com `thinking`/`listening`); `speakingActive` ja era `volatile` i `level` queda dins d'`audioLock` |
| 25 | 2027-01-01 | — (comentari + README) | Render continu mantingut com a decisió de disseny: la figura es mou sempre i el fil GL només dibuixa amb l'activitat en primer pla (`surface.onPause/onResume`); documentat al codi i al README |
| — | 2027-01-01 | 2.4.51 | Nova opció: **nom de l'assistent** a Settings (`assistant_name`, per defecte `MongoIA, Mongo`, separats per comes) → `DeepSeekClient.nameRule()` ho posa al system prompt; etiqueta nova `settings_assistant_name` als 7 idiomes (78 claus) |
| — | 2027-01-01 | 2.4.52 | **Bateria de tests unitaris JVM** (JUnit 4 + `org.json`): 6 classes, 97 tests (`MarkdownTest`, `DeepSeekClientTest`, `SessionsTest`, `PhoneToolsTest`, `AudioScopeTest`, `SpeechLangTest`); helpers purs passats a package-private i extrets a `SpeechLang`/`nameRuleFor`/`parseAssistantNames`/`languageRuleFor`/`latestReminderFor`/`freeId(File, long)`; README amb la secció *Tests* |
| — | 2027-01-02 | 2.4.52 | **Tests instrumentats** (`app/src/androidTest`, AndroidX Test + `AndroidJUnitRunner`): 6 classes — `SecretStoreTest`, `SessionsStoreTest`, `ProtectedAppsTest`, `MarkdownRenderTest`, `ToolChatTest`, `PhoneToolsInstrumentedTest`; `android.useAndroidX=true` a `gradle.properties`; README amb la secció *Instrumented tests* |
| — | 2027-01-02 | 2.4.52 | **Execució dels tests instrumentats al Redmi (Android 14): 65 tests, 65 OK** (`am instrument`, 0,9 s). Nota: MIUI bloqueja la *primera* instal·lació d'un paquet nou per adb (`INSTALL_FAILED_USER_RESTRICTED`) i cal instal·lar el `app-debug-androidTest.apk` a mà un cop (copiat a `/sdcard/Download`); després `adb install -r` ja funciona. Es va corregir una expectativa del test `ToolChatTest.timerShowsTheDuration` (90 s es mostren com «90 s»; el llindar de `ToolChat.duration` és `> 90`, així que s'afegí el cas de 91 s → «1 min 31 s») |
| — | 2027-01-02 | 2.4.53 | **Temporitzador/despertador no es posaven** (l'app ensenyava el diàleg de tria d'aplicació, buit): amb dos rellotges instal·lats (MIUI `com.android.deskclock` + Google Clock) l'intent implícit `SET_TIMER`/`SET_ALARM` té dos gestors i cap per defecte, i Android respon amb el seu *chooser* (buit a MIUI). `PhoneTools.clockIntent()` resol el component explícit (manté el gestor per defecte de l'usuari, si no tria el rellotge de la ROM) i el manifest declara `com.android.alarm.permission.SET_ALARM` (el permís que exigeix `HandleSetAlarmActivity`, de nivell *normal*) i `<queries>` per `SET_TIMER`/`SET_ALARM`. Verificat al Redmi: `set_timer` → «Timer started: 2 seconds» amb `START … cmp=com.android.deskclock/.HandleSetAlarmActivity` i sense *chooser*; 2 tests instrumentats nous (67 en total, tots OK) |
| — | 2027-01-02 | 2.4.54 | **El fons dels textos del xat no es tornava transparent** en creuar la banda de l'ona: el *fade* només canviava el color de les lletres (`FadeSpan`) i el `BackgroundColorSpan` del codi (codi en línia i blocs) quedava a alpha 255. Nou `FadeBgSpan` (`extends BackgroundColorSpan`) que dibuixa el `bgColor` amb l'alpha de la seva línia (`updateDrawState`), usat per `Markdown`; `applyTextFade()` li posa l'alpha de la línia (la més desvaïda si un bloc n'ocupa diverses) i el recupera en sortir de la banda. Tests: `MarkdownRenderTest.codeBackgroundFadesWithItsLine` (instrumentat) i `MarkdownTest.fadeBgSpanScalesItsAlpha` (JVM) → 98 JVM + 68 instrumentats OK |
| — | 2027-01-02 | 2.4.55 | **La veu sintetitzada (TTS) dibuixava una forma diferent de la veu gravada**: el TTS enviava l'espectre real de 40 bandes (FFT d'`AudioScope`); amb el mapatge 90 Hz–450 Hz–11 kHz la veu quedava en dos *bolbs* a l'esquerra (fonamental i F1, per sota de ~700 Hz) i plana a la dreta (per sobre de ~3 kHz), mentre el micròfon dibuixa un perfil gaussià centrat. Ara `AudioScope` continua fent la FFT però només n'extreu el **nivell** (mitjana comprimida de les bandes) i l'envia per `setRecording`, com el micròfon, així que el renderer dibuixa el mateix perfil centrat per a totes dues veus; `AudioScope.stop()` posa el nivell a 0 (no queda el gruix/brillantor de l'últim nivell) i s'elimina el camí `setSpectrum`/`nativeSetSpectrum`. README actualitzat |
| — | 2027-01-02 | 2.5.0 | **Nova eina `ask_user` (l'LLM pot preguntar a l'usuari)**: `ask_user(question, options?, multiple?)` mostra una finestra sobre el xat amb la pregunta i un element per opció — **botons** per a tria única (un toc respon) o **caselles** + *Respon* quan `multiple=true`; sense `options`, un camp de text per escriure la resposta. El fil d'eines espera un `CompletableFuture` mentre el fil d'UI mostra el diàleg (`MainActivity.showQuestionOverlay`/`askUser`, via `PhoneTools.QuestionListener`, com l'`ImagePreviewListener`); *Enrere*/*Cancel·lar*, una altra finestra que el reemplaci o `onDestroy` el completen amb `null`. El resultat per al model és `User's answer: …` o que l'usuari no ha respost; `askOptions()` treu espais i duplicats i `askUserResult()` formatja la resposta. `ToolChat` (`tc_ask_user`/`tc_ask_user_q`), descripció de `search_tool`, prompt del sistema i 5 claus noves als 7 idiomes (83 per idioma); tests JVM d'`askOptions`/`askUserResult` i instrumentat de `ToolChat` |
| — | 2027-01-02 | 2.6.0 | **Llista de tasques pendents per a l'LLM**: dues eines noves — `set_todo_list(tasks[])` crea/reemplaça la llista i `update_todo_list(done?, undone?, remove?, add?, clear?)` la modifica (índexs 1-based de la llista abans de la crida; `add` al final; `clear` buida, combinable amb `add`); totes dues retornen la llista numerada (`1. [x] …` / `1. [ ] …`) o l'avís que índexs inexistents s'han ignorat. Estat a `PhoneTools.TODOS` (sota `TODO_LOCK`, màxim 20 tasques, sense duplicats) desat en JSON a les preferències `mongoia` (`todo_tasks`) i carregat un cop per procés; `PhoneTools.TodoListener` → `MainActivity.showTodoList` dibuixa un panell (targeta arrodonida amb títol `todo_title`, comptador `fet/total` i una línia per tasca: ☐ blanca / ☑ grisa ratllada) **just a sobre de la caixa d'entrada**, dins d'una barra inferior nova (`bottomBar`), amagat si la llista és buida i seguint la visibilitat del xat (`setChatVisible`), amb el padding inferior del xat ampliat per l'alçada del panell (`updateChatBottomPad`). `ToolChat` (`tc_set_todo_list`/`tc_update_todo_list`), descripció de `search_tool`, prompt del sistema i 3 claus noves als 7 idiomes (86 per idioma); 8 tests JVM nous a `PhoneToolsTest` i 1 d'instrumentat a `ToolChatTest`; README amb la secció *Pending task list* |
| — | 2027-01-02 | 2.7.0 | **Botó per amagar la llista de tasques i espai real per al xat**: la capçalera del panell porta un botó compacte (`compactButton`, `todo_hide`/`todo_show`) que **encongeix el panell a una sola línia** (títol, comptador i botó) i el torna a desplegar; l'estat `todoCollapsed` es conserva entre actualitzacions de la llista i es reinicia quan la llista queda buida (`renderTodoPanel`). A més, el panell deixa de ser una sobreposició: `root` conté una columna vertical amb el xat (`textBox`, pes 1) a sobre i la barra inferior (`bottomBar` = panell + fila d'entrada) a sota, de manera que el xat **acaba just a sobre de la llista** i recupera tota l'alçada quan la llista desapareix o s'amaga; el padding inferior del xat passa de 88 dp a 8 dp i s'elimina `updateChatBottomPad()`. Claus noves `todo_hide`/`todo_show` als 7 idiomes (88 per idioma); README actualitzat |
| — | 2027-01-02 | 2.8.0 | **La sessió es manté entre reinicis i actualitzacions; només «Back» comença una sessió nova**: `Sessions` desa la sessió en ús a les preferències (`active_session`) a cada `commit()`, a `applyPendingResume()` (després de `read_session`) i a `delete()` de l'activa (buida); `Sessions.resumeLast(ctx)` la recupera en arrencar (si no hi ha id desat, la sessió més recent del disc) i `MainActivity.restoreChatLog()` torna a pintar el xat (preguntes en groc, respostes amb Markdown) i el desplaça a l'última línia quan es mostra el xat (`scrollToBottomOnShow`). `DeepSeekClient.resetHistory(ctx)` → `Sessions.reset(ctx)` desa el marcador buit perquè un reinici just després de «Back» mantingui la conversa nova; `forgetActive()` és el ganxo de test. 4 tests instrumentats nous a `SessionsStoreTest`; README actualitzat |
| — | 2027-01-02 | 2.9.0 | **Panell de tasques: icona d'ull i caselles interactives**: el botó *Amagar*/*Mostrar* passa a ser una `ImageButton` amb els vectors `ic_eye_open` / `ic_eye_closed` (i les claus `todo_hide`/`todo_show` queden com a `contentDescription`); s'elimina `compactButton`. Les tasques es dibuixen amb un `CheckBox` per línia (`styleTodoCheck`: feta = grisa, ratllada i casella grisa; pendent = blanca i casella blava) i l'usuari les pot marcar o desmarcar: `PhoneTools.setTodoDone(ctx, index, done)` actualitza `TODOS` (índex 1-based), desa a preferències i notifica la UI igual que les eines, així el model veu els canvis a la propera crida; el listener fa el re-render amb `todoPanel.post` perquè no passi dins del callback de la casella que es reemplaça. 2 tests JVM nous a `PhoneToolsTest` (`setTodoDone`); README actualitzat |
| — | 2027-01-02 | 2.10.0 | **Nova eina `show_formula`: fórmules complexes dibuixades al xat, en local (sense xarxa)**: `Formula.java` amb un subconjunt de LaTeX — `\frac`, `\sqrt`/`\sqrt[n]`, `^`/`_`/`'`, gregues (minúscules en cursiva), símbols habituals (`\times`, `\leq`, `\sum`, `\int`, fletxes…), funcions (`\sin`, `\log`), `\text`/`\mathrm`/`\mathbb`, `\left…\right` escalats a l'alçada del contingut i entorns `matrix`/`pmatrix`/`bmatrix`/`vmatrix`/`Bmatrix`; les ordres desconegudes es dibuixen pel nom. Parser pur (`Formula.parse`, nodes `Row/Text/Space/Frac/Sqrt/Scripts/Delim/Matrix`) + `Painter` que mesura i dibuixa caixes amb `android.graphics` (tipus de lletra serif, barra de fracció, path del radical, delimitadors escalats, graella de matrius); `Formula.render()` redueix la mida fins que cap a l'amplada/alçada del xat. Eina `show_formula(latex)` al catàleg (`MAX_FORMULA_CHARS = 600`), `PhoneTools.FormulaListener` → `MainActivity.showFormula`/`appendFormula` (bitmap centrat amb `FadeImageSpan` + `ClickableSpan`, PNG desat a `cacheDir/shown` amb fons fosc per obrir-lo al visor). `ToolChat` (`tc_show_formula`), descripció de `search_tool`, prompt del sistema i clau nova als 7 idiomes (89 per idioma); `FormulaTest` (11 tests JVM del parser) i `FormulaRenderTest` (4 tests instrumentats que comproven píxels dibuixats, reducció de mida i errors); README amb la secció *Formulas* |
| — | 2027-01-02 | 2.11.0 | **L'usuari no pot modificar la llista de tasques; la llista viatja a cada missatge**: les caselles del panell tornen a ser de només lectura (`setEnabled(false)`), sense listener ni `PhoneTools.setTodoDone` (eliminat): només l'LLM canvia la llista amb `update_todo_list`. `PhoneTools.pendingTasksInline(ctx)` dona la llista en una línia (`1. [ ] A; 2. [x] B`) i `DeepSeekClient.userMeta()` l'afegeix a la meta del missatge d'usuari com a `[pending tasks: … — the user cannot change this list, only you do (update_todo_list): mark every task that is already done, add or remove tasks, and clear the list when nothing is pending]`, just després del `latest_reminder`; **no** dins del `latest_reminder` perquè el seu contingut ha de mantenir el format estricte `<date>,<weekday>,<location>,<platform>,<language>` (l'API respon 400 si no). Així, si el model s'oblida de tancar una tasca, el missatge següent li torna a mostrar la llista i el recorda de marcar-la o netejar-la (també després de retallar l'historial o reiniciar l'app, perquè la llista és a les preferències). Prompt del sistema actualitzat; tests: `pendingTasksInline` a `PhoneToolsTest` i `userMeta` (3) a `DeepSeekClientTest`; README actualitzat |
| — | 2027-01-02 | 2.12.0 | **Les llistes TODO són per sessió (no surten de la seva conversa)**: la llista deixa de viure a `PhoneTools.TODOS` i a la preferència global `todo_tasks` i passa a `Sessions.Session.todo` (JSON `[{"text":…,"done":…}]`), desat **dins del fitxer de la sessió** (camp `"todo"`): cada canvi crida `Sessions.saveActive(ctx)` (reescriu el fitxer si ja té id, sense tocar les dates; si encara no en té, el següent `commit()` l'hi inclou). Una sessió nova (*Back* → `Sessions.reset`) comença sense tasques i el panell es buida (`PhoneTools.syncTodoList()` des de `resetHistory`, des de `MainActivity.onCreate` després de `resumeLast`, després d'`applyPendingResume` a `DeepSeekClient` i en esborrar la sessió activa a `delete_session`); reprendre una sessió amb `read_session` en mostra la seva pròpia llista i esborrar-la n'esborra les tasques; el tag `[pending tasks: …]` només porta les tasques de la sessió en ús. Eliminats `ensureTodosLoaded`/`parseTodoJson`/`todoJson` i `syncTodoList(Context)` → `syncTodoList()`. Tests: `aNewSessionStartsWithoutTasks` a `PhoneToolsTest` (amb `@Before Sessions.reset()`), i 2 d'instrumentats a `SessionsStoreTest` (la llista es desa amb la sessió i es recupera en reprendre-la; una sessió nova no en té i la vella la conserva); README actualitzat |
| — | 2027-01-02 | 2.13.0 | **Eines de fitxers: `write_file` i `show_file` (arxius oferts al xat)**: `write_file(path, content, append?)` escriu text UTF-8 (màx. 200 000 caràcters): ruta relativa (o `~`) → `Download/MongoIA/…` a l'emmagatzematge compartit, `/sdcard/…` reescrit a l'extern primari; a Android 10+ els fitxers no multimèdia es desen via `MediaStore.Downloads`/`MediaStore.Files` per nom + `RELATIVE_PATH` (respecta `append` rellegint els bytes i informa del nom real); carpetes de l'app → escriptura directa; `filePathFor()` pur (rebutja `..` en rutes relatives). `show_file(path)` copia el fitxer a `cacheDir/shared` (màx. 16 MiB, 30 últims) i el serveix amb el nou `SharedFileProvider` (`com.mongoia.app.files`, `exported=false`, `grantUriPermissions=true`, MIME per extensió); `MainActivity.appendFileCard()` el pinta al xat amb la **icona** (`ic_file` vector tintat, `FadeImageSpan`) i el **nom en blau negreta**, clicables → `openFileWithChooser()` amb `Intent.createChooser(ACTION_VIEW)` + `FLAG_GRANT_READ_URI_PERMISSION` (diàleg del sistema per triar aplicació) i `file_open_failed` si cap pot obrir-lo. `PhoneTools.FileShareListener` (set/clear a `onCreate`/`onDestroy`), `ToolChat` (`tc_write_file`/`tc_show_file`), descripció de `search_tool`, prompt del sistema i 3 claus noves als 7 idiomes (92 per idioma); tests: 4 JVM nous a `PhoneToolsTest` (`filePathFor` relatiu, absolut/`/sdcard`, `..` refusat, MIME desconegut) i 2 d'instrumentats a `PhoneToolsInstrumentedTest` (escriure+afegir al Download real i oferir-lo llegint-lo pel provider; fitxer inexistent); README amb la secció *Files* |
| — | 2027-01-02 | 2.13.1 | **Tests que faltaven de les eines de fitxers**: `MainActivity.fileChooserIntent()` extret (static, package-private) per poder comprovar l'intent del diàleg del sistema. JVM (`PhoneToolsTest`): `writeFile` valida la ruta i la mida abans de tocar el disc (sense ruta, `..`, massa llarg) i `showFile` exigeix el xat, una ruta vàlida i el fitxer. Instrumentats (`PhoneToolsInstrumentedTest`): `write_file` dins la carpeta de l'app (crear, afegir, reescriure i carpeta refusada), `show_file` d'un `.pdf` (MIME `application/pdf` pel provider i bytes correctes), fitxer de més de 16 MiB refusat, `getType` del provider `text/plain` al test del Download, i l'intent del chooser (`ACTION_CHOOSER` amb títol, `ACTION_VIEW` amb `data`/`type`, `FLAG_GRANT_READ_URI_PERMISSION` al chooser i a l'intent intern, `*/*` quan el MIME és desconegut) |
| — | 2027-01-02 | 2.13.2 | **El panell de tasques torna a ser compacte**: les files tornen al text amb glif `☐`/`☑` de la primera versió (TextView 15 sp, `☐` blanc / `☑` gris `#777777` ratllat, padding 3 dp) en lloc del `CheckBox` (massa alt); s'elimina `styleTodoCheck`. Targeta amb padding 14×6 dp i icona d'ull a 28 dp. README actualitzat |
| — | 2027-01-02 | 2.14.0 | **El fitxer ofert al xat es veu com una icona d'explorador de fitxers**: `appendFileCard` dibuixa la icona del tipus en una línia (44 dp, `FadeImageSpan`), centrada, i el **nom amb extensió a sota** (centrat amb `AlignmentSpan`, negreta, 0,85×, `#BFD8FF`), amb tota la fitxa clicable (`ClickableSpan` de la icona fins al nom). **Icona i color adequats per extensió** amb el nou `FileTypes` (`kindOf`/`iconOf`/`colorOf`): PDF (`ic_file_pdf`, vermell `#EF5350`), imatge (`ic_file_image`, verd), àudio (`ic_file_audio`, lila), vídeo (`ic_file_video`, taronja), text/md (`ic_file_text`, blau de l'app), document (`ic_file_doc`, blau), full de càlcul/csv (`ic_file_sheet`, verd), presentació (`ic_file_slides`, taronja), arxiu comprimit (`ic_file_archive`, ambre), codi (`ic_file_code`, turquesa) i `ic_file` gris-blau per a la resta; 10 vectors nous a `res/drawable`. `FileTypesTest` (3 tests JVM: extensions, desconegudes/sense extensió, i que cada tipus té icona i color propis). README actualitzat |
| — | 2027-01-02 | 2.14.1 | **Icones preses dels Material Design Icons oficials (baixades d'Internet)**: els `pathData` fets de memòria es reemplacen pels oficials de `@material-design-icons/svg` (Apache 2.0): `insert_drive_file`, `picture_as_pdf`, `image`, `audiotrack`, `videocam`, `article`, `description`, `table_chart`, `slideshow`, `folder_zip` (arxius comprimits, abans una carpeta genèrica), `code`, i també `visibility`/`visibility_off` per als ulls del panell de tasques; cada drawable porta l'origen al comentari del capçal. Nou test instrumentat `FileIconsRenderTest`: infla cada icona de `FileTypes.Kind` (i els dos ulls), la pinta en un bitmap i comprova que hi ha píxels — un `pathData` trencat fallaria en temps d'execució i ara falla al test |
| — | 2027-01-02 | 2.15.0 | **Botó d'stop per tallar la resposta de l'LLM**: la fletxa blava de la caixa de text es converteix en un **quadrat vermell** (`ic_stop`, `#EF5350`, `stop_answer` als 7 idiomes) mentre la resposta és en curs (`setStopIcon(true)` a `send()`, retorn a la fletxa a `onResult`/`onError`, `stopResponse()` i `startNewSession`). En prémer'l, `stopResponse()`: apuja `requestGen` (descarta els callbacks), crida `DeepSeekClient.cancel()` (que marca el `AtomicBoolean` de la petició i fa `disconnect()` de la connexió SSE activa; `streamRound` llança `CancelledException` amb el text parcial, també quan el `readLine` falla per la desconnexió), atura la veu (`resetSpeech`) i deixa a pantalla el que ja s'havia transmès; `commitCancelledTurn()` desa a la sessió la pregunta, el tràfic d'eines fet fins aleshores i la resposta parcial (sense `onError`/`onResult`). El botó també cancel·la la petició en curs en començar una sessió nova. `FileIconsRenderTest.theStopSquareDraws`; README actualitzat |
| — | 2027-01-02 | 2.15.1 | **`show_image`/`analyze_image` amb `latest=screenshot` podien mostrar una captura antiga**: només es consultava MediaStore (`DATE_ADDED DESC`), però una captura feta un moment abans encara no hi és indexada (MIUI triga segons) i la captura de la invocació de l'assistent (`cacheDir/assist_screenshot.png`) no hi és mai; resultat: guanyava una captura vella. Ara `PhoneTools.latestImage(ctx, kind)` tria la **més recent per temps real** entre la captura de l'assistent, els fitxers de les carpetes de captures (`Pictures/Screenshots`, `DCIM/Screenshots`, `Screenshots`) i MediaStore (`DATE_ADDED` s × 1000); `photo` no agafa mai una captura i `any` combina tot. `loadImage` conserva el nom real (`LocalImage.name`). A més, `accessibility_action(screenshot)` espera el fitxer (`waitForNewScreenshot`, ~2,4 s) i retorna el seu camí/URI exacte perquè el model el passi a `analyze_image`/`show_image`; descripcions de les eines actualitzades. Tests: `screenshotAndImageNamesAreRecognised` (JVM) i `latestScreenshotPrefersTheAssistantScreenshotWhenItIsNewest` (instrumentat); README actualitzat |
| — | 2027-01-02 | 2.15.2 | **Tocar per parlar calla el TTS i no continua parlant**: `startRecording()` (gest de mantenir premut) i `handleAssistIntent()` (invocació com a assistent) criden `silenceSpeechForUser()` → `speechSuppressed = true` + `resetSpeech()` (atura el `TextToSpeech`, buida la cua i apaga la veu); mentre el flag és actiu, `feedSpeech()`, `drainSpeech()` i `speakSentence()` descarten la resta de la resposta que s'està transmetent. El flag es neteja a `send()` perquè la resposta a la nova pregunta sí que es torni a llegir |
| — | 2027-01-02 | 2.15.3 | **Un test per cada tool call**: nou `ToolCallsTest` (JVM, 30 tests) amb una prova per a cada eina que no necessita `Context` (validació d'arguments, gating d'opcions — `ACCESSIBILITY option is DISABLED`, `NOTIFICATION ACCESS option is DISABLED` — i listeners de `show_formula`/`ask_user`/`show_file`) i `everyToolCallInTheCatalogHasATest()`, que compara `PhoneTools.toolNames()` (nou helper) amb les eines cobertes (les 29 d'aquí + les 11 de `ToolCallsInstrumentedTest`) i falla si s'afegeix una eina sense test; nou `ToolCallsInstrumentedTest` (22 tests al dispositiu) amb una prova per a cada eina que necessita el telèfon: `RecordingContext` (un `ContextWrapper` que enregistra els `Intent` en lloc d'obrir pantalles) per a `open_url`, `dial_number`, `send_sms`, `navigate_to`, `set_timer`, `set_alarm`, `open_settings`, `open_camera`, `open_app`, i proves reals per a `list_apps`, `find_app`, `set_volume` (manté el nivell actual i el restaura), `toggle_flashlight`, `media_control`, `set_brightness`, `get_device_status`, `app_background`, `list_sessions`, `read_session`, `delete_session`, `search_sessions` i `show_image` (PNG real a cacheDir + listener). Total: 166 tests JVM OK; suite instrumentada executada al Redmi (Android 14): **112 tests OK** (22 de nous) |
