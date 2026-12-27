"""Local WOLF builds. Signing passwords go directly to the JDK/Android console."""
import argparse
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_KEY = Path.home() / ".android" / "tyranor-next-wolf" / "release.p12"
WINDOWS = os.name == "nt"


def run(*args):
    subprocess.run(args, cwd=ROOT, check=True)


def configure():
    # Support a Windows Android Studio installation beside its SDK on the project drive.
    studio = Path(ROOT.anchor) / "Android"
    if WINDOWS:
        for name, path in (("JAVA_HOME", studio / "Android Studio/jbr"),
                           ("ANDROID_HOME", studio / "Sdk")):
            if path.is_dir():
                os.environ.setdefault(name, str(path))
    if os.environ.get("JAVA_HOME"):
        os.environ["PATH"] = str(Path(os.environ["JAVA_HOME"]) / "bin") + os.pathsep + os.environ["PATH"]
    if not shutil.which("keytool") or not shutil.which("java"):
        sys.exit("Set JAVA_HOME to a JDK installation.")


def create_key(key, alias):
    if key.exists():
        sys.exit(f"Refusing to overwrite {key}. Use sign to reuse this key.")
    key.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
    # Exclusive creation prevents accidental replacement even when two commands race.
    with tempfile.TemporaryDirectory(dir=key.parent) as work:
        candidate = Path(work) / "new.p12"
        run("keytool", "-genkeypair", "-storetype", "PKCS12", "-keystore", candidate,
            "-alias", alias, "-keyalg", "RSA", "-keysize", "3072", "-validity", "12000",
            "-dname", "CN=Tyranor-Next-WOLF")
        candidate.chmod(0o600)
        os.link(candidate, key)
    print(f"Back up {key} and store its password separately. Alias: {alias}")


def build(variant, aapt):
    wrapper = ROOT / ("gradlew.bat" if WINDOWS else "gradlew")
    run(wrapper, "assemble" + variant.capitalize(), "lint" + variant.capitalize())
    suffix = "-unsigned" if variant == "release" else ""
    apk = ROOT / "android/build/outputs/apk" / variant / f"Tyranor-Next-WOLF-{variant}{suffix}.apk"
    run(sys.executable, "tools/check_release.py", apk, "--variant", variant, "--aapt", aapt)
    return apk


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=("init", "sign", "test"))
    parser.add_argument("--keystore", type=Path, default=DEFAULT_KEY)
    parser.add_argument("--alias", default="wolf")
    args = parser.parse_args()
    configure()
    key = args.keystore.expanduser().resolve()
    if args.action != "test":
        if ROOT in key.parents or key.name.lower() == "debug.keystore":
            sys.exit("Use a dedicated release key outside the repository.")
        if args.action == "init":
            create_key(key, args.alias)
            return
        if not key.is_file():
            sys.exit(f"Missing {key}. Restore your backup, or run init for a first release.")

    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not sdk:
        sys.exit("Set ANDROID_HOME to the Android SDK directory.")
    signer = Path(sdk) / "build-tools/36.0.0/lib/apksigner.jar"
    if not signer.is_file():
        sys.exit(f"Missing {signer}. Install Android Build Tools 36.0.0.")
    aapt = signer.parent.parent / ("aapt2.exe" if WINDOWS else "aapt2")
    tool = ("java", "-jar", signer)
    if args.action == "test":
        result = build("standalone", aapt)
        run(*tool, "verify", "--verbose", "--print-certs", result)
    else:
        unsigned = build("release", aapt)
        result = ROOT / "build/release/Tyranor-Next-WOLF.apk"
        result.parent.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(dir=result.parent) as work:
            signed = Path(work) / result.name
            run(*tool, "sign", "--ks", key, "--ks-key-alias", args.alias,
                "--v4-signing-enabled", "false", "--out", signed, unsigned)
            run(*tool, "verify", "--verbose", "--print-certs", signed)
            run(sys.executable, "tools/check_release.py", signed, "--variant", "release", "--aapt", aapt)
            signed.replace(result)
    print(f"{result}\nSHA-256 {hashlib.sha256(result.read_bytes()).hexdigest()}")


if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as exc:
        sys.exit(exc.returncode)
