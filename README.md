# life-Information-app

自用的整合型生活 Android APP：記事、提醒、行事曆、演唱會與特價通知，資料存在 Google Sheets。

- 規格書：[docs/SPEC.md](docs/SPEC.md)
- 目前進度：**第 2 階段 特價通知**（每天抓三商巧福特價、兩段通知、沒興趣封鎖）
- 第 0 階段（技術驗證，已通過）：[docs/PHASE0_SETUP.md](docs/PHASE0_SETUP.md)
- 第 1 階段設定與驗收：[docs/PHASE1_SETUP.md](docs/PHASE1_SETUP.md)
- 第 2 階段設定與驗收：[docs/PHASE2_SETUP.md](docs/PHASE2_SETUP.md)

## 目錄

| 路徑 | 內容 |
| --- | --- |
| `app/` | Android APP（Kotlin、Jetpack Compose） |
| `apps-script/Code.gs` | onChange 觸發器 → 發 FCM 同步訊號 |
| `apps-script/Api.gs` | 網頁 API：APP 讀寫 items／沒興趣、Actions 寫入特價消息 |
| `scrapers/` | 每日特價抓取（Python，只用標準函式庫）與單元測試 |
| `.github/workflows/deals.yml` | GitHub Actions 每天跑特價抓取 |
| `.github/workflows/android.yml` | GitHub Actions 打包 APK 並發布到 Releases |
