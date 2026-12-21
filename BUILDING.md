# 本地构建

使用 Android SDK 命令行工具直接构建。已在 Windows、PowerShell 7、JDK 21 上验证。项目没有 Gradle Wrapper。

1. 安装 PowerShell 7.3 以上版本，将 JDK 21 的 bin 目录加入 PATH。
2. 用 Android SDK Manager 安装 Android SDK Platform 35 和 Build Tools 35.0.0。设置 ANDROID_HOME 指向 SDK 根目录，或向脚本传入 -Sdk。
3. 在项目根目录运行以下命令。

~~~powershell
./build.ps1
~~~

首次构建会从 [Xposed Maven 仓库](https://api.xposed.info/de/robv/android/xposed/api/82/api-82.jar) 获取 API 82，脚本校验 SHA-256。离线时可以预先将同一文件放在 `build/api-82.jar`。该依赖仅供编译，不打包进 APK。

调试包生成到 `build/NotifPause-debug.apk`。脚本在 build 目录内生成本机调试密钥，请勿用它发布正式版本。不同签名无法直接覆盖安装，卸载前请先恢复全部提醒。

## 发布构建

使用自己的签名密钥，放在项目目录之外。apksigner 会提示输入密码。自动化环境可通过秘密变量 NOTIFPAUSE_STORE_PASS 提供密钥库密码。

~~~powershell
./build.ps1 -KeyStore 'D:\keys\release.jks' -KeyAlias release
Get-FileHash ./build/NotifPause-release.apk -Algorithm SHA256
~~~

发布前核对清单版本、签名证书及 LSPosed 作用域。测试短滑、长滑、单应用提前恢复、多个应用独立到期、状态提示开关和系统界面重启。仅将签名 APK 和校验文件作为 Release 附件。

## 代码入口

- `app/src/main/assets/xposed_init` 指向 LSPosed 入口 Pause。
- `Pause.java` 负责手势、计时、通知设置和状态提示。修改开关顺序时要同时考虑已存储的恢复位掩码。
- `SettingsActivity.java` 负责管理页。它通过受签名权限保护的广播与系统界面通信。
- `AppPicker.java` 在设置页按需加载可启动的应用，处理搜索和单次时长选择。
- `AppPolicy.java` 供选择器和 SystemUI 共用，提交静音请求时会再次检查目标。

## 菜单权限测试

使用 JDK 21，在项目根目录执行以下 PowerShell 命令。测试类只参与本地测试，不打包进 APK。

~~~powershell
New-Item -ItemType Directory -Force build/policy-tests | Out-Null
javac -encoding UTF-8 -d build/policy-tests app/src/main/java/local/houji/pause/MenuAccess.java app/src/test/java/local/houji/pause/MenuAccessTest.java
java -cp build/policy-tests local.houji.pause.MenuAccessTest
~~~

测试覆盖屏幕交互状态、锁屏页是否可见、设备锁定、人脸验证、开关、时长边界与菜单打开后的状态变化。真机回归请使用独立测试通知。

1. 关闭「未验证时也允许锁屏暂停」。未通过人脸验证时短滑应回弹。
2. 通过人脸验证后停在锁屏页，短滑应出现按钮。选择时长后确认下一条消息不出现在锁屏上。
3. 熄屏再唤醒，未通过验证前不能沿用上次的认证结果。锁屏菜单不应显示任务列表。
4. 解锁后恢复测试任务。另测打开未验证开关的行为，结束时还原开关。
