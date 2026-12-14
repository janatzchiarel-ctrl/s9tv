# S9 TV – context complet al proiectului (pentru Claude Code)

> Acest fișier a fost scris de Claude (în aplicația Claude, pe telefonul utilizatorului) ca să predea tot proiectul către Claude Code de pe PC. Citește-l integral înainte de orice acțiune.

## Cine e utilizatorul și cum lucrăm

- **Ioan** (Sighișoara, România). Vorbește cu el **în română**.
- Tehnic: face reparații electronice (SMD/BGA), lucrează în IT support. Explică direct, fără fluff.
- Vrea **un proiect bine planificat**, nu versiuni mărunte una după alta. Strânge modificările și livrează versiuni consolidate, testate.
- Telefonul zilnic: **Galaxy S10** (One UI, fără root) – folosit pentru teste.
- Ținta: **Galaxy S9+ (Exynos 9810, probabil SM-G965F)**, ecran spart, folosit doar ca TV box. Utilizatorul acceptă orice risc (wipe, deblocare bootloader, flash) pe S9+.
- Are o telecomandă Bluetooth cu buton de microfon. Are și un Fire TV Stick 4K pe care a făcut deja un launcher custom numit **„Acasa”** (fork de Homestead), tot cu Claude Code, pe acest PC. Vrea ca S9 TV să arate și să se comporte ca acel launcher → **întreabă-l unde e proiectul Acasa pe PC** și preia stilul (culori, animații, focus, comportament telecomandă).

## Scopul

Transformă S9+ într-un **TV box** care să nu pară telefon sau Samsung DeX:

- Imagine pe TV prin USB-C → HDMI (adaptor cu încărcare PD, compatibil DeX).
- **Arhitectură aleasă: hibrid.** Samsung DeX e folosit doar ca „motor” (ecran extern separat, rezoluție nativă 16:9, sunet pe HDMI, driver stabil). **Toată interfața e a noastră**, în stil Fire OS / Android TV. Tot ce ține de DeX stă într-o singură clasă adaptor (`DexAdapter.java`) ca să putem trece ulterior pe alt motor (desktop mode AOSP / ROM custom) fără să rescriem aplicația.
- De ce nu ROM custom acum: HDMI pe LineageOS pentru S9+ e nesigur (rapoarte de pâlpâire/nefuncționare). Stock One UI + Magisk are HDMI garantat.
- **Fără HDMI-CEC** (DisplayPort alt-mode nu are CEC; utilizatorul acceptă 2 telecomenzi). Idee pentru viitor, doar dacă cere: ESP32 pe pinul 13 HDMI ca punte CEC → BT HID.

### Ecranul principal (cerut explicit de utilizator)
- Stil Fire OS: fundal închis, dale mari 16:9, focus clar (mărire + contur alb).
- **Doar 3 dale:** YouTube (prioritate SmartTube `com.teamsmart.videomanager.tv` → YouTube TV → YouTube), **Stremio** (`com.stremio.one`), **Toate aplicațiile**.
- **Sus în colțul din dreapta: ceasul și rotița de setări.** Nimic altceva.
- Nicio urmă vizibilă de DeX (taskbar, ferestre, bare de titlu).

## Starea codului

Repo: `https://github.com/janatzchiarel-ctrl/s9tv`

Structură: codul e în folderul `s9tv/` (versionat normal; zip-urile vechi au fost șterse pe 2026-12-14 – atenție, `s9tv.zip` din repo era o versiune veche, cea completă era `s9tv (1).zip`).
- Workflow-ul `.github/workflows/build.yml` compilează la fiecare push și încarcă APK-ul ca **artifact**. **Release** (`build-<run_number>`) se publică doar manual: Actions → Build S9 TV → Run workflow → bifă „release” (versiuni consolidate).
- Repo local pe PC: `C:\Users\HP\Documents\s9tv`.

