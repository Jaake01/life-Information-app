# life-Information-app

整合型生活 Android APP：今天總覽、記事、待辦、行事曆、鬧鐘、特價通知。資料存在手機，也能和自己的 Google Sheets 同步。

- 規格書：[docs/SPEC.md](docs/SPEC.md)
- 目前進度：**第 1 階段 核心功能**（0.2 版）與 **第 2 階段 特價通知**（每天抓三商巧福特價、兩段通知、沒興趣封鎖）；第 3 階段（演唱會）還沒開始
- **從 0.1 升級、操作說明：[docs/V0.2_UPGRADE.md](docs/V0.2_UPGRADE.md)**
- 第 0 階段（技術驗證，已通過）：[docs/PHASE0_SETUP.md](docs/PHASE0_SETUP.md)
- 第 1 階段設定與驗收：[docs/PHASE1_SETUP.md](docs/PHASE1_SETUP.md)
- 第 2 階段設定與驗收：[docs/PHASE2_SETUP.md](docs/PHASE2_SETUP.md)

## 目錄

| 路徑 | 內容 |
| --- | --- |
| `app/` | Android APP（Kotlin、Jetpack Compose） |
| `apps-script/Code.gs` | onChange 觸發器 → 發 FCM 同步訊號與特價通知 |
| `apps-script/Api.gs` | 網頁 API：APP 讀寫 items／沒興趣、Actions 寫入特價消息 |
| `scrapers/` | 每日特價抓取（Python，只用標準函式庫）與單元測試 |
| `.github/workflows/deals.yml` | GitHub Actions 每天跑特價抓取 |
| `.github/workflows/android.yml` | GitHub Actions 打包 APK 並發布到 Releases |

圖示使用 [Material Symbols](https://github.com/google/material-design-icons)（Apache License 2.0）。
