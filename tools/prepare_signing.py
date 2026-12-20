"""Prepare a local signing kit after CI tests. Never include a key in this artifact."""
import hashlib
import json
import os
import re
import sys
from pathlib import Path

folder = Path(sys.argv[1])
tools = Path(__file__).resolve().parent
gradle = (tools.parent / "app/build.gradle.kts").read_text()
values = {
    "RUN": int(os.environ["GITHUB_RUN_ID"]),
    "SHA": os.environ["GITHUB_SHA"],
    "APK": hashlib.sha256((folder / "candidate.apk").read_bytes()).hexdigest(),
    "VERSION": re.search(r'versionName = "(\d+\.\d+\.\d+)"', gradle)[1],
    "CODE": int(re.search(r"versionCode = (\d+)", gradle)[1]),
}
if not re.fullmatch("[a-f0-9]{40}", values["SHA"]):
    sys.exit("Unexpected source commit")
template = (tools / "offline_sign.py.in").read_text()
for key, value in values.items():
    template = template.replace("__" + key + "__", str(value))
compile(template, "sign.py", "exec")
(folder / "sign.py").write_text(template)
(folder / "expected.json").write_text(json.dumps(values, indent=2))
url = "https://github.com/Tiontec/lucida-android-phone"
(folder / "README.md").write_text((tools / "OFFLINE.md").read_text() +
    f"\n## 构建来源\n\n- {url}/actions/runs/{values['RUN']}\n- {url}/commit/{values['SHA']}\n")
