# 照片關鍵幀錄音 · 公開版介面更新

基線為公開提交 `761b9ef46b6875147c1646ec1d83e5324483fee9`。共用原生配色與形狀覆蓋公開版頁面及桌面小工具。修正錄音清單排序選單沒有先收合再開啟表單、選取時返回會離開清單，以及缺少公開 OAuth 設定時登入按鈕仍可點擊的問題。

| ImgGen 參考 | 原生畫面 |
| --- | --- |
| [開始與清單](pkr-home.png) | 啟動、帳號與權限、空白及有內容的錄音清單 |
| [錄音](pkr-recording.png) | 待機、錄音中、暫停、保存、放棄與錯誤 |
| [播放與編輯](pkr-playback.png) | 播放器、裁切、放棄修改、轉錄進度及結果 |
| [錄音庫](pkr-library.png) | 搜尋、篩選、多選、分類、回收筒和確認 |
| [設定與小工具](pkr-settings.png) | 外觀、音訊、位置、說明、備份入口與桌面小工具 |

圖稿中的示意文案以公開版實際功能為準。公開版沿用既有的首次帳號與 Drive 授權流程。

## 驗收

- `:app:assembleDirectDebug`、`:data:recorder:testDebugUnitTest` 和 `:feature:recordings:assembleDebugAndroidTest` 完成。3 個錄音單元測試通過。
- Android 15 專用模擬器的 2 個 Compose 夾具測試通過，涵蓋選單開啟排序表單、實際選取排序，及返回鍵清除多選並留在清單。
- 公開 Debug APK 走查首次使用條款與缺少 OAuth 時的明確停用狀態。見 [實測圖](qa/)。
- Google 登入、Drive、真機、正式簽章、錄音和轉錄全流程未在公開版離線夾具實測。
