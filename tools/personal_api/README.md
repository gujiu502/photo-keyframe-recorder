# Windows 個人語音及解讀 API

在 RTX 5070 Ti Windows 電腦解壓整個包，不需要修改防火牆或開公開端口。啟動 `START_LOCAL_API.cmd`（既有 LM Studio 已運行），或 `START_LOCAL_API.ps1`（必要時嘗試正常啟動 LM Studio 的 localhost 服務）。服務固定聽 127.0.0.1:18765，顯示一次性八位配對碼。使用 `CONNECT_PHONE.ps1` 明確認明並授權自己的 USB Android 裝置，執行 ADB reverse。手機 App 配對後即可啟用本地語音及 AI。Ctrl+C 停止本服務；`CONNECT_PHONE.ps1 -Disconnect` 移除指定 USB 轉發。

依賴：本機已裝 Python 3.12、含 whisper.cpp filter 的 FFmpeg，以及已有的 LM Studio 模型 qwen3-vl-2b-instruct（127.0.0.1:1234 API）。不用下載新的大型 LLM，不需付費、雲端或 NVIDIA API key。若 LM Studio 不可用，Whisper 語音仍可工作。包內 ggml-tiny.bin 是 App 原定的官方多語 Tiny 模型（77,691,713 bytes），每次啟動驗證 SHA-256 `be07e048e1e599ad46341c8d2a135645097a538221678b7acdd1b1919c6e1b21`，來源 https://huggingface.co/ggerganov/whisper.cpp/resolve/80da2d8bfee42b0e836fc3a9890373e5defc00a6/ggml-tiny.bin ，Whisper/whisper.cpp 的授權附於包中。

長期配對憑證在實際啟用時產生並由本人 Windows CurrentUser DPAPI 儲存；Android 配對後由 Keystore 保護。發行包不含配對碼、金鑰、憑證、測試音訊、簽章私鑰或實際課堂資料。請只在您信任的電腦和本人手機上使用。
