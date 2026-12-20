# 使用原证书自动签名

默认关闭。离线签名仍可独立使用。公开签名记录仅能用于一份具体的 APK，无法导出私钥。请保留离线备份。

## 一次性设置

1. 在仓库 Settings → Rules 中保护正式源码分支 android-4.0.10，限制推送、禁止强推，并要求审核工作流改动。保护规则生效后 github.ref_protected 必须为 true。
2. 在 Settings → Environments 创建 android-release，Deployment branches 只允许上述指定分支。限制可以修改工作流或规则的账号。可开启人工审批，此时签名前会等待批准。
3. 在原密钥设备上核对证书 SHA-256 为 3348305d0e39090b7f70ecb928abf0a2c822cb4c9d84970154a799142d25ea73。仅在该环境的 Environment secrets 中录入 LUCIDA_STORE_B64（原密钥库的单行 Base64）、LUCIDA_KEY_ALIAS、LUCIDA_STORE_PASS、LUCIDA_KEY_PASS。Base64 与私钥同样敏感。禁止发给 AI、粘贴到命令行参数、仓库文件或日志。若超过 GitHub Secret 大小限制，继续离线签名。
4. 确认受保护分支与环境限制后，在 Settings → Secrets and variables → Actions → Variables 添加仓库变量 LUCIDA_AUTO_SIGN，值为 enabled。重新运行完整工作流。不要将开关建为环境变量，作业选择发生在加载环境之前。

## 发布与恢复

每个版本更新分支、版本号和工作流，确认规则与环境允许新分支并撤销旧分支权限。只有测试成功的同一次运行才能自动签名。签名作业不检出工程，密钥仅在签名步骤临时落盘。独立发布作业重新核验证书、包名和版本，并回读所有发布资产。出现异常先移除开关，检查签名证书和构建来源。禁止改用调试证书或覆盖已有正式标签。需要离线发布时见 OFFLINE.md。
