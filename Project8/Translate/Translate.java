/**
 * COSC 4400 - Project #7
 * Translates checked MiniJava AST nodes into intermediate representation.
 * @authors Nick Grons, Ben Ferber
 * Integration edit assisted by OpenAI Codex. Prompts: "The final compilers
 * project is making what we have up till project 9 into a fully functioning
 * compiler" and "begin".
 * Instructor Dr. Brylow
 * TA-BOT:MAILTO nicholas.grons@marquette.edu benjamin.ferber@marquette.edu
 */
/* Copyright (C) 1997-2003, Purdue Research Foundation of Purdue University.
 * All rights reserved.  */
package Translate;

import Temp.Label;
import Temp.Temp;
import Symbol.Symbol;
import Symbol.Table;
import Types.CLASS;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;

/**
 * Implements translation of abstract syntax expressions
 * into intermediate trees.
 */

public class Translate implements Absyn.TreeVisitor
{
    public Frame.Frame frame;
    private CLASS currentClass;

    public Translate(Frame.Frame frame) { this.frame = frame; }


    private static Tree.Exp CONST(int value)  { return new Tree.CONST(value); }
    private static Tree.Exp NAME(Label label) {	return new Tree.NAME(label); }
    private static Tree.Exp TEMP(Temp temp)   {	return new Tree.TEMP(temp); }
    private static Tree.Exp BINOP(int binop, Tree.Exp left, Tree.Exp right)
    {   return new Tree.BINOP(binop, left, right);   }
    private static Tree.Exp MEM(Tree.Exp exp) {	return new Tree.MEM(exp); }
    private static Tree.Exp CALL(Tree.Exp func, List args)
    {	return new Tree.CALL(func, args);   }
    private static Tree.Exp ESEQ(Tree.Stm stm, Tree.Exp exp)
    {
	if (stm == null) return exp;
	return new Tree.ESEQ(stm, exp);
    }

    private static Tree.Stm MOVE(Tree.Exp dst, Tree.Exp src)
    {
	return new Tree.MOVE(dst, src);
    }
    private static Tree.Stm EXP(Tree.Exp exp) {	return new Tree.EXP(exp); }
    private static Tree.Stm JUMP(Label target)
    {	return new Tree.JUMP(target);   }
    private static Tree.Stm CJUMP(int relop, Tree.Exp l, Tree.Exp r,
				  Label t, Label f)
    {	return new Tree.CJUMP(relop, l, r, t, f);   }
    private static Tree.Stm SEQ(Tree.Stm left, Tree.Stm right)
    {
	if (left == null)
	    return right;
	if (right == null)
	    return left;
	return new Tree.SEQ(left, right);
    }
    private static Tree.Stm LABEL(Label label)
    {
	return new Tree.LABEL(label);
    }

    private LinkedList<Frag> frags = new LinkedList<Frag>();
    private boolean executable;

    public static Translate checked(Absyn.Program parse) {
        return checked(parse, false);
    }

    public static Translate checked(Absyn.Program parse, boolean executable) {
        Semant.ClassBuilder builder = new Semant.ClassBuilder();
        builder.build(parse);
        if (builder.hasErrors()) {
            return null;
        }

        Semant.TypeChecker checker =
            new Semant.TypeChecker(builder.getClassEnv());
        checker.check(parse);
        if (checker.hasErrors()) {
            return null;
        }

        Translate translate = new Translate(new Riscv.RiscvFrame());
        translate.executable = executable;
        parse.accept(translate);
        return translate;
    }

    public List<Frag> results() { return frags; }

    private HashMap<String, CLASS>  classEnv  = new HashMap<String, CLASS>();
    private HashMap<Symbol, Label>  methodEnv = new HashMap<Symbol, Label>();
    private HashMap<String, Label>  staticEnv = new HashMap<String, Label>();
    private HashMap<String, Label>  vtableEnv = new HashMap<String, Label>();
    private Table<Frame.Access>     varEnv    = new Table<Frame.Access>();

    private static boolean isThreadClass(CLASS type) {
        for (CLASS c = type; c != null; c = c.parent)
            if (c.name.equals("Thread")) return true;
        return false;
    }

    private Tree.Stm monitorCall(String operation) {
        Tree.Exp receiver = varEnv.get("this").exp(frame);
        return EXP(frame.externalCall(Symbol.symbol(operation),
            java.util.Collections.singletonList(receiver)));
    }

