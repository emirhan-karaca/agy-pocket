# AgyPocket — Android Üzerinde Yerel Antigravity Ajan & Mobil IDE

[![CI](https://github.com/emirhan-karaca/agy-pocket/actions/workflows/build.yml/badge.svg)](https://github.com/emirhan-karaca/agy-pocket/actions/workflows/build.yml)
[![Latest Release](https://img.shields.io/github/v/release/emirhan-karaca/agy-pocket)](https://github.com/emirhan-karaca/agy-pocket/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

**AgyPocket**, Google Antigravity CLI'yi (**`agy acp`**) doğrudan Android telefonunuzda çalıştırmanızı sağlayan **Kotlin + Jetpack Compose** mobil istemcisi ve **Rust** ACP WebSocket/REST köprüsüdür. Hem **Termux'suz dahili motor (`libagy.so`)** hem de **Termux / Android 15–16 AVF Debian ARM64 köprü** modlarını destekler.

👉 **Hazır İmzalı APK İndirme:** [Releases sayfasından](https://github.com/emirhan-karaca/agy-pocket/releases/latest) `apksigner` ile doğrulanmış **`AgyPocket-0.2.0-release.apk`** dosyasını ve `SHA256SUMS.txt` özetlerini indirip doğrudan kurabilirsiniz.

---

## Öne Çıkan Özellikler

- **Yapılandırılmış Git Diff İnceleme (Diff Review v2):**
  - Unified diff çıktısını dosya ve hunk gruplarına ayırır; dosya bazında `+`/`-` satır sayaçları ile `YENİ` / `SİLİNDİ` rozetleri gösterir.
  - İlk hunk otomatik açık, diğer hunk'lar daraltılmış açılır; her hunk için aç/kapat kontrolü ve yatay kaydırılabilir hizalı satır numaraları sunar.
  - **Diff içinde canlı arama:** Dosya adı, hunk başlığı ve kod satırlarında anında filtreleme yapar; eşleşen hunk'ları otomatik genişletir ve ekran döndürmede sorguyu korur.
  - **"Sor" hızlı aksiyonu:** Her hunk başlığındaki **Sor** butonuyla ilgili değişikliği doğrudan sohbete gönderip ajandan açıklama veya inceleme isteyebilirsiniz.
- **Yenilenmiş Mobil Sohbet Deneyimi:**
  - Boş sohbet ekranında canlı bağlantı rozeti (`StatusPill`) ve 2×2 hızlı görev ızgarası (**Projeyi incele**, **Hatayı bul**, **Test ekle**, **UI iyileştir**) — görevler gönderilmeden önce düzenlenmek üzere metin kutusuna doldurulur.
  - 6 satıra kadar büyüyen klavye uyumlu composer, bekleyen görsel sayısı rozeti + tek tıkla ek kaldırma, görev aktifken **Durdur** butonuna dönüşen gönderim kontrolü.
  - Tam Markdown (başlıklar, tablolar, görev listeleri, alıntılar, kod blokları), HTML renk etiketleri ve ANSI terminal renkleri desteği, kalıcı sohbet geçmişi (**Son sohbetler**), sesli komut girişi ve tek dokunuşla kod kopyalama.
- **Çift Çalışma Modu:**
  - **Dahili Motor (Termux'suz):** Gömülü `libagy.so` ile uygulama içi Google OAuth girişi veya Gemini API anahtarıyla anında başlangıç.
  - **Harici Köprü (`agy-bridge` · Rust):** Termux, Android 15/16 AVF Linux Terminal veya uzak PC üzerindeki köprüye 6 haneli tek kullanımlık PIN, QR kod veya `agypocket://pair` derin bağlantısıyla (açık onay diyaloglu) bağlanma.
- **Yerel Ajan İzinleri & Sertleştirilmiş Android İzin Merkezi:**
  - Sohbet içi ve Ayarlar üzerinden `Onay İste`, `Varsayılan`, `Otomatik (Auto)` ve `Turbo (Tam Yetki)` profilleri + çalışma alanı dışı dosya erişimi anahtarı.
  - **En az yetki (Least-Privilege) manifest:** Gereksiz yüksek riskli izinler (`QUERY_ALL_PACKAGES`, `READ_MEDIA_*`, `RECEIVE_BOOT_COMPLETED`, `requestLegacyExternalStorage`) kaldırılmıştır. Görsel ekleme izinsiz Android **Photo Picker** ile yapılır; İzin Merkezi yalnızca gerekli 6 izni yönetir (Tüm dosyalara erişim, Pil muafiyeti, APK kurulumu, Bildirimler, Mikrofon, Kamera).
- **Cihaz Üstü Android Uygulama Derleme, Kurulum & Otonom Test (Root'suz):**
  - Gömülü `agy-android-sdk.sh` betiği ile Termux ve AVF Debian ARM64'te JDK 17 + Gradle + yerel ARM64 `aapt2` + Android SDK Platform 35 + `adb` + `agy-android-test` tek komutla kurulum.
  - **Dosyalar** sekmesinde `.apk` dosyaları için `FileProvider` tabanlı tek dokunuşla **"Kur"**, `.png`/`.jpg`/`.webp` görsel önizleme ve `.html` dosyaları için tarayıcı önizleme.
  - **Ayarlar → Self-ADB:** mDNS (`NsdManager`) ile kablosuz hata ayıklama portlarını otomatik keşfetme, uygulama içinden `adb pair` / `adb connect` ve canlı `adb screencap` ekran görüntüsü önizleme.
- **Yerleşik Web Önizleme Tarayıcısı & Harici Tarayıcı Yönlendirme:**
  - Ajan yanıtları ve terminal çıktılarındaki dev sunucularını (`localhost:3000`, `5173`, `0.0.0.0` → `127.0.0.1`) otomatik algılar.
  - Mobil ↔ Masaüstü görünüm geçişi, canlı **JS Konsol Hata Çekmecesi** (tek tıkla **"Ajana gönder"**) ve tek dokunuşla harici tarayıcıya yönlendirme.
- **Arka Plan Güvenilirliği:** Foreground Service + aktif görev `PARTIAL_WAKE_LOCK` + bildirim panelinden tek dokunuşla Onayla/Reddet + `last_seq` olay tamponu ile kopmasız yeniden bağlanma.

---

## Hızlı Kurulum

### Seçenek A — Doğrudan İmzalı APK ile (Bilgisayar Gerekmez)
1. [Releases sayfasından](https://github.com/emirhan-karaca/agy-pocket/releases/latest) **`AgyPocket-0.2.0-release.apk`** dosyasını (ve isteğe bağlı olarak `SHA256SUMS.txt` dosyasını) indirip telefonunuza kurun.
2. **Dahili Mod (yerel `libagy.so` içeren derlemelerde):** Google hesabınızla veya Gemini API anahtarınızla giriş yapıp hemen başlayın.
3. **Harici Köprü + Cihaz Üstü Android SDK (Termux / AVF):**
   - Ayarlar veya Onboarding içinden kurulum dosyalarını aktarıp terminalde çalıştırın:
     - Termux: `bash /sdcard/Download/agy-setup.sh --with-android-sdk`
     - AVF Linux Terminal: `bash /mnt/shared/agy-setup.sh --with-android-sdk`
   - 6 haneli eşleştirme kodu veya QR ile bağlanın.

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

Güvenlik politikası ve bildirim süreci için [SECURITY.md](SECURITY.md) dosyasına bakın.

```text
Android Uygulaması (Kotlin + Jetpack Compose · Min SDK 29 / Target SDK 35)
 ├── Dahili Motor (`libagy.so acp`) veya Harici Köprü (OkHttp WebSocket + REST)
 ├── Android Keystore AES-256-GCM (256-bit Bearer Token & GEMINI_API_KEY)
 ├── Least-Privilege Manifest (6 izin) + Photo Picker + FileProvider (cacheDir/apks/)
 ├── Structured Diff Review v2 (dosya/hunk parser, arama, "Sor" aksiyonu)
 ├── Yenilenmiş Mobil Sohbet UI (QuickPromptGrid, StatusPill, 6 satır composer)
 ├── Foreground Service + WakeLock + Bildirimden Onayla/Reddet
 ├── Yerleşik WebView Tarayıcı (file/content erişimi kapalı, JS konsol yakalayıcı)
 └── CameraX + ZXing QR Tarayıcı, Dosya Gezgini, 1-Tap APK Kurucu & mDNS Self-ADB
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

## Yerelde Geliştirme, Test ve Yayınlama

### 1. Rust `agy-bridge`
```bash
cd bridge
cargo fmt --all -- --check
cargo clippy --lib --bins -- -D warnings -D clippy::expect_used -D clippy::unwrap_used -D clippy::perf
cargo test --all-targets
cargo run -- serve --mock --show-qr --port 18420
```

### 2. Android Birim Testleri, Lint ve APK Derleme
```bash
cd android
./gradlew --no-daemon testDebugUnitTest lintDebug assembleDebug assembleRelease
```

### 3. Otomatik İmzalı GitHub Release
`v*` biçiminde bir sürüm etiketi gönderildiğinde (ör. `git tag v0.2.0 && git push origin v0.2.0`), `.github/workflows/release.yml` otomatik olarak Rust ARM64 köprüsünü ve imzalı Release APK'yı derler, `apksigner verify` ile imzayı doğrular ve `SHA256SUMS.txt` ile birlikte GitHub Release yayınlar.

> **Not:** `android/app/src/main/jniLibs/arm64-v8a/libagy.so` büyük yerel ikili dosya olduğu için Git geçmişine dahil edilmez (`.gitignore` içindedir); dosya mevcut değilse uygulama otomatik olarak Harici Köprü modunda çalışır.

---

## Yol Haritası

- [x] **v0.1.0:** Çift çalışma modu, yerel izin profilleri, cihaz üstü Android SDK & Self-ADB, yerleşik Web Önizleme tarayıcısı.
- [x] **v0.2.0:** CI/Release otomasyonu, en az yetkili izin temizliği, Yapılandırılmış Diff Review v2 ve yenilenmiş mobil sohbet UI.
- [ ] **Sıradaki:** Her ajan turu öncesi otomatik Git checkpoint & geri alma.
- [ ] **Sıradaki:** Güvenli hunk stage / discard / restore aksiyonları.
- [ ] **Sıradaki:** Workspace kontrol paneli, tablet çift sütun düzeni ve çoklu aktif oturum desteği.

## Lisans
MIT
