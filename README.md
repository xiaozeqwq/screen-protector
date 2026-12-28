# Screen Protector

安卓全屏悬浮屏保：设定延时后自动全屏覆盖，点击屏幕任意位置立即退出。

一个 Activity + 一个自定义 View + 一个悬浮窗管理类，Kotlin + Jetpack Compose + MVVM。

## 功能

- **延时启动**：输入延时秒数（1–3600），倒计时结束自动显示全屏屏保
- **Windows 经典屏保风格**：纯黑背景，三种样式可选
  - **变幻线（Curves and Colors）**：N 个不可见节点弹跳，每帧把节点位置写进一个曲线循环，屏幕上是嵌套变形的闭合曲线（算法参考 [forkburn/CurvesAndPolygons](https://github.com/forkburn/CurvesAndPolygons)）
  - **Mystify**：多条 4 顶点折线弹跳并留下渐隐拖尾（算法参考 [swharden/Mystify](https://github.com/swharden/Mystify)）
  - **星空（Starfield）**：星星从屏幕中心向外飞出，越远越亮越粗
- **参数可调**：数量 / 速度 / 色相 / 线宽
- **点击退出**：覆盖期间触摸屏幕任意位置（或按返回键）立即恢复，无残留
- **后台照常计时**：倒计时跑在 ViewModel，前台服务（`ScreenSaverService`）把进程保为前台，切到后台或切换到别的应用后到点依旧弹出屏保
- **参数持久化**：所有参数写入 SharedPreferences，下次打开自动回填
- **权限处理**：启动时检查悬浮窗权限，未授权跳转系统授权页；返回后重新检查，未授权时禁用启动按钮
- **边界处理**：旋转重挂载、挖孔屏安全区避让、熄屏停帧 / 亮屏恢复、退到后台取消倒计时并移除悬浮层

## 使用

1. 安装后打开应用，点击「去授权」授予 **悬浮窗权限**（`SYSTEM_ALERT_WINDOW`）
2. 设置延时秒数与曲线参数
3. 点击「启动屏保」，倒计时结束后自动全屏覆盖
4. 点击屏幕任意位置退出

> 覆盖期间悬浮窗位于系统栏之上，底层应用不可见也不可操作。

## 工程结构

```
app/src/main/java/com/screenprotector/
├── MainActivity.kt                     # 唯一 Activity：权限、生命周期、旋转
├── domain/                             # 领域层（不依赖 Android）
│   ├── model/ScreenSaverConfig.kt      # 屏保参数 + 区间夹取
│   ├── model/DelayValidation.kt        # 延时校验
│   ├── repository/ScreenSaverSettingsRepository.kt
│   └── overlay/OverlayController.kt    # 悬浮层控制抽象
├── data/prefs/SharedPrefsSettingsRepository.kt
├── overlay/
│   ├── OverlayWindowManager.kt         # WindowManager 挂载 / 卸载 / 重挂载
│   └── CurveSaverView.kt               # 自定义 View：帧回调动画 + 绘制 + 触摸
└── ui/
    ├── ScreenSaverUiState.kt           # 单一 UiState
    ├── ScreenSaverViewModel.kt         # 倒计时 / 持久化 / 状态
    ├── ScreenSaverScreen.kt            # Compose 界面
    └── theme/Theme.kt
```

分层方向：`presentation → domain ← data`。ViewModel 只暴露一个 `StateFlow<ScreenSaverUiState>`，不持有 `Context`。

## 构建

需要 JDK 17 与 Android SDK（compileSdk 34）。

```bash
sh gradlew assembleDebug      # 调试包
sh gradlew assembleRelease    # 发布包（使用 debug 签名，可直接安装）
```

产物位于 `app/build/outputs/apk/`。

## CI

`.github/workflows/android.yml`：

- push / PR 到 `main`：编译 debug 与 release APK 并上传为 artifact
- 推送 `v*` 标签：自动创建 GitHub Release 并附上 APK

发布新版本：

```bash
git tag v1.0.0 && git push origin v1.0.0
```

## 权限

| 权限 | 用途 |
| --- | --- |
| `SYSTEM_ALERT_WINDOW` | 在其他应用之上显示全屏屏保 |
| `VIBRATE` | 点击退出时的震动反馈（可选） |

## License

MIT
