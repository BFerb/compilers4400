# COSC 4400 Compiler Projects

Marquette University
Fall 2026

## Project 1
MiniJava Scanner

## End-to-end MiniJava compiler

From `Project8` on a case-sensitive filesystem, run `make` with a JDK and JavaCC on the path. The compiler accepts a source file or standard input and writes RV32 assembly to standard output.

```sh
java Assem.Compiler tests/programs/Factorial.java > Factorial.s
cat tests/rars-runtime.s Factorial.s > Factorial-run.s
java -jar /path/to/rars.jar nc me ae1 se1 Factorial-run.s
```

Factorial prints `3628800`. The test runtime supplies allocation, bounds and null traps, and basic Xinu I/O for RARS 1.6. Running programs that create or synchronize threads requires additional Xinu integration.

Run `python tests/end_to_end.py /path/to/rars.jar` from `Project8` to compare each single-threaded example's entire output with a JDK run. For an already-built compiler JAR, add `--classpath /path/to/compiler.jar`. The test runtime prints one line per `Xinu.printint` call.