### Build
- Fără Gradle. `build.sh` folosește direct: `aapt2` (resurse) → `javac -source 8 -target 8 -bootclasspath android.jar` → `d8` → `zipalign` → `apksigner`.
- `minSdk 26`, `targetSdk 34`. Java pur, **fără AndroidX/biblioteci**, UI construit din cod.
- Semnare: `s9tv/keystore.jks`, alias `s9tv`, parola `s9tvtest` (cheie de test; păstreaz-o ca update-urile să se instaleze peste).
- Variabile utile: `ANDROID_HOME`, sau `AAPT2`, `D8`, `ANDROID_JAR` explicite; `SKIP_DEX=1` oprește înainte de dex (doar verificare compilare).
- Pe Windows (testat 2026-12-14, merge): din Git Bash `ANDROID_HOME="$LOCALAPPDATA/Android/Sdk" bash s9tv/build.sh` (build-tools 36.1.0, android-34, JDK 25). Scriptul găsește singur `.exe/.bat` și folosește `jar` dacă lipsește `zip`. adb e instalat prin winget (platform-tools).
- Evită lambda-urile Java (s-a lucrat cu un android.jar fără `LambdaMetafactory`; clase anonime merg peste tot).

### Fișiere (package `ro.ioan.s9tv`)
| Fișier | Rol |
|---|---|
| `MainActivity` | Ecranul principal Fire-OS: 3 dale + ceas + rotiță. HOME + LAUNCHER + LEANBACK_LAUNCHER. Back/Home → focus pe prima dală. MENU → setări. |
| `AllAppsActivity` | Grila cu toate aplicațiile; OK = deschide, ține OK/MENU = opțiuni (info, dezinstalare). |
| `SettingsActivity` | Setări TV: mărime dale, format oră, ecran aprins, imersiv; secțiuni Telecomandă și Microfon (serviciu, permisiune, asistent implicit, limbă dictare ro/en/de, Enter automat, învățare buton mic, test taste, câmp test); scurtături la setările Android. |
| `RemoteActivity` | „Butoane telecomandă”: învață orice buton și îi atribuie o acțiune (Home, Înapoi, Recente, media, volum, dictare, deschide aplicație, blocare etc.). |
| `VoiceKeyService` | AccessibilityService cu `flagRequestFilterKeyEvents`: prinde tastele înaintea sistemului (Home, SEARCH/ASSIST → fără Bixby), aplică remaparea, face dictare cu `SpeechRecognizer` și scrie textul în câmpul focusat (ACTION_SET_TEXT / paste). Bulă overlay `TYPE_ACCESSIBILITY_OVERLAY`. |
| `KeyActions` | Lista de acțiuni și execuția lor (global actions, media keys, aplicații). |
| `DexAdapter` | **Singurul loc care știe de DeX**: detectare DeX (`semDesktopModeEnabled`), lansare aplicații pe același display, la dimensiunea întregului ecran (`setLaunchDisplayId` + `setLaunchBounds`). |
| `Apps` | Listă aplicații (preferă intrarea LEANBACK). |
| `Prefs`, `Ui`, `ServiceState` | Setări, stil comun (carduri, focus), stare serviciu accesibilitate. |
| `ClockDream` | Screensaver cu ceas care se mută (anti burn-in). |

Manifest: meta-data DeX `com.samsung.android.dex.launchwidth/height = 0`, `com.samsung.android.keepalive.density`, `<queries>` pentru launcher/leanback/recognition și pachetele YouTube/Stremio.

**Netestat încă pe dispozitiv real:** dictarea, remaparea, comportamentul în DeX. Primul test real pe S10 abia urmează – întreabă utilizatorul ce a observat.

