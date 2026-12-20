# Rhythm Doctor Mobile

一个面向 Android 的轻量化《节奏医生》玩法实验项目，目标设备优先考虑中端 Android 手机。

## 当前原型（0.1.0）

- Android 原生界面（Jetpack Compose），极简深色画面。
- 通过系统文件选择器导入 .rdzip、.zip 或 .rdlevel。
- 解压谱包并读取 main.rdlevel（或包内第一个 .rdlevel）。
- 初步识别 AddClassicBeat、AddFreeTimeBeat、AddOneshotBeat 与 BPM 变化。
- 基础单键点击判定与分数显示。
- GitHub Actions 自动构建 Debug APK。

## 已知限制

这只是第一阶段原型，不代表完整兼容 Rhythm Doctor：
- 当前只处理基础节拍事件；复杂事件、条件分支、变速细节、Swing、tick、2P、角色与视觉事件尚未实现。
- 当前音频播放仅尝试读取谱包中 PlaySong 引用的本地音频；尚未完整处理资源引用、偏移与音量。
- 在线谱面浏览/下载、谱面库管理、校准设置、判定统计图尚未接入。
- 手机实际音频延迟和触控延迟必须在真机测试后校准，不能仅靠模拟器判断。

## 构建

GitHub Actions -> Build Rhythm Doctor Mobile APK。成功后下载 RhythmDoctorMobile-debug-apk artifact。

## 开发路线

1. 完成 RDZIP 资源解析和节拍时间轴校准。
2. 做低延迟音频时钟、触控采样和可调判定窗口。
3. 增加在线谱面目录、搜索、下载、缓存和离线收藏。
4. 扩展复杂谱面事件兼容与真机性能优化。
