# 第 0 階段：手動設定與測試步驟

這份文件帶你一步一步把第 0 階段（技術驗證）跑起來。只驗證兩件事：

1. 小米手機上，精準鬧鐘在鎖螢幕、省電、重開機後誤差是否在 1 分鐘內。
2. Claude 寫入 Google Sheets 後，Apps Script 的 onChange 觸發器會不會觸發，手機幾分鐘內收不收得到 FCM 靜默訊號。

照順序做：A → B → C → D → E → F → G。每一步做完打勾。

---

## A. 建立 Google Sheets 檔案

- [ ] 到 Google 雲端硬碟建一個新的試算表，名稱例如「生活 APP 資料」。
- [ ] 建五個分頁，名稱分別是 `items`、`feed`、`mutes`、`watch`、`meta`（第 0 階段只會用到 `items`，但先建好）。
- [ ] 在 `items` 分頁第一列貼上欄位名稱（可以直接複製下面這行，貼到 A1）：

```
id	type	title	body	tags	start_at	end_at	all_day	remind_at	repeat	done	pinned	source	feed_id	updated_at	deleted
```

- [ ] 記下網址中 `/d/` 和 `/edit` 之間那串，就是試算表 ID（第 1 階段才會用到）。

## B. 建立 Firebase 專案（給 FCM 用）

Firebase 專案建立時會同時建一個 Google Cloud 專案，所以「Google Cloud 專案」這步也一起完成了。

- [ ] 打開 https://console.firebase.google.com ，按「建立專案」，名稱例如 `life-app`。Google Analytics 可以關掉（用不到）。
- [ ] 專案建好後，在專案首頁按 Android 圖示「新增應用程式」：
  - Android 套件名稱填 **`com.jaake.lifeapp`**（一定要一字不差）
  - 暱稱隨意，SHA-1 不用填
- [ ] 下載 **`google-services.json`**，存好，等一下 E 步驟會用。後面「新增 SDK」「下一步」的說明直接略過（程式已經寫好了）。
- [ ] 到「專案設定（齒輪）→ Cloud Messaging」，確認 **Firebase Cloud Messaging API (V1)** 顯示「已啟用」。如果是停用，旁邊的選單可以開啟。

### B-2. 產生服務帳戶金鑰（讓 Apps Script 能發推播）

- [ ] 「專案設定 → 服務帳戶」分頁 → 按「產生新的私密金鑰」→ 下載一個 JSON 檔。
- [ ] ⚠ 這個檔案等同發推播的密碼：**不要放進 GitHub repo、不要貼到聊天裡**。只會貼到 Apps Script 的「指令碼屬性」。

> Sheets API：第 0 階段不需要。第 1 階段 APP 要直接讀寫 Sheets 時，再到 Google Cloud Console 為同一個專案開啟 Sheets API 和 OAuth 授權。

## C. 設定 Apps Script

- [ ] 打開 A 建的試算表 →「擴充功能 → Apps Script」。
- [ ] 把編輯器裡預設的 `Code.gs` 內容全部刪掉，貼上 repo 裡 [`apps-script/Code.gs`](../apps-script/Code.gs) 的內容。
- [ ] 左邊齒輪「專案設定」→ 勾選「在編輯器中顯示『appsscript.json』資訊清單檔案」→ 回到編輯器，把 `appsscript.json` 換成 repo 裡 [`apps-script/appsscript.json`](../apps-script/appsscript.json) 的內容。
- [ ] 同一個「專案設定」頁往下 →「指令碼屬性」→「新增指令碼屬性」：
  - 屬性：`FCM_SERVICE_ACCOUNT_JSON`
  - 值：用記事本打開 B-2 下載的 JSON 檔，**整份內容**複製貼上
- [ ] 回到編輯器，上方函式選單選 `installTriggers` → 按「執行」。
  - 第一次會要求授權：選你的 Google 帳號 → 出現「Google 尚未驗證這個應用程式」→ 按「進階」→「前往（不安全）」→ 允許。這是你自己的程式，所以會有這個警告是正常的。
  - 下方執行記錄出現「已安裝 onChange 觸發器」就成功。
- [ ] 左邊鬧鐘圖示「觸發條件」，應該看到一個 `onSheetChange`、事件類型「變更時」的觸發器。

`sendTestSignal` 要等 APP 裝好（F 步驟）再執行。

