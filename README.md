# COSC 4400 Compiler Projects

Marquette University
Fall 2026

## Project 1
MiniJava Scanner

## End-to-end MiniJava compiler

Run these commands from `Project8` with JDK 21, Python 3, and RARS 1.6. Use your RARS JAR path in each command. The builder uses the checked-in Java parser and produces an executable compiler JAR. On a case-insensitive checkout it uses Git to recover the source file hidden by the `Tree.Exp` and `Tree.EXP` filename collision.

```sh
java BuildCompiler.java
python run.py tests/programs/Factorial.java --rars /path/to/rars.jar
python run.py tests/programs/ThreadGood.java --rars /path/to/rars.jar
python tests/end_to_end.py /path/to/rars.jar
```

Factorial prints `3628800`. Replace its source path with another MiniJava program to run it. To inspect the RV32 assembly, use `java -jar build/minijava.jar tests/programs/Factorial.java`. The compiler also accepts standard input. On a case-sensitive course machine, the existing `make` target builds the earlier stage tools and the final driver. Pass `--classpath .` to the Python commands to use that build.

The RARS runtime implements allocation, array and null traps, Xinu console I/O, cooperative scheduling, and reentrant synchronized methods. Workers run when the current thread yields, sleeps, waits for a monitor, or finishes. Each worker has a 64 KiB stack. The simulator interprets sleep durations in milliseconds and prints a newline after each `Xinu.printint`.

The suite executes every repository example and a thread handoff regression. It compares output against a JDK run with a small Xinu adapter. For ThreadGood, it checks both executions against the legal output orders because either worker can acquire the monitor first.
