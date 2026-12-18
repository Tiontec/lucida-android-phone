"""Round trip with the user's pinned iOS PanoStore, in Swift on the Linux runner.
Only the stored ZIP path is exercised. UIKit, Apple Compression and the UI are not linked.
"""
from pathlib import Path
from subprocess import check_output, run
import hashlib

COMMIT = "17b7ea4e31b985863cf1e2f8813b8eb333f1634d"
root = Path("app/build/sphere-bridge")
assert (root/"android.sphere").is_file()

def source(file, blob):
    url = f"https://raw.githubusercontent.com/Tiontec/lucida-camera-iOS/{COMMIT}/Rebuild/Sources/{file}.swift"
    data = check_output(["curl","--retry","3","--max-time","40","-fsSL",url])
    assert hashlib.sha1(f"blob {len(data)}\0".encode() + data).hexdigest() == blob
    return data.decode()

store = source("PanoStore","f42b360b2ffd970a6b171930ddfc541784ee6dbc")
guide = source("PanoGuide","be94b1d88542b14edaf37ed7f0adc0d7afe0d9ab")
def section(start, end):
    return store[store.index(start):store.index(end,store.index(start))]
code = guide + "\n" + section("enum PanoFormat", "final class PanoStore")
code += '\nenum AppInfo { static let version = "6.0.2" }\nenum PanoStore {\n'
code += section("    private static let crcTable", "            else if method == 8")
code += '            else { throw PanoError.message("expected STORED") }\n'
code += section("        }\n        if out.isEmpty", "    static func stripExt")
code += section("    static func iso(", "    static func parseIso(")
code += """
}
let input = try Data(contentsOf:URL(fileURLWithPath:"android.sphere"))
let entries = try PanoStore.readZip(input)
let mf = PanoStore.parseManifest(entries)!
precondition(mf["format"] as? String == PanoFormat.format)
precondition(mf["version"] as? Int == PanoFormat.version)
precondition(mf["projection"] as? String == "equirectangular")
precondition(mf["name"] as? String == "澄影 · 环视")
let key = PanoStore.findPano(entries,mf)!
let data = Dictionary(uniqueKeysWithValues:entries)
let shots = mf["originals"] as! [[String:Any]]
var stitch = mf["stitch"] as! [String:Any]
let targets = PanoGuide(fovLong:stitch["fovLong"] as! Double,lon0:0)
precondition(targets.targets.count == shots.count)
for (i,frame) in shots.enumerated() {
    let rot = (frame["R"] as! [NSNumber]).map { $0.floatValue }
    precondition(rot.count == 9 && targets.manualTarget(rot) == i)
    precondition(frame["role"] as? String == targets.targets[i].band.role)
    precondition(data[frame["file"] as! String]!.count > 0)
}
let extras = entries.filter { $0.0.hasPrefix("originals/") }
stitch["platform"] = "ios"
let old:[String:Any] = ["stitch":stitch,"originals":shots]
let bytes = try PanoStore.pack(name:"iOS → Android",pano:data[key]!,ext:"jpg",thumb:data["thumb.jpg"]!,
    w:320,h:160,source:"camera",coverage:mf["coverage"] as? Double,created:1797000000000,now:1797000000001,old:old,extras:extras)
try bytes.write(to:URL(fileURLWithPath:"swift.sphere"))
print("Swift Lucida iOS PanoStore + PanoGuide checked",shots.count,"Android poses and exported",bytes.count,"bytes")
"""
(root/"bridge.swift").write_text(code)
run(["swift","bridge.swift"],cwd=root,check=True)