    private Label findMethodLabel(CLASS owner, String name)
    {
        for (CLASS c = owner; c != null; c = c.parent) {
            Label label = methodEnv.get(Symbol.symbol(c.name + "__" + name));
            if (label != null) {
                return label;
            }
        }
        throw new IllegalStateException(
            "No translated method for " + owner.name + "." + name);
    }

    public Exp visit(Absyn.Program n)
    {
        frags.clear();
        classEnv.clear();
        methodEnv.clear();
        vtableEnv.clear();
        staticEnv.clear();
        strings.clear();

        // Register declarations before resolving inherited methods.
        for (Absyn.ClassDecl c : n.classes) {
            if (c.checktype == null) {
                throw new IllegalStateException("Class has not been checked: " + c.name);
            }
            classEnv.put(c.name, c.checktype);
            vtableEnv.put(c.name, new Label(c.name + "__vtable"));
            for (Absyn.MethodDecl m : c.methods) {
                String name = c.name + "__" + m.name;
                methodEnv.put(Symbol.symbol(name), new Label(name));
            }
        }

        // Emit virtual tables in source class order.
        for (Absyn.ClassDecl c : n.classes) {
            LinkedList<Label> methods = new LinkedList<Label>();
            for (Types.FIELD member : c.checktype.instance.methods) {
                methods.add(findMethodLabel(c.checktype, member.name));
            }
            if (executable && isThreadClass(c.checktype)) {
                // Store the thread entry before the vtable so normal dispatch offsets stay valid.
                Types.FIELD run = c.checktype.instance.methods.get("run");
                String target = "_rt_empty_run";
                if (run != null) {
                    Types.FUNCTION fn = (Types.FUNCTION) run.type;
                    if (fn.result instanceof Types.VOID && fn.formals.size() == 0)
                        target = findMethodLabel(c.checktype, "run").toString();
                }
                frags.add(new DataFrag("\t.data\n\t.align 2\n\t.word " + target));
            }
            frags.add(new DataFrag(
                frame.record(vtableEnv.get(c.name), methods)));
        }

        for (Absyn.ClassDecl c : n.classes) {
            c.accept(this);
        }
        return new Nx(null);
    }

    public Exp visit(Absyn.ClassDecl c)
    {
        CLASS previousClass = currentClass;
        currentClass = c.checktype;
        try {
            for (Absyn.MethodDecl m : c.methods) {
                m.accept(this);
            }
        } finally {
            currentClass = previousClass;
        }
        return new Nx(null);
    }

    public Exp visit(Absyn.ThreadDecl c)
    {
        return visit((Absyn.ClassDecl) c);
    }

    public Exp visit(Absyn.MethodDecl m)
    {
        if (currentClass == null) {
            throw new IllegalStateException("Method has no enclosing class");
        }

        boolean entry = m.returnType == null
            && m.name.equals("main") && !(m instanceof Absyn.VoidDecl);
        String name = entry ? "main" : currentClass.name + "__" + m.name;

        Frame.Frame previousFrame = frame;
        frame = frame.newFrame(Symbol.symbol(name));
        varEnv.beginScope();
        try {
            // The reference reserves this first slot for every method.
            varEnv.put("this", frame.allocFormal());
            for (Absyn.Formal parameter : m.params) {
                parameter.accept(this);
            }

            boolean locked = executable && m.synced;
            Tree.Stm body = locked ? monitorCall("rt_enter") : null;
            for (Absyn.VarDecl local : m.locals) {
                body = SEQ(body, local.accept(this).unNx());
            }
            for (Absyn.Stmt statement : m.stmts) {
                body = SEQ(body, statement.accept(this).unNx());
            }

            if (!(m instanceof Absyn.VoidDecl)) {
                Tree.Exp result = m.returnVal == null
                    ? CONST(0) : m.returnVal.accept(this).unEx();
                if (locked) {
                    // Evaluate the return expression under the lock, across the release call.
                    Tree.Exp saved = TEMP(new Temp());
                    body = SEQ(body, MOVE(saved, result));
                    body = SEQ(body, monitorCall("rt_leave"));
                    result = saved;
                }
                body = SEQ(body, MOVE(TEMP(frame.RV()), result));
            } else if (locked) {
                body = SEQ(body, monitorCall("rt_leave"));
            }

            // Assem.Main adds the calling convention moves after trace scheduling.
            frags.add(new ProcFrag(body, frame));
        } finally {
            varEnv.endScope();
            frame = previousFrame;
        }
        return new Nx(null);
    }

    public Exp visit(Absyn.VoidDecl m)
    {
        return visit((Absyn.MethodDecl) m);
    }