## D. 小米手機設定（裝 APP 前先知道，裝好後再做）

APP 首頁的「1. 權限狀態」會幫你檢查大部分項目，並有按鈕直接跳到設定頁。以下是小米（MIUI / HyperOS）需要手動開的：

- [ ] **自啟動**：設定 → 應用程式 → 生活 APP (PoC) → 開啟「自啟動」。沒開的話重開機後鬧鐘不會被重新排回去。
- [ ] **省電策略**：同一頁 →「省電策略」→ 選「無限制」。
- [ ] **通知**：允許通知，並開啟「鎖定畫面通知」「懸浮通知」。
- [ ] **其他權限**：同一頁 →「其他權限」→ 允許「在鎖定畫面上顯示」和「後台彈出介面」。沒開的話鎖螢幕時鬧鐘只會響聲音，不會跳全螢幕畫面。
- [ ] **鎖定最近任務**（建議）：打開多工畫面，長按 APP 卡片 → 鎖頭圖示，避免被清背景。
- [ ] **精準鬧鐘**：Android 13 以上安裝即允許；APP 首頁若顯示 ❌ 再按「精準鬧鐘權限設定」。

設定名稱會因 MIUI / HyperOS 版本略有不同，找不到可以在設定裡搜尋關鍵字。

## E. 設定 GitHub Secrets

到 repo 頁面 → **Settings → Secrets and variables → Actions → New repository secret**。

| 名稱 | 必填 | 內容 |
| --- | --- | --- |
| `GOOGLE_SERVICES_JSON` | ✅ | 用記事本打開 B 下載的 `google-services.json`，整份內容貼上 |
| `ANDROID_KEYSTORE_BASE64` | 建議 | APP 簽章金鑰（.jks 檔）的 base64 內容 |
| `ANDROID_KEYSTORE_PASSWORD` | 建議 | 金鑰庫密碼 |
| `ANDROID_KEY_ALIAS` | 建議 | 金鑰別名 |
| `ANDROID_KEY_PASSWORD` | 建議 | 金鑰密碼 |

**為什麼建議設簽章金鑰**：沒設的話每次打包用的簽章都不一樣，手機上要先解除安裝舊版才能裝新版（鬧鐘和紀錄也會一起清掉）。設了之後新版可以直接覆蓋安裝。

產生簽章金鑰有兩種方式，選一種：

- **方式 1（最簡單）**：跟 Claude 說「幫我產生簽章金鑰」，由 Claude 在雲端環境產生，交給你 `release.jks` 和四個 Secret 值的文字檔；你再把文字檔內容貼進上表的四個 Secrets（Claude 的雲端環境無法直接寫入 GitHub Secrets）。
- **方式 2（自己做）**：在有 Java 的電腦上執行：

```bash
keytool -genkeypair -v -keystore release.jks -alias lifeapp -keyalg RSA -keysize 2048 -validity 10000
```

```bash
base64 -w0 release.jks
```

  第二行的輸出貼進 `ANDROID_KEYSTORE_BASE64`，其餘三個填你剛設定的密碼和別名（`lifeapp`）。`release.jks` 自己備份好，不要放進 repo。

> 這個 repo 是**公開**的：公開 repo 用 GitHub 提供的 runner 跑 Actions 不用錢。但 Releases 裡的 APK 任何人都下載得到，APK 內含 `google-services.json`（Firebase 用戶端設定，本來就會被打包進 APP，不是密碼；服務帳戶金鑰才是密碼，它只在 Apps Script 裡）。如果不想公開，可以把 repo 改成私人。

## F. 打包並安裝 APK

- [ ] Secrets 設好後，到 repo 的 **Actions → Build APK → Run workflow** 手動跑一次（或 PR 合併進 main 也會自動跑）。
- [ ] 跑完後到 repo 的 **Releases**，最新一筆「第 0 階段 PoC #N」裡有 `lifeapp-poc-N.apk`，用手機瀏覽器點下去下載。
- [ ] 安裝時小米會問是否允許瀏覽器「安裝未知應用程式」，允許即可。
- [ ] 打開 APP，允許通知。確認「1. 權限狀態」全部 ✅，且「已訂閱 FCM topic「sync」」是 ✅（要有網路）。
- [ ] 做完 D 步驟的小米設定。

## G. 測試與驗收

