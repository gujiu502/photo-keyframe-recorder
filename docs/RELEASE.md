照片關鍵幀錄音 v0.5.1（私人／本機流程測試版），支援 Android 10 以上。

- 停錄後先保留本機音訊，MP4 由背景工作自動儲存到固定課程資料夾，不再彈出停錄後的位置選擇器。
- 私人 GitHub 備份及直裝更新使用各自獨立的 Keystore 授權；新錄音 ZIP 備份僅允許指定私人庫，舊 Drive 保留。
- 即時字幕及 AI 解讀提供獨立控制與測試橋接；現有 MediaRecorder 尚無安全即時 PCM 輸出，實際即時辨識／解讀尚不可用。本機 Whisper 與原有錄音後 NVIDIA 辨識不變。

部署及限制詳見 [PRIVATE_LOCAL_0.5.1.md](PRIVATE_LOCAL_0.5.1.md)。
