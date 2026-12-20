# 澄影相机 Android 4.1.0 离线签名

此包仅供保管 4.0.10 正式签名的设备使用。candidate.apk 是 GitHub Actions 原始未签名文件，不能直接安装。不要卸载 4.0.10，不要把密钥库、私钥或密码放进聊天、代码库或公开的 Actions 日志。

1. 在原签名环境完整解压到新建目录。需要 Python 3、JDK 和 Android SDK Build Tools。用本机已有的可信工具，先阅读 sign.py，按 expected.json 及下方构建链接核对来源和文件摘要。
2. 在解压目录运行下方命令，将路径替换为 4.0.10 的密钥库路径。只在自己电脑的本地终端按提示输入口令。如果有多把密钥，在命令末尾加 `--alias 密钥别名`。

```sh
python3 sign.py --ks "/path/to/original-release.keystore"
```

若原环境已使用自己的工具对本次 candidate.apk 做完 v2 签名，保留原始 ZIP 内容和对齐方式，改用下列命令校验并提取公开签名记录。

```sh
python3 sign.py --signed "/path/to/signed.apk"
```

3. 工具会核对 4.1.0（40100）、应用标识、文件摘要、证书指纹和签名前后内容。只需返回产生的 release-signature.json。该文件包含本次 APK 的公开签名块、文件摘要、源码提交号和构建编号，不含密钥或密码。出现证书不符时停止，不能用其他密钥替代。
4. 发行时从本次通过全部测试的源码提交创建 publish/android-4.1.0 分支，仅在该分支根目录添加 release-signature.json。仓库流水线会复核来源、合并签名、独立验签、上传正式版和校验文件。完成后核对最新版和资产。
