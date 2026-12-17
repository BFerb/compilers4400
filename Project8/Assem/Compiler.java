package Assem;

import Absyn.Program;
import Canon.BasicBlocks;
import Canon.Canon;
import Canon.TraceSchedule;
import Parse.MiniJavaParser;
import Parse.ParseException;
import Parse.TokenMgrError;
import Riscv.AssemblyWriter;
import Riscv.RiscvFrame;
import Translate.DataFrag;
import Translate.Frag;
import Translate.ProcFrag;
import Translate.Translate;
import Tree.Stm;
import java.io.*;
import java.util.LinkedList;

public class Compiler {
    public static void main(String[] args) throws IOException {
        if (args.length > 1) {
            System.err.println("Usage: java Assem.Compiler [file.java | -]");
            System.exit(2);
        }
        try (Reader input = args.length == 0 || args[0].equals("-")
                ? new InputStreamReader(System.in) : new FileReader(args[0])) {
            Program program = new MiniJavaParser(input).Goal();
            Translate translator = Translate.checked(program, true);
            if (translator == null) System.exit(1);
            PrintWriter out = new PrintWriter(System.out);
            for (Frag frag : translator.results()) {
                if (frag instanceof DataFrag) {
                    out.println(((DataFrag) frag).data);
                    continue;
                }
                ProcFrag proc = (ProcFrag) frag;
                RiscvFrame frame = (RiscvFrame) proc.frame;
                LinkedList<Stm> body = new LinkedList<>();
                if (proc.body != null)
                    new TraceSchedule(new BasicBlocks(Canon.linearize(proc.body)), body);
                frame.procEntryExit1(body);
                out.println("\t.text");
                if (frame.name.toString().equals("main")) {
                    out.println("\t.globl main");
                    // The front end also puts the qualified entry in the class vtable.
                    out.println(program.classes.get(0).name + "__main:");
                }
                new AssemblyWriter(frame, out).write(new Riscv.Codegen(frame, true).select(body));
            }
            out.flush();
            if (out.checkError()) throw new IOException("Could not write assembly");
        } catch (ParseException | TokenMgrError e) {
            System.err.println(e.getMessage());
            System.exit(1);
        }
    }
}
