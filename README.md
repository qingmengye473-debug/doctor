# Rhythm Doctor Mobile

一个面向 Android 手机的《节奏医生》风格玩法实验项目。目标设备优先考虑中端 Android 手机，视觉与判定分层，避免动画帧率影响点击判定。

## 当前原型

- Android 原生界面（Jetpack Compose）。
- 导入 .rdzip、.zip 或 .rdlevel；在线搜索 Rhythm Café 已审核谱面，下载后可离线载入。
- 解包并读取 main.rdlevel，解析基础 BPM、PlaySong BPM、每小节拍数变化。
- Classic Beat 按 Tick 展开七个脉冲，目标为第七拍。
- Free Time 读取 AddFreeTimeBeat 与 PulseFreeTimeBeat 的起始脉冲、推进/回退/指定脉冲/移除，并把第七脉冲作为目标。
- 固定行式节奏区域；游戏区域可直接点击，判定逻辑独立于 Canvas 绘制。
- 音频时间优先读取 Android MediaPlayer 的 MediaTimestamp 锚点；不可用时回退到播放器位置或单调系统时钟。
- 提供 -150 ms 至 +150 ms 触控校准滑块，设置保存在本机。
- 自定义壁纸可选、可恢复默认并做解码降采样；壁纸不参与判定。
- GitHub Actions 自动构建 Debug APK，并独立验证在线谱包下载。

## 当前限制（请注意）

这仍是早期玩法原型，不是完整的 Rhythm Doctor 移植，也不保证所有社区谱面可玩：
- Free Time 当前是按已识别事件进行基础序列解析；复杂重叠模式、特殊判定、Hold 等仍未完整实现。
- Oneshot 目前只保留事件原始时间，尚未实现 Ready/Get/Set/Go cue 与循环模式；Swing、Syncopation、条件分支也未实现。
- 当前铺面是轻量化的固定行视觉骨架，尚未实现原作完整角色、心脏、动画、主题、背景/前景、特效与关卡演出。
- PlaySong 资源定位、歌曲 offset/音量/音高、多个音轨和音效事件仍需完善。
- 触控校准目前是手动补偿；不同手机、蓝牙耳机和扬声器的真实延迟必须真机测量。
- CI 构建通过只代表代码可以打包，不代表运行帧率、触控延迟或谱面兼容性已经通过真机验收。

## 构建

GitHub Actions -> Build Rhythm Doctor Mobile APK。成功后下载 RhythmDoctorMobile-debug-apk artifact。

## 开发路线

1. 完善 Oneshot cue/循环模式与 Swing 等节奏规则。
2. 继续完善固定行铺面，向 Rhythm Doctor 的 ECG/心跳表现、角色与判定反馈靠近。
3. 实现 Hold、Syncopation、条件分支及更多关卡事件。
4. 完善 PlaySong 偏移、音频资源映射和多音轨。
5. 加入自动延迟测试与真机性能测试，优先保证稳定帧率和低抖动。
6. 完善离线曲库、谱面兼容报告与导入错误提示。