## Stare dispozitiv (actualizat 2026-12-14)
- **Etapa A – FĂCUTĂ.** S9+ = SM-G965F, firmware `G965FXXUHFVG4/G965FOVFHFVB2/G965FXXUHFVB4`, CSC VD2, Android 10 (One UI 2.0). Bootloader era deja deblocat. Root cu **Magisk 31.1** (Ramdisk: Yes → patch pe boot din AP, **fără combinație de taste la boot**). Flash făcut cu **samloader-rs** (`C:\s9root\tools\samloader\samloader.exe flash -b BL -a AP_patched -c CP -s CSC`), nu cu Odin. Fișiere în `C:\s9root` (fw, patched, loguri). Raport complet: `Desktop\S9_ROOT_RAPORT.md`.
- Magisk 31.1 nu mai are prompt de root: accesul se acordă din Superuser → Grant Superuser (Shell are deja root).
- Download mode merge doar pe un port USB-A (pe portul USB-C/USB4 al PC-ului dă „Device Descriptor Request Failed”).
- **Etapa B – FĂCUTĂ.** S9 TV instalat (0.1.4, din `main`), microfon acordat, VoiceKeyService activ, launcher implicit, asistent = None, Bixby dezactivat ca root (persistă). `voice_recognition_service` rămâne Google – necesar pentru dictare, nu-l goli.
- Protect battery nu există pe One UI 2.0 → de făcut limitator 85% în modulul Magisk (sysfs `batt_slate_mode`).
- Ecranul S9+ e spart în colțul dreapta-sus; telefonul se controlează prin adb (`uiautomator dump` + `input tap`).
- **Etapa C – FĂCUTĂ (fără testul tv).** Modul Magisk `magisk/s9tv-system` (împachetare: `bash magisk/build-module.sh`, instalare: `su -c magisk --install-module <zip>`). Conține: feature `android.software.leanback` (fără `leanback_only`), limitator încărcare 85/80% prin `batt_slate_mode` (praguri în `/data/adb/s9tv/charge_limit`, log în `/data/adb/s9tv/service.log`), **ADB pe Wi-Fi port 5555** pornit la boot (S9+ = `192.168.0.117:5555`; folosit când USB-C e ocupat de adaptorul HDMI – laptopul NU se poate lega prin USB-A-ul adaptorului). `ro.build.characteristics=tv` există dar e oprit: se pornește cu `touch /data/adb/s9tv/tv_characteristics` + reboot – de testat odată cu DeX. Priv-app: nu, S9 TV rămâne user app.
- Debloat: 48 de pachete + Bixby dezactivate ca root, lista în `magisk/debloat.txt` (verificat că persistă după reboot).
- Proiectul **Acasa** NU e pe acest PC (căutat 2026-12-14). Utilizatorul trebuie să copieze folderul (`acasa`, `docs`, `h1`, `scripts`, `dist`); nota de predare e `docs/predare-claude.md`, UI-ul e în `acasa/src/ro/ioan/acasa/HomeView.java` și trebuie refolosit, nu refăcut. Utilizatorul vrea ca S9 TV să funcționeze ca un Android TV box, fără probleme de UI, intuitiv.
- **Cerință nouă (2026-12-14): telefonul rămâne telefon NORMAL** (launcher Samsung, One UI); DOAR ecranul DeX/TV se poartă ca Android TV box. Din modul s-a scos `android.software.leanback` (făcea uiMode=television pe tot telefonul).
- **Etapa D – în lucru, ce s-a aflat (testat pe S9+):**
  - DeX refuză orice pachet care declară HOME („can't run in Samsung DeX. It's designed for phone Home screens”) → S9 TV NU mai are filtru HOME; `MainActivity` e doar iconița de pe telefon (NoDisplay: cu DeX → TV, fără DeX → Setări). UI-ul TV e `TvActivity` (extends MainActivity).
  - Ecranul DeX = display virtual „Desktop” (id 2 în teste, flag Samsung 0x20000000). Aplicațiile NU îl primesc din `getDisplays()` (doar „HDMI Screen”, care e acoperit de DeX), dar `getDisplay(id)` îl dă → `DexAdapter.dexDisplay()` caută id-urile 1..64.
  - DeX nu lasă același proces pe telefon și pe TV („Restart S9 TV?”) → ecranele TV (Tv/AllApps/Settings/Remote) rulează în procesul `:tv`; `Prefs` citește cu MODE_MULTI_PROCESS + commit().
  - Fullscreen fără bară de titlu/taskbar: `ActivityOptions.setLaunchWindowingMode(1)` prin reflecție (API ascuns permis de `settings put global hidden_api_policy 1`, pus în modul) + modul imersiv. NU trimite launchBounds din procesul telefonului (dimensiunea vine scalată greșit, 731x411).
  - `VoiceKeyService`: fără DeX nu interceptează nimic (telefon normal); cu DeX, Home → `DexAdapter.startTv`. Pornește S9 TV automat când apare ecranul DeX (DisplayListener, 2,5 s).
  - **`am force-stop ro.ioan.s9tv` scoate serviciul din lista de accesibilitate** (Samsung) – nu-l folosi; reactivare: `settings put secure enabled_accessibility_services ...` + `accessibility_enabled 1`.
  - Comenzi utile: `adb -s 192.168.0.117:5555 exec-out screencap -p -d 1` = ce e pe HDMI; `input -d 2 tap/keyevent` = intrare pe ecranul DeX.
  - De verificat: lansarea YouTube/Stremio din dale în fullscreen, replug HDMI, telecomanda BT, dictarea în DeX.
