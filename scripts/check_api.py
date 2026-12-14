"""Compare public Java signatures with the reviewed API snapshot."""
import difflib
import os
from pathlib import Path
import subprocess
import sys
import zipfile

jar = Path(sys.argv[1])
baseline = Path("api-signatures.txt")
javap = Path(os.environ["JAVA_HOME"]) / "bin/javap" if "JAVA_HOME" in os.environ else "javap"
with zipfile.ZipFile(jar) as archive:
    classes = sorted(name[:-6].replace("/", ".") for name in archive.namelist()
                     if name.endswith(".class") and "$" not in name)
output = subprocess.check_output([javap, "-public", "-classpath", jar, *classes], text=True)
current = "".join(line for line in output.splitlines(True) if not line.startswith("Compiled from"))
if "--write" in sys.argv:
    baseline.write_text(current)
else:
    previous = baseline.read_text()
    if previous != current:
        print("".join(difflib.unified_diff(previous.splitlines(True), current.splitlines(True),
                                           "reviewed", "built")))
        sys.exit("API changed. Review compatibility and versioning before refreshing api-signatures.txt.")
