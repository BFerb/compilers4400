"""Compare the compiled RV32 programs with the same source executed by the JDK."""
import argparse
import os
from pathlib import Path
import re
import subprocess
import tempfile

TESTS = Path(__file__).resolve().parent
JAVA_BIN = Path(os.environ["JAVA_HOME"]) / "bin" if "JAVA_HOME" in os.environ else None

def run(tool, args, **options):
    exe = str(JAVA_BIN / tool) if JAVA_BIN else tool
    result = subprocess.run([exe, *map(str, args)], text=True, capture_output=True,
                            timeout=60, **options)
    if result.returncode:
        raise RuntimeError(result.stderr or result.stdout or f"exit {result.returncode}")
    return result.stdout

XINU = """
class Xinu {
    private static final java.util.Scanner input = new java.util.Scanner(System.in);
    static void printint(int n) { System.out.println(n); }
    static void print(String s) { System.out.print(s); }
    static void println() { System.out.println(); }
    static int readint() { return input.nextInt(); }
}
"""

def compare(source, work, compiler, simulator):
    work.mkdir()
    io_stub = work / "Xinu.java"
    io_stub.write_text(XINU)
    run("javac", ["-d", work, io_stub, source])
    main = re.search(r"\bclass\s+(\w+)\s*\{\s*public\s+static\s+void\s+main",
                     source.read_text()).group(1)
    stdin = "17\n"
    expected = run("java", ["-cp", work, main], input=stdin)
    assembly = run("java", ["-cp", compiler, "Assem.Compiler", source])
    program = work / "run.s"
    program.write_text((TESTS / "rars-runtime.s").read_text() + "\n" + assembly)
    actual = run("java", ["-jar", simulator, "nc", "me", "ae1", "se1", program], input=stdin)
    if actual != expected:
        raise AssertionError(f"expected {expected[:180]!r}, got {actual[:180]!r}")

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("rars", type=Path)
    parser.add_argument("--classpath", type=Path, default=TESTS.parent)
    args = parser.parse_args()
    failures = 0
    with tempfile.TemporaryDirectory() as temp:
        for source in sorted((TESTS / "programs").glob("*.java")):
            if source.stem == "ThreadGood":
                print("SKIP ThreadGood (requires the Xinu thread runtime)")
                continue
            try:
                compare(source, Path(temp) / source.stem, args.classpath.resolve(), args.rars.resolve())
                print("PASS", source.stem, flush=True)
            except (RuntimeError, AssertionError, subprocess.TimeoutExpired) as error:
                print("FAIL", source.stem, str(error)[:1500], flush=True)
                failures += 1
    raise SystemExit(bool(failures))

if __name__ == "__main__":
    main()