- **Etapa E – 0.3.0 → 0.4.5:** ecranul TV (`TvActivity`) = `HomeView` din Acasa, copiat neschimbat (sursa: `C:\Users\HP\Documents\acasa-proiect`, din `acasa-pachet.zip`); singura modificare e `start()` → `DexAdapter.launch` (aplicații pe ecranul DeX, `setLaunchWindowingMode(1)`) și Setări → SettingsActivity S9 TV. `StremioApi`, `VoiceReceiver` (proces `:tv`) copiate; dictarea din `VoiceKeyService` merge la comenzile vocale Acasa când ecranul TV e în față.
  - Taskbar DeX ascuns: serviciul pune `policy_control=immersive.full=*` cât rulează DeX și îl scoate fără DeX (`pm grant ro.ioan.s9tv android.permission.WRITE_SECURE_SETTINGS`). Apare totuși cât e deschisă tastatura.
  - **LSPosed v1.9.2 (Zygisk) instalat** (Zygisk pornit în baza Magisk). S9 TV e și modul LSPosed (`DexHooks`, `assets/xposed_init`, stub-uri în `s9tv/xposed-stubs`, scope în `res/values/xposed.xml`, activat din managerul LSPosed – „parasitic manager”, se deschide cu `am start -c org.lsposed.manager.LAUNCH_MANAGER -n com.android.shell/.BugreportWarningActivity`):
    - system_server: `LaunchParamsController.calculate` → pe orice ecran ≠ 0, freeform devine fullscreen (SmartTube BrowseActivity etc.). Schimbările în system_server cer reboot.
    - aplicații: `MultiWindowDecorSupport.isImmersiveMode/isFullscreenInImmersiveMode` → adevărat pentru ferestrele fullscreen în DeX ⇒ fără bara de titlu DeX. Testat: Stremio și SmartTube pe tot ecranul, fără bară.
    - **Wi-Fi:** Samsung Secure Storage refuză system_server cu LSPosed (`SECURE_STORAGE_ERROR_AUTHENTICATION`) → parola Wi-Fi nu se mai decripta („wrong password”). Hook pe `WifiPasswordManager.encrypt` → parole salvate necriptat ca în AOSP; parola rețelei s-a reintrodus o dată. `ro.securestorage.support=false` NU ajută.
  - Tastatura TV: **LeanKey 6.1.31** (`org.liskovsoft.androidtv.rukeyboard`, GitHub yuliskov, semnat LiskovSoft). `DexAdapter.tvKeyboard` o face implicită cât rulează DeX și pune înapoi tastatura telefonului (salvată în Prefs) fără DeX. Setarea DeX `touch_keyboard=false` (modul v5) – altfel tastatura apare pe telefon. Scris cu D-pad testat în SmartTube.
  - Ecranul DeX „Desktop” rămâne înregistrat (state OFF) după ieșirea din DeX → `isDexDisplay` cere `state != OFF`; `TvActivity` se închide dacă ajunge pe ecranul 0.
  - **Atenție `screencap -d 1` în timpul conectării HDMI** a dărâmat SurfaceFlinger (mul-overflow) → restart sistem. Fă capturi doar după ce DeX s-a stabilizat.
  - `input -d 2 keyevent KEYCODE_HOME` nu trece prin filtrul serviciului (merge la desktopul DeX); Home real de pe telecomandă: vezi mai jos.
  - **NU te conecta la Fire Stick sau H1** (nici doar citire) – cerința utilizatorului.
  - S9 nu are cont Google; APK-uri luate de pe site-urile oficiale, în `C:\s9root\apk-dl`: Stremio 1.10.4 TV arm64, SmartTube stable 32.80 arm64, LeanKey 6.1.31. LSPosed în `C:\s9root\lsposed-dl`.
  - Modul Magisk v5: `launch_policy_developer_enabled`, `taskbar_hide_bar_enabled`, `touch_keyboard=false`, `force_resizable_activities=1`, paznic VoiceKeyService (DeX omoară procesele la ieșire).
  - **Home pe telecomandă (0.4.8, modul v6) – MERGE:** telecomanda BT (`1d5a:c081`) trimite Home ca HID Consumer `0x0c0023`, nemapat de kernel (KEY_UNKNOWN, scanCode 240) → modulul pune `system/usr/keylayout/Vendor_1d5a_Product_c081.kl` (copie Generic.kl + `key usage 0x0c0023 HOME`). Hook LSPosed `RootActivityContainer.startHomeOnDisplay` (fromHomeKey, ecran ≠ 0) → pornește `TvActivity` în loc de desktopul DeX. Telecomanda nouă = alt vendor/product → alt .kl (vezi `getevent -lt`).
  - **Tastatura automată – MERGE:** LeanKey cu `forceShowKeyboard=true` (shared_prefs scris ca root, `org.liskovsoft.androidtv.rukeyboard_preferences.xml`); Samsung repune Honeyboard la pornirea DeX → `VoiceKeyService` urmărește `default_input_method` și repune LeanKey cât rulează DeX.
  - După restart telefonul are lock screen cu glisare care blochează telecomanda până la deblocare (`wm dismiss-keyguard`); setarea „None” NU e schimbată – doar la cererea utilizatorului.
  - **Setări TV (0.5.0):** refăcute în stilul ecranului principal; timeout ecran TV = setarea DeX `timeout_dex` (separată de telefon, scrisă prin SettingsProvider DeX, merge din aplicație); rezoluție = `com.sec.android.app.desktoplauncher/com.android.launcher3.settings.DesktopSettingsActivity`. TvActivity nu mai ține ecranul aprins. Atenție la rânduri mărite în ScrollView: `clipToPadding(false)` pe listă, altfel colțurile se taie.
  - **Pornire automată:** stingerea TV-ului = deconectare HDMI; la aprindere DeX repornește singur (fără întrebări), serviciul pune TvActivity după 2,5 s. Testat 2026-12-14. (Cheie DeX `hdmi_auto_enter` există, neatinsă.)
  - **Volum pe TV (0.5.2, modul v7):** `VoiceKeyService` prinde VOLUME_UP/DOWN/MUTE cât rulează DeX → mereu STREAM_MUSIC, fără panoul Samsung; indicator propriu `VolumeOverlay` ca `TYPE_APPLICATION_OVERLAY` (pe Android 10 overlay-ul de accesibilitate nu poate merge pe ecranul DeX: BadTokenException). Modulul v7 dă la boot `WRITE_SECURE_SETTINGS` și `appops SYSTEM_ALERT_WINDOW allow`. Tastele injectate cu `input` ocolesc filtrul – testează doar cu telecomanda.
  - **Dictare pe TV (0.5.3, modul v8) – MERGE:** butonul de microfon trimite HID `0x0c00cf` (KEY_VOICECOMMAND → VOICE_ASSIST), pe care Android 10 îl tratează în `interceptKeyBeforeQueueing` (pornește Google Assistant) înaintea filtrului de accesibilitate → keylayout-ul îl face `SEARCH`. Bula de dictare = `TvBubble` (TYPE_APPLICATION_OVERLAY pe ecranul DeX, punct portocaliu care pulsează). „Caută imediat după dictare” ascuns pe Android < 11 (ACTION_IME_ENTER nu există).
  - **Sunet mereu pe HDMI (0.5.4):** Samsung are „ieșire implicită” proprie (MultiSound, `Current Default Device` în `dumpsys audio`) care rămânea uneori pe difuzor (0x2) cu HDMI conectat. `DexAdapter.tvAudio` = `AudioManager.setDeviceToForceByUser(0x400, "", false)` (ce face „Change audio output” din DeX, prin reflecție, merge din aplicație) – la pornirea DeX și la fiecare apariție a ieșirii HDMI (`AudioDeviceCallback` în serviciu).
  - **Aplicații/setări pornite din ecranele TV:** `Ui.start` pe ecranul DeX trece prin `DexAdapter.launch` (ecran DeX + fullscreen, task nou pentru alte pachete) → setările Android pe tot ecranul, fără bara DeX. Fără launch display, hook-ul LaunchParams nu le prinde (preferredDisplayId -1).
  - **Ecran de blocare = Niciunul** (`locksettings set-disabled true`, cerut explicit de utilizator 2026-12-14): cu glisare, după restart DeX aștepta deblocarea telefonului și nu pornea singur. Testat: restart fără deblocare → DeX + ecranul TV pornesc singure.
