"""External Android SDK invocations: fixed arguments, bounded output and no shell."""
from pathlib import Path
import subprocess
from .archive import ApkError

ROOT = Path(__file__).resolve().parents[2]
SDK = ROOT / ".sdk"
TOOLS = SDK / "android-15"
APKTOOL = ["java", "-jar", str(SDK / "apktool_2.11.1.jar")]

def execute(args, cwd=None, timeout=180):
    try:
        result = subprocess.run([str(x) for x in args], cwd=cwd, stdin=subprocess.DEVNULL,
                                stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                timeout=timeout, check=False)
    except (OSError, subprocess.TimeoutExpired) as exc:
        raise ApkError("Android tool unavailable or timed out: " + str(args[0])) from exc
    output = result.stdout[:4 * 1024 * 1024].decode("utf-8", "replace")
    if result.returncode:
        raise ApkError("Android tool failed: " + " ".join(map(str, args[:3])) + "\\n" + output[-2000:])
    return output

def manifest(apk):
    return execute([TOOLS / "aapt2", "dump", "xmltree", "--file", "AndroidManifest.xml", apk])

def resources(apk):
    return execute([TOOLS / "aapt2", "dump", "resources", apk])

def verify(apk):
    return execute([TOOLS / "apksigner", "verify", "--verbose", "--print-certs", apk])

def align_check(apk):
    return execute([TOOLS / "zipalign", "-c", "-p", "4", apk])
