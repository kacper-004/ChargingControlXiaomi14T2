# Charging Control Speed (APK + moduł)

Autor: KacperPorts · wersja 1.1

Sterowanie szybkością ładowania (Auto / 18W / 33W / MAX) z ochroną termiczną. Dwie części:

- **moduł KernelSU `chargectl-v1.1.zip`** – demon z rootem, uruchamia się sam przy starcie telefonu (bez WebUI),
- **aplikacja APK** – interfejs, **bez roota**. Rozmawia z modułem przez pliki w swoim katalogu
  `Android/data/com.kacperports.chargectl/files/`.

**Instalacja:** zainstaluj moduł w KernelSU/Magisk → restart → zainstaluj APK i otwórz. Jeśli moduł nie odpowiada,
aplikacja pokaże komunikat „Module not found".

## Jak zbudować APK

### A) GitHub Actions (bez instalowania czegokolwiek)
1. Utwórz repozytorium na GitHubie i wrzuć do niego zawartość tego folderu (z `.github/`).
2. Wejdź w **Actions → Build APK → Run workflow** (albo po prostu zrób push).
3. Po ok. 3–5 minutach pobierz `ChargingControl-v1.1.apk` z sekcji **Artifacts** ukończonego uruchomienia.

### B) Android Studio
1. **File → Open** i wskaż ten folder, poczekaj aż Gradle się zsynchronizuje.
2. **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
3. Gotowy plik: `app/build/outputs/apk/release/app-release.apk`.

### C) Wiersz poleceń (JDK 17 + Android SDK, `ANDROID_HOME` ustawione)
```
./gradlew assembleRelease
```

APK jest podpisany kluczem debug, więc instaluje się od razu, bez dodatkowej konfiguracji.

## Jak to działa
- Aplikacja wysyła polecenia (`set`, `guard`, `probe`) jako małe pliki `cmd.*` w swoim katalogu, a demon z modułu
  je wykonuje (tylko `auto|w18|w33|max` i liczby 300–600, nic nie jest wykonywane jako kod).
- Demon publikuje status do `status.txt` tylko wtedy, gdy aplikacja jest otwarta.
- Katalog `Android/data/<pakiet>` jest niedostępny dla innych aplikacji (Android 11+).
- Ustawienia modułu: `/data/adb/chargectl/` (`nodes.conf`, `profiles.conf`).
- Folder `module/` w tym repo to źródła modułu; spakuj jego zawartość do zip-a (pliki w korzeniu archiwum).

## Struktura
- `app/src/main/assets/index.html` – interfejs
- `app/src/main/java/.../MainActivity.java` – WebView + most do plikowego IPC
- `module/` – moduł KernelSU (`chargectl.sh`, `service.sh`, `module.prop`, konfiguracje)
