package Riscv;

import Assem.Instr;
import Temp.Temp;
import java.io.PrintWriter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Assign each virtual register a frame slot. Scratch registers are live for one instruction. */
public class AssemblyWriter {
    private final RiscvFrame frame;
    private final PrintWriter out;
    private final Map<Temp, Integer> slots = new HashMap<>();
    private int depth;
    private final int savedFp;

    public AssemblyWriter(RiscvFrame frame, PrintWriter out) {
        this.frame = frame;
        this.out = out;
        depth = -frame.localsOffset;
        savedFp = nextSlot();
    }

    private int nextSlot() {
        depth += frame.wordSize();
        return -depth;
    }

    private void reserve(Temp[] operands) {
        if (operands == null) return;
        for (Temp temp : operands)
            if (frame.tempMap(temp) == null)
                slots.computeIfAbsent(temp, unused -> nextSlot());
    }

    private void memory(String op, String reg, int offset, String base) {
        if (offset < -2048 || offset > 2047) {
            out.println("\tli t6, " + offset);
            out.println("\tadd t6, " + base + ", t6");
            base = "t6";
            offset = 0;
        }
        out.printf("\t%s %s, %d(%s)%n", op, reg, offset, base);
    }

    public void write(List<Instr> code) {
        for (Instr i : code) {
            reserve(i.use);
            reserve(i.def);
        }
        int frameBytes = (depth + frame.maxArgOffset + 15) & ~15;
        out.println(frame.name + ":");
        out.println("\tmv t5, sp");
        out.println("\tli t6, " + frameBytes);
        out.println("\tsub sp, sp, t6");
        memory("sw", "s0", savedFp, "t5");
        out.println("\tmv s0, t5");
        for (Instr i : code) emit(i);
        out.println("\tmv sp, s0");
        memory("lw", "s0", savedFp, "sp");
        out.println("\tret");
    }

    private void emit(Instr i) {
        // Instruction selection has at most two explicit sources and one destination.
        // Call-clobber metadata names only physical registers.
        Map<Temp, String> scratch = new HashMap<>();
        if (i.use != null) {
            for (Temp temp : i.use) {
                if (!slots.containsKey(temp) || scratch.containsKey(temp)) continue;
                if (scratch.size() >= 2) throw new IllegalStateException("Too many virtual sources");
                String reg = scratch.isEmpty() ? "t3" : "t4";
                scratch.put(temp, reg);
                memory("lw", reg, slots.get(temp), "s0");
            }
        }
        if (i.def != null)
            for (Temp temp : i.def)
                if (slots.containsKey(temp)) scratch.putIfAbsent(temp, "t5");
        out.println(i.format(temp -> slots.containsKey(temp) ? scratch.get(temp) : frame.tempMap(temp)));
        if (i.def != null)
            for (Temp temp : i.def)
                if (slots.containsKey(temp)) memory("sw", scratch.get(temp), slots.get(temp), "s0");
    }
}
