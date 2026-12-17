"""Compile a MiniJava source file and execute it in RARS."""
import argparse
import os
from pathlib import Path
import subprocess
import tempfile

PROJECT = Path(__file__).resolve().parent


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("--rars", type=Path, required=True, help="RARS 1.6 JAR")
    parser.add_argument("--classpath", type=Path, default=PROJECT / "build/minijava.jar")
    args = parser.parse_args()
    java = str(Path(os.environ["JAVA_HOME"]) / "bin/java") if "JAVA_HOME" in os.environ else "java"
    runtime = PROJECT / "tests/rars-runtime.s"
    with tempfile.TemporaryDirectory() as work:
        assembly = Path(work) / "program.s"
        with assembly.open("wb") as out:
            out.write(runtime.read_bytes() + b"\n")
            out.flush()  # The compiler inherits the underlying file descriptor.
            result = subprocess.run([java, "-cp", args.classpath, "Assem.Compiler", args.source], stdout=out)
        if result.returncode:
            return result.returncode
        return subprocess.run([java, "-jar", args.rars, "nc", "me", "ae1", "se1", assembly]).returncode


if __name__ == "__main__":
    raise SystemExit(main())