    public Exp visit(Absyn.Formal f)
    {
        Frame.Access access = frame.allocFormal();
        varEnv.put(f.name, access);
        return new Nx(null);
    }

    public Exp visit(Absyn.VarDecl v)
    {
        Frame.Access access = frame.allocLocal();
        varEnv.put(v.name, access);
        Tree.Exp value = v.init == null
            ? CONST(0) : v.init.accept(this).unEx();
        return new Nx(MOVE(access.exp(frame), value));
    }

    public Exp visit(Absyn.BooleanType  t)   { return new Nx(null); }
    public Exp visit(Absyn.IntegerType  t)   { return new Nx(null); }
    public Exp visit(Absyn.ArrayType t)      { return new Nx(null); }
    public Exp visit(Absyn.IdentifierType t) { return new Nx(null); }

    public Exp visit(Absyn.AssignStmt s)
    {
        Tree.Exp target = s.target.accept(this).unEx();
        Tree.Exp value = s.value.accept(this).unEx();
        return new Nx(MOVE(target, value));
    }

    public Exp visit(Absyn.BlockStmt b)
    {
        Tree.Stm body = null;
        for (Absyn.Stmt statement : b.stmts) {
            body = SEQ(body, statement.accept(this).unNx());
        }
        return new Nx(body);
    }

    public Exp visit(Absyn.IfStmt s) {
    Exp condition = s.test.accept(this);
    Tree.Stm thenPart = s.thenStmt.accept(this).unNx();
    Label thenLabel = new Label();
    Label done = new Label();

    if (s.elseStmt == null) {
        return new Nx(SEQ(
            condition.unCx(thenLabel, done),
            SEQ(SEQ(LABEL(thenLabel), thenPart), LABEL(done))
        ));
    }

    Tree.Stm elsePart = s.elseStmt.accept(this).unNx();
    Label elseLabel = new Label();

    Tree.Stm test = condition.unCx(thenLabel, elseLabel);
    Tree.Stm thenBlock = SEQ(LABEL(thenLabel), SEQ(thenPart, JUMP(done)));
    Tree.Stm elseBlock = SEQ(LABEL(elseLabel), elsePart);

    return new Nx(SEQ(
        test,
        SEQ(thenBlock, SEQ(elseBlock, LABEL(done)))
    ));
}

    public Exp visit(Absyn.WhileStmt s)
    {
        Exp condition = s.test.accept(this);
        Tree.Stm statements = s.body.accept(this).unNx();
        Label done = new Label();
        Label test = new Label();
        Label body = new Label();

        Tree.Stm code = SEQ(
            SEQ(
                SEQ(LABEL(test), condition.unCx(body, done)),
                SEQ(SEQ(LABEL(body), statements), JUMP(test))),
            LABEL(done));
        return new Nx(code);
    }

    private Exp Ex(int op, Absyn.BinOpExpr e)
    {
        Exp e1 = e.e1.accept(this);
		Exp e2 = e.e2.accept(this);
		return new Ex(BINOP(op, e1.unEx(), e2.unEx()));
    }

    public Exp visit(Absyn.AddExpr e) { return Ex(Tree.BINOP.PLUS, e); }
    public Exp visit(Absyn.DivExpr e) { return Ex(Tree.BINOP.DIV, e); }
    public Exp visit(Absyn.MulExpr e) { return Ex(Tree.BINOP.MUL, e); }
    public Exp visit(Absyn.SubExpr e) { return Ex(Tree.BINOP.MINUS, e); }

    public Exp visit(Absyn.NegExpr e)
    {
	return new Ex(BINOP(Tree.BINOP.MINUS,
			    CONST(0), e.e.accept(this).unEx()));
    }

    public Exp visit(Absyn.AndExpr e)
    {
        Exp e1 = e.e1.accept(this);
	Exp e2 = e.e2.accept(this);
	// Short-circuit Boolean AND, with false == 0.
	return new IfThenElseExp(e1, e2, new Ex(CONST(0)));
    }

    public Exp visit(Absyn.OrExpr e)
    {
        Exp e1 = e.e1.accept(this);
        Exp e2 = e.e2.accept(this);
        return new IfThenElseExp(e1, new Ex(CONST(1)), e2);
    }

    private Exp RelCx(int op, Absyn.BinOpExpr e)
    {
        Exp e1 = e.e1.accept(this);
	Exp e2 = e.e2.accept(this);
	return new RelCx(op, e1.unEx(), e2.unEx());
    }

