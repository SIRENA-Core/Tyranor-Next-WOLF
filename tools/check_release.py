"""Check the actual APK, including optimized DEX and both native libraries."""
import argparse
import json
import subprocess
import zipfile


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def check(apk):
    names = apk.namelist()
    require(not any(n.lower().endswith((".tas", ".py")) for n in names), "Test files in APK")
    for name in ("LICENSE", "NOTICE.md", "NOTICE.toolchain", "wolf-core/LICENSE",
                 "wolf-core/NOTICE.md", "wolf-core/licenses/lz4.txt",
                 "wolf-core/licenses/nlohmann-json.txt"):
        require(apk.read("assets/licenses/" + name).strip(), "Empty " + name)

    # AAPT may shorten res/raw/tyranor_runtime.json in the optimized APK.
    manifests = []
    for name in names:
        if name.startswith("res/") and name.endswith(".json"):
            data = json.loads(apk.read(name))
            if isinstance(data, dict) and "protocol" in data:
                manifests.append(data)
    require(len(manifests) == 1 and manifests[0]["protocol"] == 1, "Missing TYN protocol v1")
    settings = {item["key"] for item in manifests[0]["settings"]["items"]}
    require(settings == {"sound"}, f"Unexpected module settings: {settings}")

    dex = b"".join(apk.read(n) for n in names if n.endswith(".dex"))
    for marker in ("DebugReplay", "wolf.debug.TAS", "WolfTAS", "F7  STOP", "F8 调试框",
                   "replayActor", "replayGlobal", "replayCell", "Debug windows="):
        require(marker.encode() not in dex, f"Debug code in DEX: {marker}")
    for marker in (b"GameView", b"CaptionRaster", b"TextCodec", b"decodeAuto", b"alternateFilenames"):
        require(marker in dex, f"Missing JNI class or callback: {marker!r}")

    for abi in ("arm64-v8a", "x86_64"):
        lib = apk.read(f"lib/{abi}/libwolf_android.so")
        for marker in (b"GameView_replay", b"TAS checkpoint", b"wolf-replay-saves",
                       b"enable_sample_quest", b"preview_branch", b"active replay"):
            require(marker not in lib, f"Debug code in {abi}: {marker!r}")
        for method in ("open", "frameSize", "fontInfo", "render", "submitText", "setHeldKeys", "close"):
            name = "Java_com_tyranor_runtime_wolf_GameView_" + method
            require(name.encode() in lib, f"Missing {abi} JNI export: {name}")
        require(b"wolf-saves" in lib, f"Missing normal save path in {abi}")


def check_identity(path, variant, aapt):
    def dump(*args):
        return subprocess.check_output([aapt, "dump", *args], encoding="utf-8", errors="replace")

    standalone = variant == "standalone"
    package = "com.tyranor.wolf.standalone.test" if standalone else "com.tyranor.runtime.wolf"
    info = dump("badging", path)
    require(f"package: name='{package}'" in info, "Unexpected application id")
    require("application-debuggable" not in info, "Debuggable APK")
    require(("launchable-activity:" in info) == standalone, "Unexpected launcher visibility")
    manifest = dump("xmltree", path, "--file", "AndroidManifest.xml")
    require(("com.tyranor.runtime.action.LAUNCH" in manifest) != standalone,
            "Unexpected TYN registration")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk")
    parser.add_argument("--variant", choices=("release", "standalone"))
    parser.add_argument("--aapt", default="aapt2")
    args = parser.parse_args()
    if args.variant:
        check_identity(args.apk, args.variant, args.aapt)
    with zipfile.ZipFile(args.apk) as archive:
        check(archive)
    print("Release APK checks passed")
