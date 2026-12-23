# Android 正式签名

4.1.5 起使用新证书。4.1.4 及之前使用旧证书的安装无法直接覆盖。请先备份并确认能恢复重要数据，卸载旧版后再安装。后续版本沿用同一密钥。

## 首次配置

请在仓库所有者长期保管的个人电脑使用 Python 3.9+、JDK 21 和新版 GitHub CLI。用管理员身份登录 gh。请勿在公共终端、AI 云工作区或 Actions 运行首次配置，不向他人提供密码或密钥。

1. 确认仓库变量 LUCIDA_AUTO_SIGN 为 enabled，android-release 分支受保护，同名环境仅允许该分支。只向可信人员开放工作流修改权限。
2. 从正式分支根目录运行 `python3 tools/setup_release_key.py`（Windows 可用 `py -3 tools/setup_release_key.py`）。用密码管理器生成长随机密码。工具仅在首次配置且没有已有签名时创建个人目录下的 .lucida-signing/android-release.p12。
3. 将加密的 p12 复制到独立的安全位置，密码另存密码管理器。确认两个备份均可用后输入 BACKED-UP。故障重试用同一电脑与原密码。
4. 工具将公开指纹写入仓库变量 LUCIDA_CERT_SHA256，通过 gh 加密配置环境 Secrets LUCIDA_STORE_B64、LUCIDA_STORE_PASS、LUCIDA_KEY_ALIAS、LUCIDA_KEY_PASS。禁止将任何私钥或密码写进 Git、聊天或日志。GitHub Secrets 不能下载恢复。
5. 在 Actions 中重新运行 android-release 最新提交的全部作业。签名和发布各核对一次证书指纹。对照个人备份的公开指纹检查运行摘要。后续发布无需再次生成密钥。

## 恢复

在可信电脑将备份恢复到同一路径，运行同一工具。指纹不符时停止并核对备份。若丢失备份，勿删除 GitHub 环境密钥或修改指纹。历史离线签名工具仅对应旧证书，本流程不调用。