    public Exp visit(Absyn.GreaterExpr e)  { return RelCx(Tree.CJUMP.GT, e); }
    public Exp visit(Absyn.LesserExpr e)   { return RelCx(Tree.CJUMP.LT, e); }
    public Exp visit(Absyn.EqualExpr e)    { return RelCx(Tree.CJUMP.EQ, e); }
    public Exp visit(Absyn.NotEqExpr e)    { return RelCx(Tree.CJUMP.NE, e); }

    public Exp visit(Absyn.NotExpr e)
    {
        Exp exp = e.e.accept(this);
        return new IfThenElseExp(exp, new Ex(CONST(0)), new Ex(CONST(1)));
    }

    public Exp visit(Absyn.NewArrayExpr e)
    {
        if (e.dimensions.isEmpty() || e.dimensions.getFirst() == null) {
            throw new IllegalStateException("Array allocation needs a size");
        }

        // Allocate the outer dimension; trailing [] dimensions remain unallocated.
        Tree.Exp size = e.dimensions.getFirst().accept(this).unEx();
        Temp length = new Temp();

        LinkedList<Tree.Exp> arguments = new LinkedList<Tree.Exp>();
        arguments.add(TEMP(length));
        arguments.add(TEMP(length));

        return new Ex(ESEQ(
            MOVE(TEMP(length), size),
            frame.externalCall(Symbol.symbol("new"), arguments)));
    }

    private Tree.Exp xinuCall(
        String name, Iterable<Absyn.Expr> arguments)
    {
        LinkedList<Tree.Exp> actuals = new LinkedList<Tree.Exp>();
        for (Absyn.Expr argument : arguments) {
            actuals.add(argument.accept(this).unEx());
        }
        return frame.externalCall(Symbol.symbol(name), actuals);
    }

    public Exp visit(Absyn.XinuCallStmt s)
    {
        return new Nx(EXP(xinuCall(s.method, s.args)));
    }

    public Exp visit(Absyn.XinuCallExpr e)
    {
        return new Ex(xinuCall(e.name, e.args));
    }

    public Exp visit(Absyn.CallExpr e)
    {
        Tree.Exp receiver = e.receiver.accept(this).unEx();
        LinkedList<Tree.Exp> arguments = new LinkedList<Tree.Exp>();
        for (Absyn.Expr argument : e.args) {
            arguments.add(argument.accept(this).unEx());
        }

        Temp object = new Temp();
        Label ok = new Label();
        arguments.addFirst(TEMP(object));

        Tree.Exp vtable = MEM(BINOP(
            Tree.BINOP.PLUS, TEMP(object), CONST(-frame.wordSize())));
        Tree.Exp method = MEM(BINOP(
            Tree.BINOP.PLUS, vtable, CONST(e.typeIndex * frame.wordSize())));

        Tree.Stm check = SEQ(
            MOVE(TEMP(object), receiver),
            SEQ(
                CJUMP(Tree.CJUMP.EQ, TEMP(object), CONST(0),
                      frame.badPtr(), ok),
                LABEL(ok)));

        return new Ex(ESEQ(check, CALL(method, arguments)));
    }

    public Exp visit(Absyn.FalseExpr e)
    {   return new Ex(CONST(0));  }

    public Exp visit(Absyn.IntegerLiteral e)
    {   return new Ex(CONST(e.value));   }

    public Exp visit(Absyn.NullExpr e)
    {   return new Ex(CONST(0));   }

    public Exp visit(Absyn.NewObjectExpr e)
    {
        if (!(e.type instanceof Absyn.IdentifierType)) {
            throw new IllegalStateException("Expected a class type for new");
        }

        String name = ((Absyn.IdentifierType) e.type).id;
        CLASS type = classEnv.get(name);
        Label vtable = vtableEnv.get(name);
        if (type == null || vtable == null) {
            throw new IllegalStateException(
                "Missing allocation information for class: " + name);
        }

        LinkedList<Tree.Exp> arguments = new LinkedList<Tree.Exp>();
        arguments.add(CONST(type.instance.fields.size()));
        arguments.add(NAME(vtable));
        return new Ex(frame.externalCall(Symbol.symbol("new"), arguments));
    }

    private HashMap<String, Label> strings = new HashMap<String, Label>();

