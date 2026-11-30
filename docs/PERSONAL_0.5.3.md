# PhotoKeyframeRecorder v0.5.3 個人本機 API 版

## 安裝
1. 將 `PhotoKeyframeRecorder-v0.5.3.apk` 傳到自己的手機，從 Android 檔案管理員開啟並按照系統安裝提示。它與本機既有 v0.5.2 直裝包同套件／同簽章，較高 versionCode 11，已在隔離模擬器覆蓋升級保留既有錄音。若手機的 App 來自 Google Play 或另一簽章，請不要為此解除安裝（可能遺失資料）；先核對簽章。
2. 未連電腦或未配對也能正常錄音、拍照及自動本機保存。個人版不會向 GitHub 備份、上傳或查更新；舊 GitHub 排程無網路 no-op，原資料不刪。以後更新可手動選取同套件、同簽章、更高版本的 APK，經 Android 系統確認。舊 Drive 管理仍保留，沒有自動新增新錄音備份。

## 開啟真實本機語音及 AI（在這台 Windows）
1. 解壓 `Windows本機API.zip` 到一個本機資料夾。包內含官方多語 Whisper Tiny 模型及啟動檔，沒有任何使用者金鑰。這台 Windows 已實測 Python 3.12、支援 whisper 的 FFmpeg、LM Studio `qwen3-vl-2b-instruct` 既有模型可用，不需付費或下載大型模型。雙擊 `START_LOCAL_API.cmd`，或在 PowerShell 執行 `./START_LOCAL_API.ps1`；後者在既有 LM Studio 停止時嘗試正常啟動 localhost API。保持視窗開啟；顯示一次性八位配對碼，五分鐘有效，不是長期金鑰。
2. 以 USB 接自己手機，在本人手機正常批准 Android USB 偵錯授權。Windows PowerShell 執行 `./CONNECT_PHONE.ps1`，確認選到本人手機並輸入 YES。等效指令 `adb -s <已確認的手機序號> reverse tcp:18765 tcp:18765`，只轉發裝置 loopback 到電腦 loopback，不是把手機自己的 127.0.0.1 當成 Windows，也不開公網。未經授權的手機不要連接。App 不會在未配對時傳送資料。
3. App 錄音工作台選 Windows 本機，按「配對 Windows 本機語音與 AI API」，輸入電腦視窗的一次性碼。配對長期憑證只由本機服務 Windows CurrentUser DPAPI 和 App Android Keystore 儲存，不需輸入或複製長期 key。重新啟動同一電腦和 App 通常保留配對；更換裝置或移除授權再配對。保持 USB 連接與本機 API。
4. 每次需要即時字幕時，在開始錄音前開啟「下一次：即時 PCM 錄音（實驗 WAV）」，開始錄音後個別開啟即時字幕及 AI 解讀。單一麥克風先保存 WAV，再非阻塞送實時語音窗。本機 Whisper 約每 6 秒定稿（不是 NVIDIA 的臨時串流）；AI 解讀最近定稿文字、指回原句及時間，不是老師原話。音訊和字幕不走公網；若本機 AI 停止，錄音仍照常保存。Whisper Tiny 有辨識錯字，LLM 可能解讀有誤，原音訊及原句為準。
5. 舊錄音引擎仍是預設。PCM 是實驗功能：WAV 比 AAC 大（44.1 kHz mono 約 5.3 MB/分鐘）、目前不支援藍牙／定位／跳過靜音；未完成真機一整堂長時驗收。離線播放器中的 Whisper 功能仍保留。停止 API：電腦視窗 Ctrl+C，若要清除裝置 USB 轉發，以 `./CONNECT_PHONE.ps1 -Disconnect` 明確選自己的手機。

## NVIDIA 選項
官方頁目前沒有可核實的本人已登入帳號或專用 API key，沒有申請付費服務、接受新條款、把 key 放進任何文件或 APK。個人版仍保留獨立的 NVIDIA 選項：若本人日後在官方頁正常取得免費合規授權，可在 App 播放器的 NVIDIA 金鑰管理設定，並在錄音前選 NVIDIA。這是選擇性雲端送音訊，不是上述本機 API。正式 NVIDIA 辨識、免費配額及延遲尚未驗證。**不需要 NVIDIA 才能使用已實測的本機 API。**

## 實測與限制
- 2026-11-30：Windows LM Studio API 模型列表 HTTP 200、真模型合成句概念解讀可用。既有 FFmpeg 的 Whisper filter 搭配 SHA-256 已驗證的 `ggml-tiny.bin` 真實識別合成中文；沒有使用真課堂資料。
- Android API35 隔離模擬器實際通過 USB-loopback 的同一個 relay、一次性配對、Keystore、六秒分段 speech tap → 真 Whisper → 真 LM Studio。最終合成中文測試含 6 秒實時播放共 7.179 秒。字幕「牛頓地二運動定律指出，利等於質量成以加速度」含辨識錯字；AI 解讀「牛頓第二運動定律指出，物體所受的合力等於其質量乘以加速度。」成功關聯概念（AI 非原話）。沒有 mock 當作真模型結果。
- 正式個人版的實際 UI 配對成功，字幕和 AI 可獨立開關。停錄保存 22.046 秒 WAV、22.036 秒 MP4，無額外位置選擇器。原 v0.5.2 WAV 覆蓋升級前後 SHA-256 完全相同。手動更新 APK 匯入的 Android instrumentation 測試：同簽章高版本接受，錯簽章／同版本拒絕。
- 只有測試模擬器，未安裝或控制使用者真機；真機 USB 授權及配對需要本人確認。Windows 服務只 bind 127.0.0.1；測試轉發與測試服務均已關閉，原 LM Studio localhost 服務仍保留。LM Studio 自身可能按原本設定保留本機請求日誌；本 relay 不寫入音訊／字幕／token 日誌。