- URMEAZĂ: de testat hook-ul `updateSystemBarsLw` (0.5.5, bara DeX cu tastatura deschisă; IME scoate HIDE_NAVIGATION pe ecranul DeX: 0x160e → 0x161c); log în modules_*.log „S9TV-hooks: bars”. Captură automată: `/data/local/tmp/watch.sh`.

## Plan de lucru (în ordine)

### Etapa A – Root S9+ (oprește-te la fiecare pas fizic și explică exact ce să facă)
1. Unelte PC: platform-tools (adb), drivere Samsung USB, Odin (sau CLI dacă e fiabil).
2. Pe telefon: Developer options, USB debugging, OEM unlocking.
3. Prin adb: model, CSC, `ro.build.PDA`, versiune Android, stare KG/RMM.
4. Firmware stock exact pentru model + CSC (samloader/Bifrost/Frija), verifică integritatea.
5. Urmează **documentația oficială Magisk, secțiunea Samsung** (https://topjohnwu.github.io/Magisk/install.html) – nu presupune metoda, verifică pentru S9+ pe firmware-ul găsit.
6. Deblocare bootloader (wipe acceptat), patch AP în Magisk, flash BL + AP patch-uit + CP + CSC conform ghidului.
7. Verifică `adb shell su -c id` → `uid=0`. Explică dacă e nevoie de combinație de taste la boot.
8. **Înainte de orice flash arată ce fișiere scrii și pe ce partiții.** Dacă ceva eșuează, oprește-te și propune soluții – fără improvizații riscante.

### Etapa B – Instalare și configurare prin adb
- `adb install -r S9TV.apk` (ultimul Release).
- `pm grant ro.ioan.s9tv android.permission.RECORD_AUDIO`
- Activează serviciul `ro.ioan.s9tv/ro.ioan.s9tv.VoiceKeyService` în `settings secure enabled_accessibility_services` (păstrează ce există) + `accessibility_enabled 1`.
- `cmd package set-home-activity ro.ioan.s9tv/.MainActivity`
- Asistent implicit → none; Bixby: `pm disable-user --user 0` (nu dezinstala).
- Protect battery (85%) dacă există. Notă: utilizatorul poate scoate bateria și alimenta direct (~4.0–4.2 V pe pinii bateriei) – doar dacă cere.

### Etapa C – Modul Magisk „S9 TV system”
- Feature `android.software.leanback` (+ `android.software.leanback_only` doar dacă nu strică) printr-un XML în `system/etc/permissions/`.
- `ro.build.characteristics=tv` prin `resetprop` în `service.sh`/`post-fs-data.sh` (testează efectul asupra aplicațiilor și al DeX!).
- S9 TV ca priv-app (sau păstrată ca user app, dacă priv-app creează probleme).
- Opțional: densitate/rezoluție pentru display-ul HDMI (`wm density -d <id>` / `wm size`) la conectare.
- Debloat Samsung inutil pentru un TV box (listă confirmată cu utilizatorul).

### Etapa D – Adaptorul DeX
- Pornire automată S9 TV pe ecranul DeX la conectarea HDMI.
- Ascunderea completă a UI-ului DeX (taskbar, fundal, iconițe): întâi prin setările DeX, apoi, cu root, investighează dezactivarea/înlocuirea launcher-ului DeX **fără** să strici sesiunea DeX. Experimentează pas cu pas, cu rollback.
- Aplicațiile lansate trebuie să apară fullscreen, fără bară de titlu.
- Ecranul telefonului: stins sau folosit ca touchpad.
- Alternativă de rezervă: oglindire cu `wm size 1920x1080` pe ecranul intern.

### Etapa E – Finisaj UI
- Preia aspectul/comportamentul din launcher-ul **Acasa** (întreabă calea pe PC).
- Animații fluide, focus Fire OS, sunete opționale, aceeași experiență ca pe Fire TV Stick.

## Reguli
- Lucrează în română cu utilizatorul.
- Nu șterge nimic de pe PC în afara folderelor de lucru create pentru proiect.
- Livrează versiuni consolidate; nu publica Release la fiecare mică modificare.
- La sfârșitul fiecărei etape scrie un scurt raport (ce s-a făcut, ce comenzi, ce a eșuat) și actualizează acest CLAUDE.md cu starea nouă.
