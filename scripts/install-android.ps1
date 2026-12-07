param(
    [switch]$NoPause
)

$ErrorActionPreference = 'Continue'

function Wait-IfInteractive {
    if (-not $NoPause) {
        Write-Host ""
        Read-Host "Pencereyi kapatmak icin Enter tusuna basin"
    }
}

try {
    $repoRoot = Split-Path -Parent $PSScriptRoot
    $apkPath = Join-Path $repoRoot "android\app\build\outputs\apk\debug\app-debug.apk"
    $assetsDir = Join-Path $repoRoot "android\app\build\generated\avfAssets"

    Write-Host "========================================================" -ForegroundColor Cyan
    Write-Host "  AgyPocket - Tek-Tik Android USB Kurulumu" -ForegroundColor Cyan
    Write-Host "========================================================" -ForegroundColor Cyan

    # 1. Locate adb.exe
    $adb = $null
    $adbCmd = Get-Command adb -ErrorAction SilentlyContinue
    if ($adbCmd) {
        $adb = $adbCmd.Source
    } elseif ($env:ANDROID_HOME -and (Test-Path "$env:ANDROID_HOME\platform-tools\adb.exe")) {
        $adb = "$env:ANDROID_HOME\platform-tools\adb.exe"
    } elseif (Test-Path "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe") {
        $adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
    }
    if (-not $adb) {
        throw "adb.exe bulunamadi. Android SDK platform-tools yolunu kontrol edin."
    }

    # 2. Check connected Android device
    $devicesOut = & $adb devices 2>&1
    $connected = $devicesOut | Select-String -Pattern "\tdevice$"
    $unauth = $devicesOut | Select-String -Pattern "\tunauthorized$"
    if (-not $connected) {
        if ($unauth) {
            throw "Cihaz bagli ancak USB Hata Ayiklama onayi bekleniyor. Telefon ekranindaki 'Bu bilgisayara her zaman guven' uyarisini onaylayin."
        }
        throw "Bagli Android cihaz bulunamadi. Telefonda USB Hata Ayiklama'yi acip kablo ile baglayin."
    }

    $manufacturer = (& $adb shell getprop ro.product.manufacturer 2>$null).Trim()
    $model = (& $adb shell getprop ro.product.model 2>$null).Trim()
    $androidVer = (& $adb shell getprop ro.build.version.release 2>$null).Trim()
    $avfPkg = (& $adb shell pm path com.android.virtualization.terminal 2>$null)
    $termuxPkg = (& $adb shell pm path com.termux 2>$null)

    Write-Host "[1/4] Cihaz algilandi: $manufacturer $model (Android $androidVer)" -ForegroundColor Green
    if ($avfPkg) {
        Write-Host "      Ortam: Android AVF Linux Terminali mevcut" -ForegroundColor Green
    } elseif ($termuxPkg) {
        Write-Host "      Ortam: Termux algilandi (AVF bu ROM'da yok, Termux modu kullanilacak)" -ForegroundColor Yellow
    } else {
        Write-Host "      Not: Bu cihazda Google AVF Linux Terminali bulunamadi (HyperOS/OEM kisiti)." -ForegroundColor Yellow
        Write-Host "           F-Droid uzerinden Termux kurarak ayni yerel agy-bridge'i calistirabilirsiniz." -ForegroundColor Yellow
    }

    # 3. Build APK if missing
    if (-not (Test-Path $apkPath)) {
        Write-Host "[2/4] APK bulunamadi, derleniyor..." -ForegroundColor Yellow
        Push-Location (Join-Path $repoRoot "android")
        & .\gradlew.bat assembleDebug --no-daemon
        $buildExit = $LASTEXITCODE
        Pop-Location
        if ($buildExit -ne 0) { throw "APK derlemesi basarisiz (cikis kodu $buildExit)." }
    }

    # 4. Install APK via ADB (with automatic Xiaomi/HyperOS Download fallback!)
    Write-Host "[2/4] AgyPocket APK cihaza kuruluyor..." -ForegroundColor Cyan
    $installOut = (& $adb install -r $apkPath 2>&1) | Out-String
    $installExit = $LASTEXITCODE
    $apkInstalledViaAdb = ($installExit -eq 0)

    if ($apkInstalledViaAdb) {
        Write-Host "      APK basariyla kuruldu!" -ForegroundColor Green
    } else {
        Write-Host "      ADB dogrudan kurulumu cihaz tarafindan engellendi." -ForegroundColor Yellow
        if ($installOut -match "INSTALL_FAILED_USER_RESTRICTED") {
            Write-Host ""
            Write-Host "      NEDEN: $manufacturer cihazlarda 'USB uzerinden yukle' (Install via USB) ayari kapali" -ForegroundColor Yellow
            Write-Host "             veya telefon ekrani kilitli oldugunda Android ADB kurulumunu reddeder." -ForegroundColor Yellow
            Write-Host "      COZUM A (Otomatik yedek): AgyPocket.apk simdi telefonunuzun Indirilenler (Download)" -ForegroundColor Cyan
            Write-Host "                                klasorune kopyalaniyor -> Dosya Yoneticisi'nden 1 tikla kurun!" -ForegroundColor Cyan
            Write-Host "      COZUM B (ADB ile kurmak icin): Ayarlar -> Ek ayarlar -> Gelistirici secenekleri ->" -ForegroundColor DarkGray
            Write-Host "                                     'USB uzerinden yukle' acip ekrani acik tutun." -ForegroundColor DarkGray
        } else {
            Write-Host "      ADB mesaji: $($installOut.Trim())" -ForegroundColor Red
        }

        Write-Host "      -> Yedek kopya aktariliyor: /sdcard/Download/AgyPocket.apk" -ForegroundColor Cyan
        & $adb push $apkPath "/sdcard/Download/AgyPocket.apk" 2>&1 | Out-Null
        if ($LASTEXITCODE -eq 0) {
            Write-Host "      /sdcard/Download/AgyPocket.apk hazir! Telefonda Dosyalar -> Indirilenler'den dokunup kurun." -ForegroundColor Green
        } else {
            throw "Hem adb install hem de /sdcard/Download aktarimi basarisiz oldu."
        }
    }

    # 5. Push fresh LF-normalized AVF/Termux setup bundle straight to /sdcard/Download
    Write-Host "[3/4] Kurulum dosyalari /sdcard/Download icine aktariliyor..." -ForegroundColor Cyan
    $rawSrc = Join-Path $repoRoot "bridge\scripts\install-avf.sh"
    $setupScript = Join-Path $env:TEMP "agy-setup.sh"
    $lf = [System.IO.File]::ReadAllText($rawSrc, [System.Text.Encoding]::UTF8).Replace("`r`n", "`n")
    [System.IO.File]::WriteAllText($setupScript, $lf, (New-Object System.Text.UTF8Encoding($false)))
    & $adb push $setupScript "/sdcard/Download/agy-setup.sh" 2>&1 | Out-Null

    $rawSdk = Join-Path $repoRoot "bridge\scripts\install-android-sdk.sh"
    if (Test-Path $rawSdk) {
        $sdkScript = Join-Path $env:TEMP "agy-android-sdk.sh"
        $lfSdk = [System.IO.File]::ReadAllText($rawSdk, [System.Text.Encoding]::UTF8).Replace("`r`n", "`n")
        [System.IO.File]::WriteAllText($sdkScript, $lfSdk, (New-Object System.Text.UTF8Encoding($false)))
        & $adb push $sdkScript "/sdcard/Download/agy-android-sdk.sh" 2>&1 | Out-Null
    }

    $srcTgz = Join-Path $assetsDir "agy-bridge-src.tgz"
    if (Test-Path $srcTgz) {
        & $adb push $srcTgz "/sdcard/Download/agy-bridge-src.tgz" 2>&1 | Out-Null
    }

    $prebuilt = Join-Path $repoRoot "bridge\prebuilt\agy-bridge-arm64"
    if (Test-Path $prebuilt) {
        Write-Host "      Hazir ARM64 agy-bridge binary de aktariliyor!" -ForegroundColor Green
        & $adb push $prebuilt "/sdcard/Download/agy-bridge-arm64" 2>&1 | Out-Null
    }
    Write-Host "      Kurulum dosyalari /sdcard/Download icine kopyalandi." -ForegroundColor Green

    # 6. Apply Doze whitelist, full local permissions & launch app if installed
    Write-Host "[4/4] Arka plan pil/Doze korumasi ve tam yetki izinleri uygulaniyor..." -ForegroundColor Cyan
    if ($apkInstalledViaAdb) {
        & $adb shell cmd deviceidle whitelist +dev.agypocket.app 2>&1 | Out-Null
        & $adb shell appops set dev.agypocket.app MANAGE_EXTERNAL_STORAGE allow 2>&1 | Out-Null
        foreach ($perm in @(
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.RECORD_AUDIO",
            "android.permission.CAMERA",
            "android.permission.READ_MEDIA_IMAGES",
            "android.permission.READ_MEDIA_VIDEO",
            "android.permission.READ_MEDIA_AUDIO"
        )) {
            & $adb shell pm grant dev.agypocket.app $perm 2>&1 | Out-Null
        }
    }
    if ($avfPkg) {
        & $adb shell cmd deviceidle whitelist +com.android.virtualization.terminal 2>&1 | Out-Null
        & $adb shell am set-standby-bucket com.android.virtualization.terminal active 2>&1 | Out-Null
    }
    if ($termuxPkg) {
        & $adb shell cmd deviceidle whitelist +com.termux 2>&1 | Out-Null
    }

    if ($apkInstalledViaAdb) {
        & $adb shell monkey -p dev.agypocket.app -c android.intent.category.LAUNCHER 1 2>&1 | Out-Null
    }

    Write-Host ""
    Write-Host "========================================================" -ForegroundColor Green
    Write-Host "  ISLEM TAMAMLANDI!" -ForegroundColor Green
    Write-Host "========================================================" -ForegroundColor Green
    if (-not $apkInstalledViaAdb) {
        Write-Host "  1) Telefonda Dosyalar -> Indirilenler -> AgyPocket.apk dosyasina dokunup kurun." -ForegroundColor Yellow
    }
    if ($avfPkg) {
        Write-Host "  2) Linux Terminal icinde calistirin: bash /mnt/shared/agy-setup.sh"
        Write-Host "  3) Terminal -> Ayarlar -> Port Control -> 18420 portunu acin."
    } else {
        Write-Host "  2) Termux (F-Droid) icinde sirasiyla calistirin:"
        Write-Host "       termux-setup-storage"
        Write-Host "       bash ~/storage/downloads/agy-setup.sh"
        Write-Host "     (Termux'ta Port Control ayari gerekmez, 127.0.0.1:18420 dogrudan acilir!)"
    }
    Write-Host "  3) Terminalde cikan 6 haneli kodu AgyPocket uygulamasina girip baglanin!"
}
catch {
    Write-Host ""
    Write-Host "HATA: $($_.Exception.Message)" -ForegroundColor Red
    Wait-IfInteractive
    exit 1
}

Wait-IfInteractive
