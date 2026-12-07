# 撞球顆星軌跡練習工具（Billiard Path Practice）

獨立、合規的 Android 原生 Kotlin 幾何練習與教學專案，專注於**顆星反彈（Bank / Cushion）1–10 段軌跡計算**、**`SYSTEM_ALERT_WINDOW` 透明懸浮輔助線**，以及 **`MediaProjection` 可插拔影像辨識架構**。

---

## 核心功能模組

1. **幾何顆星反彈引擎 (`math/BankPathCalculator.kt`)**
   * 依據母球座標與目標球座標連線取得射線方向，透過「入射角＝反射角」計算 **1 至 10 段**彈庫路線。
   * 支援球體半徑內縮補償（`TableBounds.insetBy(ballRadius)`），確保球心實際在 `庫邊 - R` 位置反彈。
   * 內建**鏡像對稱展開（`calculateMirrorSymmetryPoint`）**，將起點與反射終點映射至庫邊外側，直觀驗證對稱幾何原理。

2. **獨立幾何練習模擬盤 (`ui/PracticeActivity.kt`, `ui/PracticeTableView.kt`)**
   * 橫向 2:1 標準球桌比例畫布，可手指拖曳母球（白球）與目標球（橘球）。
   * 滑桿即時調整 **1–10 段**反彈數與球體半徑補償。
   * 內建「測試球位影像辨識」按鈕，直接以純 Kotlin HSV 偵測器對目前球桌畫面做單幀定位驗證。

3. **螢幕懸浮輔助線服務 (`overlay/OverlayGuideService.kt`, `overlay/OverlayCanvasView.kt`)**
   * 使用 `WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY` 建立透明可繪圖層與可拖曳控制面板。
   * 支援四角拖曳校正球桌邊界框、手動對齊母球與目標點、調整 1–10 段反彈線。
   * 提供「**鎖定穿透（`FLAG_NOT_TOUCHABLE`）**」切換，讓輔助線保留於畫面同時不阻擋下方觸控操作。
   * 已正確處理 Android 14（API 34+）`FOREGROUND_SERVICE_TYPE_SPECIAL_USE` 與動態升級 `FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION`。

4. **畫面擷取與影像辨識架構 (`vision/ScreenCaptureManager.kt`, `vision/TableVisionAnalyzer.kt`)**
   * `ScreenCaptureManager` 封裝 `MediaProjection` + `VirtualDisplay` + `ImageReader`（含 `rowStride` 裁切處理）。
   * `TableVisionAnalyzer` 為可插拔偵測介面，預設提供零外部 `.so` 依賴的 `HsvPracticeBallDetector`（綠／藍桌面布區域與白球／彩球連通區塊質心偵測），日後可無痛替換為 OpenCV `HoughCircles` 或 TFLite 模型。

---

## 自動產出 APK 方式（兩種方案）

### 方案 A：本機一鍵自動化建置腳本（免裝 Android Studio）
若想直接在 Windows 本機自動產出 APK，專案內已附帶 [`build_apk.ps1`](build_apk.ps1)：
```powershell
cd e:\G-AI-1\BilliardPathPractice
powershell -ExecutionPolicy Bypass -File .\build_apk.ps1
```
腳本會自動完成：
1. 下載可攜式 **JDK 17**、**Gradle 8.7** 與 **Android SDK Command-line Tools (API 34)** 至 `E:\AndroidToolchain`（避免佔用 C 槽空間）。
2. 自動接受 SDK 授權、寫入 `local.properties`。
3. 執行 `testDebugUnitTest`（單元測試）與 `assembleDebug`（打包）。
4. 將產出的 APK 自動複製至 `output\BilliardPathPractice-debug.apk`。

### 方案 B：GitHub Actions 雲端自動打包（不佔用本機空間）
根目錄已建立 `.github/workflows/build-billiard-apk.yml`：
* 推播至 GitHub 且異動到 `BilliardPathPractice/**` 時，或手動於 GitHub Actions 頁面點擊 **Run workflow**，即會在雲端執行測試並上傳 `BilliardPathPractice-debug-apk` Artifact 供直接下載。

### 方案 C：使用 Android Studio 開啟
1. 使用 Android Studio 選擇 **Open** -> 指向 `e:\G-AI-1\BilliardPathPractice`。
2. 等待 Gradle Sync 完成後，執行 `./gradlew test` 或 Build -> Build APK(s)。

---

## 合規與使用聲明

本專案設計定位為**撞球幾何物理學習、個人練球角度參考與 Android Overlay / MediaProjection 技術架構研究**。請勿將懸浮工具或畫面擷取功能用於違反第三方線上遊戲服務條款之用途。

