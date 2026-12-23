"""Replay a bounded input script on a running MuMu test device."""
import argparse
import base64
import os
from pathlib import Path
import re
import shlex
import shutil
import subprocess
import time

PACKAGE = "com.tyranor.runtime.wolf"


def select_profile(script, profile):
    """Only redirect a replay that already opted into disk saves."""
    if profile is None:
        return script
    if not 1 <= profile <= 9999:
        raise ValueError("Profile must be between 1 and 9999")
    lines = script.splitlines(keepends=True)
    for i, line in enumerate(lines):
        command = line.partition("#")[0].strip()
        if not command:
            continue
        if command != "persist":
            break
        lines[i] = line.replace("persist", f"persist {profile}", 1)
        return "".join(lines)
    raise ValueError("--profile requires a leading unnumbered persist command")


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("scripts", type=Path, nargs="+", help="script followed by optional continuation files")
    p.add_argument("--folder", required=True, help="absolute game folder on the emulator")
    p.add_argument("--serial", required=True)
    p.add_argument("--record", type=Path, help="write a fixed input script on success")
    p.add_argument("--profile", type=int, help="isolate persistent replay saves in a numbered profile (1-9999)")
    p.add_argument("--timeout", type=int, default=90)
    args = p.parse_args()
    if args.record and any(args.record.resolve() == script.resolve() for script in args.scripts):
        p.error("Choose a different file for the recording")
    sdk = Path(os.environ.get("ANDROID_HOME", ""))
    binary = shutil.which("adb") or sdk / "platform-tools" / ("adb.exe" if os.name == "nt" else "adb")

    def adb(*cmd):
        return subprocess.run([binary, "-s", args.serial, *cmd], check=True, timeout=20,
                              stdout=subprocess.PIPE).stdout.decode("utf-8", errors="replace")

    if not args.folder.startswith("/") or "\n" in args.folder or "\r" in args.folder:
        p.error("Invalid device folder")
    script = "\n".join(path.read_text(encoding="utf-8-sig").rstrip("\n") for path in args.scripts)
    try:
        script = select_profile(script, args.profile)
    except ValueError as exc:
        p.error(str(exc))
    payload = base64.urlsafe_b64encode(script.encode()).decode()
    if not payload or len(payload) > 48000:
        p.error("Script must contain 1 to 36000 bytes")
    if "com.mumu." not in adb("shell", "pm", "list", "packages", "com.mumu."):
        p.error("Expected a MuMu test device")
    if not re.search(r"\bDEBUGGABLE\b", adb("shell", "dumpsys", "package", PACKAGE)):
        p.error("Install the debug APK first")
    start = time.monotonic()
    am_args = ["am", "start", "-S", "-W", "-n", PACKAGE + "/.LaunchActivity",
               "--es", "com.tyranor.runtime.extra.FOLDER_PATH", shlex.quote(args.folder),
               "--es", "wolf.debug.TAS", payload]
    if len(payload) > 20000:
        result = subprocess.run([binary, "-s", args.serial, "shell"],
                                input=(" ".join(am_args) + "\n").encode("utf-8"),
                                check=True, timeout=20,
                                stdout=subprocess.PIPE).stdout.decode("utf-8", errors="replace")
    else:
        result = adb("shell", *am_args)
    pid = adb("shell", "pidof", PACKAGE).strip()
    if not pid.isdigit():
        raise SystemExit(result)
    seen = 0
    steps = []
    while time.monotonic() - start < args.timeout:
        log = adb("logcat", "-d", "--pid=" + pid, "-v", "raw", "-s",
                  "WolfTAS:I", "WolfRuntime:E", "AndroidRuntime:E").splitlines()
        for line in log[seen:]:
            if line.startswith("STEP "):
                steps.append(line[5:])
                continue
            print(line, flush=True)
            if line.startswith(("FAIL ", "CANCEL ", "FATAL EXCEPTION", "Game load failed")):
                raise SystemExit(1)
            if line.startswith("PASS "):
                if args.record:
                    args.record.write_text("\n".join(steps) + "\n", encoding="utf-8")
                print(f"Wall time {time.monotonic()-start:.2f}s")
                return
        seen = len(log)
        time.sleep(.35)
    raise SystemExit("Timed out waiting for WolfTAS")


if __name__ == "__main__":
    main()