APP 首頁的「4. 紀錄」會自動記下每次鬧鐘的誤差秒數、每次收到訊號的延遲。全部測完後按「複製全部紀錄」，貼給 Claude 一起看結果。

### G-1. 精準鬧鐘（驗收：每項誤差都在 1 分鐘內）

| # | 測試 | 做法 |
| --- | --- | --- |
| 1 | 基本 | 按「1 分鐘後響」，APP 開著等 |
| 2 | 鎖螢幕 | 按「5 分鐘後響」，馬上鎖螢幕放著，看會不會亮螢幕跳鬧鐘 |
| 3 | 省電模式 | 開啟手機的「省電模式」，再做一次 #2 |
| 4 | 長時間休眠 | 睡前用「指定時間…」排隔天早上，手機整晚不碰 |
| 5 | 重開機 | 按「30 分鐘後響」→ 重開機 → **不要**打開 APP → 等它響。紀錄裡應該有「開機後重排」 |
| 6 | 清背景 | 排 5 分鐘後，在多工畫面把 APP 滑掉（沒鎖定的情況下） |

### G-2. FCM 訊號（驗收：Claude 寫入後幾分鐘內手機收到）

| # | 測試 | 做法 | 看哪裡 |
| --- | --- | --- | --- |
| 1 | 發送通道 | Apps Script 編輯器執行 `sendTestSignal` | 手機跳「收到同步訊號」通知，APP 的 FCM 紀錄有延遲秒數 |
| 2 | 手動編輯 | 在試算表 `items` 隨便打一格字 | 同上；Apps Script 執行 `showFireLog` 應看到 `onChange EDIT` |
| 3 | **Claude 寫入** | 在 Claude Project（已接 Google Sheets 連接器）請它在 `items` 新增一列測試資料 | 執行 `showFireLog` 看有沒有新的一筆 onChange；手機有沒有收到 |
| 4 | 鎖螢幕久放 | 手機鎖螢幕放 30 分鐘以上（進入 Doze 休眠）後再做 #1 或 #3 | 延遲是否變長；優先權有沒有顯示「高→一般」（代表被降級） |

**如果 #3 的 onChange 沒有觸發**（`showFireLog` 沒有新紀錄）：

- [ ] 在 Apps Script 執行 `installFallbackTrigger`，改成每分鐘檢查檔案修改時間。
- [ ] 再做一次 #3，這次 `showFireLog` 應出現 `poll MODIFIED`，延遲大約 1～2 分鐘內。
- [ ] 把結果告訴 Claude，規格書「即時同步」一節會依結果更新。

測試期間不想一直跳通知，可以在 APP 關掉「收到訊號時跳測試通知」，紀錄照樣會寫。

### 回報

全部測完，把「複製全部紀錄」的內容和 `showFireLog` 的輸出貼給 Claude，一起判斷是否通過第 0 階段、要不要改用備案。

---

## 仍待查證（不影響第 0 階段動工）

- FCM 是否完全免費、有無用量上限：尚未查證。
- Apps Script 定時觸發器的每日執行額度：尚未查證；備案每分鐘跑一次，測試期間先觀察「執行項目」有無錯誤。

---

## 測試結果（2026-11-30）

測試機：Xiaomi 2407FPN8EG，Android 16（API 36）。權限全部開啟，自啟動已開。

| 測試 | 結果 |
| --- | --- |
| G-1 #1 鬧鐘 1 分鐘 | 誤差 0.0 秒 ✅ |
| G-1 #2 鎖螢幕 5 分鐘 | 誤差 0.0 秒 ✅ |
| G-1 #5 重開機 | 開機（未解鎖）時就已重排，誤差 +0.2 秒 ✅ |
| G-2 #1 `sendTestSignal` | 延遲 0.9 秒，優先權 高→高 ✅ |
| G-2 #2 手動編輯 | onChange EDIT，延遲 0.8 秒 ✅ |
| G-2 #3 API 寫入（Claude 的 Google Sheets 連接器新增一列） | onChange INSERT_ROW，寫入後約 3～4 秒觸發，手機收到 ✅ |
| G-1 #3、#4、#6，G-2 #4 | 尚未測（省電模式、整夜、清背景、長時間鎖螢幕） |

結論：第 0 階段兩項驗收標準都達成，onChange 不需要改用備案。尚未測的項目在第 1 階段使用期間持續觀察。
