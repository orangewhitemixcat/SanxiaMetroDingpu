# 三峽往頂埔 — 新北捷運三鶯線列車倒數 App

極簡 Android App，專注顯示**新北捷運三鶯線「LB06 三峽站 ➔ 往頂埔」**最近一班列車的預估到站時間（分鐘）。

## 功能特色
- 串接交通部 TDX API（`Rail/Metro/LiveBoard/NTMC`，篩選 `StationID eq 'LB06'` 與往頂埔方向）。
- 自動快取 OAuth 2.0 Bearer Token（遇到 401 自動重新換發）。
- 前景每 20 秒自動更新，退到背景自動暫停輪詢省電，亦支援一鍵手動刷新。
- 支援兩種 TDX 金鑰設定方式：
  1. **App 內直接輸入**：點右上角「設定金鑰」，儲存於手機本機，不需寫死在程式碼內。
  2. **GitHub Actions Secrets 注入**：在 Repo 的 `Settings > Secrets and variables > Actions` 新增 `TDX_CLIENT_ID` 與 `TDX_CLIENT_SECRET`，編譯出來的 APK 安裝後即可直接使用。

## 免裝 Android Studio：使用 GitHub Actions 自動編譯 APK
1. 在 GitHub 建立一個新 Repository（Private 或 Public 皆可）。
2. 在本專案目錄執行：
   ```bash
   git init
   git add .
   git commit -m "Initial commit: Sanxia to Dingpu metro countdown app"
   git branch -M main
   git remote add origin https://github.com/<你的帳號>/<你的Repo名稱>.git
   git push -u origin main
   ```
3. 推送完成後，打開 GitHub Repo 上方的 **Actions** 分頁，等待 `Build Android APK` 跑完（約 1～2 分鐘）。
4. 點進該次執行結果，在最下方的 **Artifacts** 下載 `SanxiaMetroDingpu-debug-apk`，解壓縮取得 `app-debug.apk` 傳到手機安裝即可。

## 圖示檔案說明
Launcher PNG 圖示以 base64 文字檔（`*.png.b64`）存放在 repo 中，GitHub Actions 編譯前會自動還原（還原後編碼檔會被移到 `.restored-icons-backup/`，避免與 PNG 構成重複資源）；本機編譯前請先執行 `bash restore-icons.sh`。
