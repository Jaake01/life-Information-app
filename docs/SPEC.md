# 整合型生活 APP 規格書

2026-11-30 · Jaake

## 目標與範圍

做一個自用 Android APP（小米手機），把記事、提醒、行事曆、演唱會通知和特價通知放在同一處；資料存在 Google Sheets，讓 Claude Project 和 CC 也能新增、管理。

- 只在自己的 APP 看，不同步到手機內建 Google 日曆。
- 鬧鐘、行事曆提醒、任務提醒要準時；演唱會和特價資訊晚幾小時沒關係。
- 沒網路時也要能看、能新增，連上網再同步。
- 分兩階段：第一階段做記事、行事曆、提醒的核心；第二階段加演唱會和特價，之後再慢慢加其他資訊來源。

## 系統架構

Google Sheets 是唯一的資料來源；Claude Project、CC、GitHub Actions 都寫進這裡，APP 從這裡同步。

```
Claude Project ─┐
Claude Code ────┼──寫入──> Google Sheets <──雙向同步──> Android APP
GitHub Actions ─┘               │                          ^
      │                    有變動│                          │叫 APP 同步
      │                         v                          │
      │                    Apps Script ──────────────> FCM 推播
      └──────────── 抓到新消息也直接推播 ──────────────────┘
```

任何一邊寫入 Sheets，Apps Script 就透過 FCM 叫手機同步；鬧鐘由手機本機觸發，所以準不準時不受網路影響。

## 資料表結構

一個 Google Sheets 檔案，分五個分頁。每一列都要有 `id`、`updated_at`、`deleted`，同步和衝突處理靠這三欄；刪除只把 `deleted` 設成 TRUE，不真的刪列。時間一律用 ISO 8601 加時區（例：2026-12-20T14:30:00+08:00）。

| 分頁 | 用途 | 主要欄位 |
| --- | --- | --- |
| items | 記事、任務、行程、鬧鐘全放這裡 | id、type（note / task / event / alarm）、title、body、tags、start_at、end_at、all_day、remind_at、repeat（RRULE 重複規則，例：FREQ=WEEKLY;BYDAY=MO）、done、pinned（釘在通知欄）、source（app / claude / actions）、feed_id、created_at、updated_at、deleted、color（便條底色，可空白） |
| feed | 抓到的演唱會與特價消息 | id、kind（concert / deal）、dedupe_key（去重用）、title、artist_or_brand、venue、event_date、sale_start、deal_start、deal_end、price、url、source_name、first_seen、stage（new / news_sent / start_sent）、updated_at、deleted |
| mutes | 「沒興趣」封鎖清單 | id、scope（event / artist / brand）、value、created_at、updated_at、deleted |
| watch | 要追蹤的來源與關鍵字 | id、kind、keyword（例：三商巧福）、region（雙北）、enabled、updated_at、deleted |
| meta | 變更版本號，給即時同步判斷用 | key、value |

## APP 功能需求

所有提醒都在手機本機排程，不靠網路觸發；網路只負責把資料同步進來。

**記事與任務**

- 便條式記事（類似 Google Keep）、可打勾的任務（類似 Google Tasks）。
- 分類與標籤，可用標籤篩選。
- 任一筆可「釘在通知欄」：常駐通知（ongoing notification，滑不掉的通知），鎖定畫面也看得到。

**行事曆與提醒**

- 月、週、日三種檢視；行程、任務到期日、演唱會開賣、特價期間都顯示在上面，以顏色區分。
- 重複提醒：每天、每週、每月、每年，用 RRULE 存；只排下一次，響完再排下一次。
- 鬧鐘用系統精準鬧鐘（exact alarm，準時觸發的系統鬧鐘）；重開機後要自動把未來的提醒重新排回去。
- 待驗證：Android 新版對精準鬧鐘需要額外權限，小米系統的省電策略會不會延遲它，第一階段要實機測試。

**離線與同步**

