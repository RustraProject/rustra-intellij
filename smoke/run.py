"""Load the distribution in a fresh headless JetBrains IDE sandbox."""
import json
import os
from pathlib import Path
import platform
import subprocess
import sys
import tempfile
import time
from contextlib import contextmanager
import zipfile


ROOT = Path(__file__).resolve().parents[1]
HOME = Path(sys.argv[1]).resolve()
INFO = json.loads((HOME / "product-info.json").read_text(encoding="utf-8"))
OS = {"win32": "Windows", "linux": "Linux"}[sys.platform]
ARCH = {"x86_64": "amd64", "arm64": "aarch64"}.get(platform.machine().lower(), platform.machine().lower())
LAUNCH = next(item for item in INFO["launch"] if item["os"] == OS and item["arch"] == ARCH)
STARTER = """<idea-plugin>
  <id>org.rustraproject.smoke</id><name>Rustra smoke test</name><version>1</version>
  <vendor>RustraProject</vendor>
  <depends>org.rustraproject.rustra</depends>
  <extensions defaultExtensionNs="com.intellij">
    <appStarter id="rustra-smoke" internal="true" implementation="org.rustraproject.smoke.Smoke"/>
  </extensions>
</idea-plugin>"""

@contextmanager
def temporary_sandbox():
    temp = tempfile.TemporaryDirectory(prefix="rustra-sandbox-", dir=ROOT / "build")
    try:
        yield Path(temp.name)
    finally:
        # Windows can keep index files open briefly after the headless JVM shuts down.
        for attempt in range(6):
            try:
                temp.cleanup()
                break
            except OSError:
                if attempt == 5:
                    raise
                time.sleep(0.25 * (attempt + 1))


def run():
    archive, = (ROOT / "build/distributions").glob("rustra-intellij-*.zip")
    print(f"Testing {archive.name} on {INFO['name']} {INFO['buildNumber']}", flush=True)
    lib = HOME / "lib"
    with temporary_sandbox() as sandbox:
        plugins = sandbox / "plugins"
        with zipfile.ZipFile(archive) as distribution:
            distribution.extractall(plugins)
        harness = plugins / "smoke/lib/smoke.jar"
        harness.parent.mkdir(parents=True)
        javac = Path(os.environ["JAVA_HOME"]) / "bin" / ("javac.exe" if OS == "Windows" else "javac")
        subprocess.run([javac, "-proc:none", "-cp", str(lib / "*"), "-d", sandbox,
                        ROOT / "smoke/Smoke.java"], check=True, timeout=120)
        with zipfile.ZipFile(harness, "w") as jar:
            jar.writestr("META-INF/plugin.xml", STARTER)
            for path in (sandbox / "org").rglob("*.class"):
                jar.write(path, path.relative_to(sandbox).as_posix())
        args = [a.replace("%IDE_HOME%", HOME.as_posix()).replace("$IDE_HOME", HOME.as_posix())
                for a in LAUNCH["additionalJvmArguments"]]
        for name in ("config", "plugins", "system", "log"):
            args.append(f"-Didea.{name}.path={sandbox / name}")
        args.extend([f"-Didea.home.path={HOME}", "-Djava.awt.headless=true", "-Dsplash=false", "-Xmx1536m"])
        cp = os.pathsep.join(str(lib / item) for item in LAUNCH["bootClassPathJarNames"])
        result = subprocess.run([HOME / LAUNCH["javaExecutablePath"], *args, "-cp", cp,
                                 LAUNCH.get("mainClass", "com.intellij.idea.Main"), "rustra-smoke"],
                                cwd=sandbox, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                encoding="utf-8", errors="replace", timeout=180)
        if (result.returncode or "RUSTRA_IDE_SMOKE_OK" not in result.stdout
                or (os.getenv("RUSTRA_CLI") and "RUSTRA_CLI_SMOKE_OK" not in result.stdout)):
            print(result.stdout[-4500:])
            raise SystemExit("The sandbox did not confirm plugin startup")
        print(*[s for s in result.stdout.splitlines() if s.startswith("RUSTRA_")], sep="\n")


if __name__ == "__main__":
    run()
