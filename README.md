# life-Information-app

自用的整合型生活 Android APP：記事、提醒、行事曆、演唱會與特價通知，資料存在 Google Sheets。

- 規格書：[docs/SPEC.md](docs/SPEC.md)
- 目前進度：**第 0 階段 技術驗證**（精準鬧鐘 + FCM 靜默訊號）
- 第 0 階段設定與測試步驟：[docs/PHASE0_SETUP.md](docs/PHASE0_SETUP.md)

## 目錄

| 路徑 | 內容 |
| --- | --- |
| `app/` | Android APP（Kotlin），第 0 階段測試畫面 |
| `apps-script/` | 綁在試算表上的 Apps Script：onChange → 發 FCM |
| `.github/workflows/android.yml` | GitHub Actions 打包 APK 並發布到 Releases |