- 手機本機有一份完整資料庫，沒網路也能看、能新增、能改。
- 同步時機：打開 APP、收到同步訊號、每 30 分鐘背景一次、網路恢復時。
- 衝突規則：同一筆兩邊都改過，以 `updated_at` 較晚的為準；被蓋掉的舊版本存進「衝突紀錄」，可以手動還原。
- 做法（第 1 階段決定）：APP 透過綁在試算表上的 Apps Script 網頁 API 讀寫 items，用 API 金鑰保護，手機不用登入 Google。APP 記住每筆上次看到的 `updated_at`，上傳時一起送出；試算表上的版本若在那之後被改過，就依上面的規則判斷誰贏。

**資訊卡片（演唱會、特價）**

- 每張卡片三個按鈕：「沒興趣這場」、「不再通知這位歌手／品牌」、「加入行事曆」。
- 按下沒興趣就寫一筆進 mutes，之後的抓取程式會跳過。

## 資訊通知需求

每則消息最多通知兩次：第一次是剛收到消息，第二次是開始售票或特價開始；封鎖過的就不再通知。

**演唱會**

- 範圍：雙北場館，不限歌手；場館名單放在 watch 分頁，可以自己增減。
- 第一次通知：發現新場次時推播。如果消息裡有開賣時間，自動在 items 建一筆「開賣提醒」，鬧鐘在開賣時間準時響。
- 第二次通知：開賣時間到。這由手機本機鬧鐘負責，所以會準時。
- 「沒興趣」兩種：只封鎖這一場（同時取消它的開賣提醒），或封鎖這位歌手以後所有場次。
- 候選資料來源：KKTIX、拓元、ibon、遠大售票等售票網站。哪些能穩定抓到、會不會被擋，還沒測試。

**特價**

- 起步：三商巧福。之後在 watch 加關鍵字就能追其他店。
- 已查證：三商巧福特價常見但每次只有一週左右，例如 5 月週年慶到 5/20（https://udn.com/news/story/7270/9499445）、11/16–11/21 半筋半肉牛肉麵 139 元（https://www.mirrormedia.mg/external/setn_1939690）。這些消息主要出現在新聞和美食媒體；官網和 FB 還沒查。
- 推論：用新聞關鍵字搜尋當來源比抓 FB 容易，每天抓一次就不會錯過。
- 做法（第 2 階段決定）：來源用 Bing 新聞 RSS（有摘要、原始網址）加 Google 新聞 RSS（只有標題）；日期和價格用免費的文字規則判讀，不用 AI。2026-12-01 實測 Bing 摘要多半直接寫出「即日起至11月21日」這類期間。判讀不到日期時仍發第一次通知，但不排開始當天的提醒。GitHub Actions 透過 Apps Script 網頁 API 寫入（不另外申請 Sheets 授權），推播也由 Apps Script 發。細節見 docs/PHASE2_SETUP.md。
- 第一次通知：發現特價消息時。第二次通知：特價開始當天早上（時間可設定），一樣由本機鬧鐘負責。
- 特價期間顯示在行事曆上。

**擴充方式**

- 每個資料來源是一支獨立小程式，輸出同一種格式的 feed 列。新增來源不用改 APP。
- 去重：同一個 `dedupe_key` 只通知一次，不同媒體報同一則特價不會重複推播。

## 即時同步（方案 B）

Sheets 一有變動，就送一則靜默訊號叫手機馬上同步；手機同步後自己排鬧鐘。這段不經過 Claude，不消耗 token。

**做法**

1. APP 接 FCM（Firebase Cloud Messaging，Google 的推播通道），收「去同步」的靜默訊號，不跳通知。
2. Sheets 裡掛一支 Apps Script（Google 試算表內建的自動化程式），偵測到變動就發 FCM 訊號。
3. GitHub Actions 寫完演唱會或特價後，直接發 FCM 給手機，不用等 Apps Script。
4. 保底：APP 仍每 30 分鐘背景同步一次，訊號沒到也不會漏。

**已查證**

- Google 官方文件：程式執行和 API 請求不會觸發簡單觸發器（例如 onEdit），只有人手動修改才會。https://developers.google.com/apps-script/guides/triggers
- 社群測試回報：可安裝的 onChange 觸發器能偵測到透過 Sheets API 的修改，但也有人回報不會觸發，說法不一。https://gist.github.com/tanaikech/5388797761cb92cf1fe325e939c10b25 、https://groups.google.com/g/google-apps-script-community/c/Hjhhe1NtWYQ
- ntfy 文件提到，FCM 是 Google 官方認可、推播到 Android 的方式。https://docs.ntfy.sh/subscribe/phone

