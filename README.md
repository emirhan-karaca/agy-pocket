# AgyPocket — Android Üzerinde Yerel Antigravity Ajan & Mobil IDE

**AgyPocket**, Google Antigravity CLI'yi (**`agy acp`**) doğrudan Android telefonunuzda çalıştırmanızı sağlayan **Kotlin + Jetpack Compose** mobil istemcisi ve **Rust** ACP WebSocket/REST köprüsüdür. Hem **Termux'suz dahili motor (`libagy.so`)** hem de **Termux / Android 15–16 AVF Debian ARM64 köprü** modlarını destekler.

👉 **Hazır APK İndirme:** [Releases sayfasından](https://github.com/emirhan-karaca/agy-pocket/releases/latest) imzalı **R8 Release APK (~71 MB)** veya **Debug APK** dosyasını indirip doğrudan kurabilirsiniz.

---

## Öne Çıkan Özellikler

- **Çift Çalışma Modu:**
  - **Dahili Motor (Termux'suz):** Gömülü `libagy.so` ile uygulama içi Google OAuth girişi veya Gemini API anahtarıyla anında başlangıç.
  - **Harici Köprü (`agy-bridge` · Rust):** Termux, Android 15/16 AVF Linux Terminal veya uzak PC üzerindeki köprüye 6 haneli tek kullanımlık PIN, QR kod veya `agypocket://pair` derin bağlantısıyla (açık onay diyaloglu) bağlanma.
- **Yerel Ajan İzinleri & Tam Yetki Merkezi:**
  - Sohbet içi ve Ayarlar üzerinden `Onay İste`, `Varsayılan`, `Otomatik (Auto)` ve `Turbo (Tam Yetki)` profilleri + çalışma alanı dışı dosya erişimi anahtarı.
  - Android İzin Merkezi: Tüm dosyalara erişim (`/sdcard`), Pil kısıtlaması muafiyeti, APK kurulumu (`REQUEST_INSTALL_PACKAGES`), Bildirimler, Mikrofon/Kamera ve Medya erişimi.
- **Zengin Çıktı & Sohbet Deneyimi:**
  - Tam Markdown (başlıklar, tablolar, görev listeleri, alıntılar, kod blokları), HTML renk etiketleri ve ANSI terminal renkleri desteği.
  - Kalıcı sohbet geçmişi (**Son sohbetler**), izinsiz Android **Photo Picker** görsel ekleme, sesli komut girişi ve tek dokunuşla kod kopyalama.
- **Cihaz Üstü Android Uygulama Derleme, Kurulum & Otonom Test (Root'suz):**
  - Gömülü `agy-android-sdk.sh` betiği ile Termux ve AVF Debian ARM64'te JDK 17 + Gradle + yerel ARM64 `aapt2` + Android SDK Platform 35 + `adb` + `agy-android-test` tek komutla kurulum.
  - **Dosyalar** sekmesinde `.apk` dosyaları için `FileProvider` tabanlı tek dokunuşla **"Kur"**, `.png`/`.jpg`/`.webp` görsel önizleme ve `.html` dosyaları için tarayıcı önizleme.
  - **Ayarlar → Self-ADB:** mDNS (`NsdManager`) ile kablosuz hata ayıklama portlarını otomatik keşfetme, uygulama içinden `adb pair` / `adb connect`, ve `agy-android-test` / canlı `adb screencap` ekran görüntüsü önizleme.
- **Yerleşik Web Önizleme Tarayıcısı & Harici Tarayıcı Yönlendirme:**
  - Ajan yanıtları ve terminal çıktılarındaki dev sunucularını (`localhost:3000`, `5173`, `0.0.0.0` → `127.0.0.1`) otomatik algılar.
  - Mobil ↔ Masaüstü görünüm geçişi, canlı **JS Konsol Hata Çekmecesi** (tek tıkla **"Ajana gönder"**) ve tek dokunuşla Chrome/harici tarayıcıya yönlendirme.
- **Arka Plan Güvenilirliği:** Foreground Service + aktif görev `PARTIAL_WAKE_LOCK` + bildirim panelinden tek dokunuşla Onayla/Reddet + `last_seq` olay tamponu ile kopmasız yeniden bağlanma.

---

## Hızlı Kurulum

### Seçenek A — Doğrudan APK ile (Bilgisayar Gerekmez)
1. [Son sürümden](https://github.com/emirhan-karaca/agy-pocket/releases/latest) **`AgyPocket-v0.1.0-release.apk`** dosyasını indirip telefonunuza kurun.
2. **Dahili Mod:** Google hesabınızla veya Gemini API anahtarınızla giriş yapıp hemen başlayın.
3. **Harici Köprü + Cihaz Üstü Android SDK (Termux / AVF):**
   - Ayarlar veya Onboarding içinden kurulum dosyalarını aktarıp terminalde çalıştırın:
     - Termux: `bash /sdcard/Download/agy-setup.sh --with-android-sdk`
     - AVF Linux Terminal: `bash /mnt/shared/agy-setup.sh --with-android-sdk`
   - 6 haneli eşleştirme kodu ile bağlanın.

### Seçenek B — PC'den Tek Tık USB Kurulum
```powershell
# Windows (PowerShell)
.\scripts\install-android.ps1
```
```bash
# Linux / macOS
bash scripts/install-android.sh
```

---

## Mimari & Güvenlik Özeti

```text
Android Uygulaması (Kotlin + Jetpack Compose · Min SDK 29 / Target SDK 35)
 ├── Dahili Motor (`libagy.so acp`) veya Harici Köprü (OkHttp WebSocket + REST)
 ├── Android Keystore AES-256-GCM (256-bit Bearer Token & GEMINI_API_KEY)
 ├── Least-Privilege FileProvider (yalnızca cacheDir/apks/) & Deep Link Onay Diyaloğu
 ├── Foreground Service + WakeLock + Bildirimden Onayla/Reddet
 ├── Yerleşik WebView Tarayıcı (file/content erişimi kapalı, JS konsol yakalayıcı)
 ├── CameraX + ZXing QR Tarayıcı, Photo Picker & SpeechRecognizer
 └── Git Diff + Dosya Gezgini + 1-Tap APK Kurucu + mDNS Self-ADB Keşfi
            │
            │  ws://127.0.0.1:18420/ws?last_seq=N  (Authorization: Bearer, Origin reddi)
            ▼
agy-bridge (Rust · Tokio + Axum · Termux / AVF Debian ARM64)
 ├── Tek kullanımlık 6 haneli PIN (/api/pair/claim, 10 dk TTL, maks 5 deneme, 0600 dosya)
 ├── Sabit zamanlı Bearer doğrulama + katı Origin reddi (anti-CSWSH)
 ├── Monotonik seq olay tamponu + Streaming dosya indirme (64 KiB chunk)
 ├── Workspace / Dosya (512 KiB önizleme sınırı) / Git Status & Diff (10 sn zaman aşımı)
 ├── Self-ADB REST API (/api/adb/status, /pair, /connect, /disconnect, /screenshot)
 └── Resmi `agy acp` alt süreç yöneticisi (stdin/stdout NDJSON JSON-RPC 2.0)
```

---

## Yerelde Geliştirme ve Test

### 1. Rust `agy-bridge`
```bash
cd bridge
cargo clippy --lib --bins -- -D warnings -D clippy::expect_used -D clippy::unwrap_used -D clippy::perf
cargo test
cargo run -- serve --mock --show-qr --port 18420
```

### 2. Android Birim Testleri ve APK Derleme
```bash
cd android
./gradlew testDebugUnitTest assembleDebug assembleRelease
```
> **Not:** `android/app/src/main/jniLibs/arm64-v8a/libagy.so` büyük yerel ikili dosya olduğu için Git geçmişine dahil edilmez (`.gitignore` içindedir); dosya mevcut değilse uygulama otomatik olarak Harici Köprü modunda çalışır.

## Lisans
MIT
