# 澄影相机 Android 4.3.0 离线签名

仅在正式分支的自动签名未启用时使用。先在保管 4.1.5 发行证书的原签名环境中解压，准备好 Python 3、JDK 21 和 Android SDK Build Tools 36。不要将密钥库、密码或私钥放入仓库或发给他人。

1. 核对 expected.json 与下方构建编号、源码提交和 APK 校验值。
2. 在该目录运行 `python3 sign.py --ks /path/to/original-release.p12`。若有多个别名，追加 `--alias 别名`。如已使用原证书签好本次 APK，也可运行 `python3 sign.py --signed /path/to/signed.apk`。
3. 签名工具会复核 APK、版本、证书与文件一致性。只需返回本次生成的 release-signature.json。它包含公开签名块、构建编号及校验值。请勿混用其他版本的签名。

发行证书 SHA-256 为 `b80a405ac1ae2722ab3dc4cbab4d4ef3c166d0a579711baea858da024e9c9522`。
