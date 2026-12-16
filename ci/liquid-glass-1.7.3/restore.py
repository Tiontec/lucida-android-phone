import base64
import hashlib
import io
import json
import pathlib
import subprocess
import tempfile
import zipfile

inputs = pathlib.Path(__file__).resolve().parent
manifest = json.loads((inputs / "manifest.json").read_text())
overlay = base64.b64decode("".join(p.read_text() for p in sorted(inputs.glob("part-*.b64"))), validate=True)
assert hashlib.sha256(overlay).hexdigest() == manifest["overlay_sha256"]
project = pathlib.Path("project")
project.mkdir()
with tempfile.TemporaryDirectory() as work:
    subprocess.run(["git", "-C", work, "init", "-q"], check=True)
    subprocess.run(["git", "-C", work, "fetch", "-q", "--depth=1", "https://github.com/rottencheeseyummy/lumen-cam.git", manifest["upstream"]], check=True)
    base = subprocess.check_output(["git", "-C", work, "archive", "--format=zip", "FETCH_HEAD"])
    with zipfile.ZipFile(io.BytesIO(base)) as archive:
        archive.extractall(project)
for name in manifest["removed"]:
    (project / name).unlink()
with zipfile.ZipFile(io.BytesIO(overlay)) as archive:
    archive.extractall(project)
actual = {
    path.relative_to(project).as_posix(): hashlib.sha256(path.read_bytes()).hexdigest()
    for path in project.rglob("*") if path.is_file()
}
if actual != manifest["files"]:
    unexpected = sorted(k for k in actual.keys() | manifest["files"].keys() if actual.get(k) != manifest["files"].get(k))
    raise SystemExit(f"Source checksum mismatch: {unexpected[:20]}")
(project / "gradlew").chmod(0o755)
print(f"Verified {len(actual)} source files against the 1.7.3 package.")
