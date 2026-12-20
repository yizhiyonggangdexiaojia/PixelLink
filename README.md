# PixelLink 1.2

在同一局域网中，把 Android 手机画面传到 Mac，用鼠标和导航键进行单指控制。运行时只需要手机上的 root 授权和网络。无需 USB、ADB、开发者选项、无障碍服务或系统录屏授权。手机主动连接 Mac，Mac 的控制界面仅在本机浏览器开放。

## 首次安装

准备一台已授权 Root 的 Android 手机和一台 Mac。Mac 需要 JDK 17、Android SDK 35（含 Build Tools 35.0.0）、Python 3.13、OpenSSL 和 Chrome。安装 `qrencode` 后可在手机上扫码下载，否则请使用终端显示的下载地址。

```sh
git clone https://github.com/yizhiyonggangdexiaojia/PixelLink.git
cd PixelLink
./setup.command
./install.command
```

`setup.command` 会在本机生成 TLS 密钥对并编译绑定该证书的 APK。手机安装完毕后，在安装终端按 Control+C 关闭临时下载服务。每台接收端应单独构建，请勿共享私钥。仅在你拥有或获授权的设备上使用。

## 连接

1. Mac 双击 `start.command`。Chrome 显示服务器地址和本次 8 位配对码。保持启动终端运行。
2. 在手机上打开 PixelLink（`local.pixellink`），填写电脑的局域网地址，点“保存”。地址可填 IPv4 或域名，端口单独填写，默认 8766。Mac 可用 `PIXELLINK_PORT=9123 ./start.command` 指定其他接收端口（先退出旧接收端），控制页使用 127.0.0.1:8765。换网络后可直接编辑保存。
3. 输入配对码。默认仅投屏，勾选“允许电脑控制手机”后才会接收输入。点击“开始共享”。首次使用请在 root 管理器中给 PixelLink 本身授权。手机配对页和系统保护窗口可能显示黑屏。
4. 左键点击或拖动，滚轮滑动，右键或 Esc 返回，Home 回到桌面。底部可以切换到最近任务，右上角可切换全屏。
5. 如需安装新设备，在可信局域网双击 `install.command`，手机扫码下载本机的 `PixelLink.apk` 并手动安装，下载后关闭分发终端。也可以通过普通文件传输复制 APK。请勿复制或公开 `private/`。

## 停止与重连

| 操作 | 结果 |
| --- | --- |
| Mac 点“断开手机”或手机点“停止共享” | 结束投屏与输入，保留接收页，生成新配对码 |
| 连接中点“取消连接” | 取消正在等待的连接和 root 请求 |
| Mac 点“退出接收端”或启动终端按 Control+C | 结束会话并关闭接收端端口 |
| 刷新接收页 | 在 3 秒内恢复接收，无需重新配对 |
| 关闭当前接收页 | 3 秒内没有新页面接管，自动断开并退出 |
| 重复打开接收页 | 新页面接管，旧页面清空画面和配对码 |
| 手机锁屏或移除应用任务 | 结束共享 |
| 接收端长时间无响应 | 手机通过心跳超时主动清理会话 |

连接只允许一台手机和一个活动页面。只有地址会保存，配对码和控制勾选均不复用。关闭后如需再次操作，请重新启动并配对。Android 13 以上若未允许通知，可以回到应用内停止。开机提醒默认关闭，开启后由系统在开机完成时发本地通知，点击进入连接页。它不会在开机时启动 root 进程或共享屏幕。

## 兼容性与网络

- 已实测 Pixel 6 / Android 14。最低安装版本为 Android 12。其他设备需支持应用调用 `su`、对应系统显示和输入接口，以及 H.264 硬件编码器。小米及其他厂商系统未做真机认证，厂商的后台和开机权限也可能影响提醒。
- 视频按设备尺寸、编码器对齐和分辨率限制选择参数。原尺寸不支持时依次尝试长边上限 1920、1600、1280、960。最高 30 fps，静止时帧率降低。触控按原始屏幕坐标映射。旋转会重建显示进程，旧触点会被取消。
- 当前实现本地单指操作和导航键，没有音频、完整键盘、多指、剪贴板、无人值守控制或公网中继。画面经显示合成器送入硬件编码器，不保存视频。电脑通过 Chrome WebCodecs 解码。
- 如果连接失败，检查 IP、Wi-Fi 隔离、VPN 路由和 Mac 防火墙。错误配对达 8 次需重启接收端。Mac 页面仅允许本机来源。手机使用 TLS 并核对内置的本机证书，改地址不会改变信任关系。请勿将服务直接暴露在公网。
- `setup.command` 默认读取 Mac 的 en0 地址，读取失败时使用 `desk.local`。可运行 `PIXELLINK_SERVER=desk.local:8766 ./setup.command` 指定地址。打包时可用 `./gradlew :app:assembleRelease -PpixelLinkServer=desk.local:8766` 覆盖初始值。已保存的手机设置优先。构建结果在 `app/build/outputs/apk/release/app-release.apk`。

## 构建与验证

Mac 上使用 JDK 17、Android SDK 35、Python 3.13、OpenSSL 和 Chrome。首次构建运行 `./setup.command`，创建本地证书、安装 Python 依赖并打包。release 关闭了 debuggable，沿用本机 Android 调试签名以便覆盖安装。公开分发前应配置正式签名。更换 TLS 证书后需要重新打包安装。

- `./gradlew :app:assembleRelease :app:lintDebug` 构建和静态检查。
- `.venv/bin/python tests/check_apk.py` 检查交付 APK 签名、内置证书、服务和禁用接口。
- `.venv/bin/python -m pip install playwright` 后运行 `.venv/bin/python tests/loopback.py`。需要本机 Chrome 和支持 libx264 的 ffmpeg。使用本地合成画面验证配对、解码、坐标、刷新、页面接管与退出。
- `javac -d build/test tests/EndpointTest.java app/src/main/java/local/pixellink/Endpoint.java && java -cp build/test local.pixellink.EndpointTest` 验证地址解析。


## 测试和许可

[真机测试记录](TESTS.md) 包含已验证设备、关闭流程和已知限制。项目自有代码采用 [MIT 许可证](LICENSE)。Gradle Wrapper 保留其原有 [许可证](gradle/wrapper/LICENSE) 和 [声明](gradle/wrapper/NOTICE)。