**第 0 階段實測（2026-11-30，Xiaomi 2407FPN8EG，Android 16）**

- 透過 Sheets API 寫入（Claude 的 Google Sheets 連接器新增一列）會觸發可安裝的 onChange，changeType 是 INSERT_ROW；寫入到觸發約 3～4 秒，手機隨後收到訊號。定時檢查的備案目前用不到，程式保留但不安裝。
- 手動編輯試算表會觸發 onChange（EDIT），手機收到訊號的延遲 0.8～0.9 秒，優先權維持「高」，沒有被降級。

**待驗證**

- Claude Project 的連接器是否和上面測試用的連接器一樣走 Sheets API；預期相同，第 1 階段實際用 Claude Project 寫入時順便確認。
- 小米手機在省電模式、清背景、長時間鎖螢幕（Doze）下，收 FCM 訊號會不會延遲。
- FCM 是否免費、有沒有用量上限，還沒查。

## Claude 管理行程的寫入規範

這段要貼進 Claude Project 的指示裡，讓每次寫入的格式都一致、APP 讀得懂。

1. 只在指定的那個 Sheets 檔案操作，只改 items、mutes、watch 三個分頁；feed 由抓取程式負責。
2. 新增：在最後加一列，`id` 用新的 UUID（通用唯一識別碼），`source` 填 claude，`created_at` 和 `updated_at` 填現在時間，`deleted` 填 FALSE。
3. 修改：用 `id` 找到那一列，只改要改的欄位，同時更新 `updated_at`。
4. 刪除：把 `deleted` 設成 TRUE 並更新 `updated_at`，不要刪列。
5. 時間一律寫成 +08:00 的 ISO 8601；沒說幾點的行程，`all_day` 填 TRUE。要準時響的提醒寫在 `remind_at`；`type` 填 alarm 會全螢幕響鈴，其他類別是一般提醒通知。
6. 寫入前先把要寫的內容列給使用者確認；寫完回報實際寫了哪幾列。

建議：叫 Claude 新增的提醒，至少留 2 分鐘給同步。第 0 階段實測從寫入到手機收到訊號只要幾秒；2 分鐘是留給網路不穩和手機同步的餘裕，省電情境測完再調整。

## 開發階段與驗收

先測風險最高的兩件事（小米手機上鬧鐘準不準、Claude 寫入後訊號到不到），再蓋功能。

| 階段 | 內容 | 驗收標準 |
| --- | --- | --- |
| 0 技術驗證 | 最小 APP：一個鬧鐘 + 一段 FCM 接收；Sheets + Apps Script | 螢幕鎖定、省電、重開機後鬧鐘誤差在 1 分鐘內；Claude 寫入後手機幾分鐘內收到訊號 |
| 1 核心 | 記事、任務、標籤、通知欄釘選、行事曆、重複提醒、離線同步 | 飛航模式新增 3 筆，恢復網路後全部出現在 Sheets；兩邊同改一筆時留下衝突紀錄 |
| 2 特價 | GitHub Actions 每天抓三商巧福特價、兩段通知、沒興趣封鎖 | 一次實際特價活動中，收到消息通知和開始當天的提醒，且不重複 |
| 3 演唱會 | 售票網站來源、雙北場館篩選、自動建開賣鬧鐘 | 新公告的雙北場次有通知，開賣時間準時響鐘 |

**使用者要準備的**

- [ ] 建一個專用的 Google Sheets 檔案
- [ ] Google Cloud 專案，開 Sheets API 與授權
- [ ] Firebase 專案（給 FCM 用）
- [ ] GitHub repo；公開或私人要看 Actions 免費額度（還沒查），金鑰一律放 Secrets
- [ ] 小米手機：開啟自啟動、省電設「無限制」、允許精準鬧鐘

APK 由 GitHub Actions 打包，手機直接下載安裝。