    // Our parser retains the source token, including quotes and escapes.
    private static String literalValue(String token)
    {
        if (token.length() < 2 || token.charAt(0) != '"'
                || token.charAt(token.length() - 1) != '"') {
            return token;
        }
        String text = token.substring(1, token.length() - 1);
        StringBuilder value = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c != '\\') {
                value.append(c);
                continue;
            }
            if (++i == text.length()) {
                throw new IllegalArgumentException("Incomplete string escape");
            }
            c = text.charAt(i);
            switch (c) {
            case 'b': value.append('\b'); break;
            case 't': value.append('\t'); break;
            case 'n': value.append('\n'); break;
            case 'f': value.append('\f'); break;
            case 'r': value.append('\r'); break;
            case '"': case '\'': case '\\': value.append(c); break;
            default:
                if (c < '0' || c > '7') {
                    throw new IllegalArgumentException("Invalid string escape: " + c);
                }
                int code = c - '0';
                int limit = c <= '3' ? 3 : 2;
                for (int digits = 1; digits < limit && i + 1 < text.length(); digits++) {
                    char next = text.charAt(i + 1);
                    if (next < '0' || next > '7') break;
                    code = code * 8 + next - '0';
                    i++;
                }
                value.append((char) code);
            }
        }
        return value.toString();
    }

    public Exp visit(Absyn.StringLiteral e)
    {
	String result = literalValue(e.value).intern();
	Label lab = strings.get(result);
	if (lab != null) return new Ex(NAME(lab));
	lab = new Label();
	strings.put(result, lab);

	DataFrag frag = new DataFrag(frame.string(lab, result.intern()));
	frags.add(frag);
	return new Ex(NAME(lab));
    }

    public Exp visit(Absyn.ThisExpr e)
    {
        Frame.Access receiver = varEnv.get("this");
        if (receiver == null) {
            throw new IllegalStateException("No receiver in the current method");
        }
        return new Ex(receiver.exp(frame));
    }

    public Exp visit(Absyn.TrueExpr e)
    {   return new Ex(CONST(1));   }

    public Exp visit(Absyn.FieldExpr e)
    {
        int index = e.typeIndex;
        Tree.Exp exp = e.record.accept(this).unEx();

        Label bad = frame.badPtr();
        Label ok = new Label();
        Temp result = new Temp();

        Tree.Stm check = SEQ(MOVE(TEMP(result), exp),CJUMP(Tree.CJUMP.EQ, TEMP(result), CONST(0), bad, ok));
        return new Ex(ESEQ(
            check,
            ESEQ(
                LABEL(ok),
                MEM(BINOP(
                    Tree.BINOP.PLUS,
                    TEMP(result),
                    CONST(index * frame.wordSize())
                ))
            )
        ));
    }

    public Exp visit(Absyn.IdentifierExpr e)
    {
        Frame.Access access = varEnv.get(e.name);
        if (access != null) {
            return new Ex(access.exp(frame));
        }

        if (currentClass != null) {
            Types.FIELD field = currentClass.instance.fields.get(e.name);
            if (field != null) {
                Absyn.FieldExpr selection =
                    new Absyn.FieldExpr(new Absyn.ThisExpr(), e.name);
                selection.typeIndex = field.index;
                return visit(selection);
            }
        }

        throw new IllegalStateException(
            "No variable or field location for: " + e.name);
    }

    public Exp visit(Absyn.ArrayExpr e)
    {
        Tree.Exp array = e.array.accept(this).unEx();
        Tree.Exp index = e.index.accept(this).unEx();

        Temp base = new Temp();
        Temp subscript = new Temp();
        Label nonnull = new Label();
        Label nonnegative = new Label();
        Label inBounds = new Label();

        Tree.Exp length = MEM(BINOP(
            Tree.BINOP.PLUS, TEMP(base), CONST(-frame.wordSize())));

        Tree.Stm[] checks = {
            MOVE(TEMP(base), array),
            MOVE(TEMP(subscript), index),
            CJUMP(Tree.CJUMP.EQ, TEMP(base), CONST(0),
                  frame.badPtr(), nonnull),
            LABEL(nonnull),
            CJUMP(Tree.CJUMP.LT, TEMP(subscript), CONST(0),
                  frame.badSub(), nonnegative),
            LABEL(nonnegative),
            CJUMP(Tree.CJUMP.GE, TEMP(subscript), length,
                  frame.badSub(), inBounds)
        };

        Tree.Stm code = null;
        for (int i = checks.length - 1; i >= 0; i--) {
            code = SEQ(checks[i], code);
        }

        Tree.Exp element = MEM(BINOP(
            Tree.BINOP.PLUS,
            TEMP(base),
            BINOP(Tree.BINOP.MUL, TEMP(subscript), CONST(frame.wordSize()))));

        return new Ex(ESEQ(code, ESEQ(LABEL(inBounds), element)));
    }
}
