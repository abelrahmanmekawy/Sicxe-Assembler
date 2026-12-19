package anvil.engine;

import java.util.*;

/**
 * The one-pass assembler (R2 to R5, R7, R8).
 *
 * The rearranged lines are read exactly once and never looked at again.  An address that is not
 * known yet becomes dummy zeros plus an entry on a forward-reference list; when the symbol (or the
 * literal pool) turns up, one correction T record per entry rewrites the whole instruction.
 * After every line a {@link Step} captures the whole state, so the text trace and the
 * graphical interface are both read from the same data.
 */
public final class OnePass {
    public record Problem(int line, int orig, String category, String text) {}

    private static final class Sym {
        final String name; int addr; boolean defined; final List<Ref> refs = new ArrayList<>();
        Sym(String name) { this.name = name; }
    }

    private static final class Lit {
        final String text; final byte[] data; int addr; boolean placed; final List<Ref> refs = new ArrayList<>();
        Lit(String text, byte[] data) { this.text = text; this.data = data; }
    }

    private final List<Line> lines;
    private final String sep;
    private final Map<String, Sym> symtab = new LinkedHashMap<>();
    private final Map<String, Lit> littab = new LinkedHashMap<>();
    private final Map<Integer, Integer> origOf = new HashMap<>();
    private final Tape tape = new Tape();
    private final List<Problem> problems = new ArrayList<>();
    private final List<Step> steps = new ArrayList<>();

    private String name = "";
    private int start, loc, length, entry;
    private Integer firstInstruction;
    private boolean ended, memoryWarned;

    // state of the line being assembled
    private Line current;
    private List<Step.Item> items = new ArrayList<>();
    private List<Step.Event> events = new ArrayList<>();
    private boolean lineHadError;

    private OnePass(List<Line> lines, String sep) {
        this.lines = lines;
        this.sep = sep;
        for (Line l : lines) origOf.put(l.no, l.origNo);
    }

    public static OnePass run(List<Line> lines, String sep) {
        OnePass p = new OnePass(lines, sep);
        p.pass();
        return p;
    }

    // ------------------------------------------------------------------ results

    public List<Step> steps() { return steps; }
    public List<Problem> problems() { return problems; }
    public Tape tape() { return tape; }
    public String programName() { return name; }
    public int startAddress() { return start; }
    public int length() { return length; }
    public int entry() { return entry; }
    public boolean ended() { return ended; }

    public String header() {
        return "H" + sep + String.format("%-6s", name.length() > 6 ? name.substring(0, 6) : name) + sep
            + Codec.hex6(start) + sep + Codec.hex6(ended ? length : 0);
    }

    public String endRecord() { return ended ? "E" + sep + Codec.hex6(entry) : null; }

    public String objectProgram() {
        StringBuilder b = new StringBuilder(header()).append('\n');
        for (Tape.Rec r : tape.done()) b.append(r.text(sep)).append('\n');
        if (ended) b.append(endRecord()).append('\n');
        return b.toString();
    }

    public List<Step.SymView> symbols() { return symView(); }
    public List<Step.LitView> literals() { return litView(); }

    // ------------------------------------------------------------------ the pass

    private void pass() {
        boolean started = false;
        for (Line l : lines) {
            current = l;
            items = new ArrayList<>();
            events = new ArrayList<>();
            lineHadError = false;
            int before = loc;
            if (l.remark) { snapshot(l, null, "remark", 0, 0); continue; }
            if (!started) {
                started = true;
                if (l.op.equals("START")) { begin(l); snapshot(l, loc, "start", 0, 0); continue; }
                report(Shape.Cat.STRUCTURE, "START statement is missing; assembling from address 0");
                lineHadError = false;          // the statement itself is fine
            }
            if (ended) break;
            Shape sh = statement(l);
            String kind = lineHadError ? "error" : switch (l.op) {
                case "END" -> "end";
                case "LTORG" -> "ltorg";
                case "RESW", "RESB" -> "reserve";
                case "WORD", "BYTE" -> "data";
                default -> sh.kind == Shape.Kind.INSTR ? "code" : "data";
            };
            snapshot(l, before, kind, sh.size, sh.fmt);
        }
        if (!ended) {
            current = lines.isEmpty() ? new Line(0, "") : lines.get(lines.size() - 1);
            items = new ArrayList<>();
            events = new ArrayList<>();
            report(Shape.Cat.STRUCTURE, "END statement is missing");
            finish(null);
            if (!steps.isEmpty()) {                 // show the closing state on the last step
                Step last = steps.get(steps.size() - 1);
                last.items = merge(last.items, items);
                last.events = merge(last.events, events);
                fill(last);
            }
        }
    }

    private static <T> List<T> merge(List<T> a, List<T> b) {
        List<T> out = new ArrayList<>(a);
        out.addAll(b);
        return out;
    }

    private void begin(Line l) {
        name = l.label;
        if (!l.operand.isEmpty()) {
            try { start = Integer.parseInt(l.operand, 16); if (start < 0 || start > 0xFFFFF) throw new NumberFormatException(); }
            catch (NumberFormatException e) { start = 0; report(Shape.Cat.OPERAND, "START needs a hexadecimal address up to FFFFF, found '" + l.operand + "'"); }
        }
        loc = start;
        event("start", "program '" + name + "' starts at " + Codec.hex6(start));
    }

    private Shape statement(Line l) {
        Shape sh = Shape.of(l);
        String problem = sh.error, cat = sh.category;
        if (l.op.equals("START")) { problem = "START may appear only once, as the first statement"; cat = Shape.Cat.STRUCTURE; }

        if (!l.label.isEmpty()) {
            Sym old = symtab.get(l.label);
            if (old != null && old.defined) { problem = "duplicate label '" + l.label + "'"; cat = Shape.Cat.DUPLICATE; }
            else if (!Shape.Cat.LABEL.equals(sh.category)) define(l.label);
        }

        if (l.op.equals("END") && sh.kind == Shape.Kind.DIRECTIVE) {
            if (problem != null) report(cat, problem);
            finish(l);
            return sh;
        }
        if (sh.kind == Shape.Kind.INSTR && firstInstruction == null) firstInstruction = loc;

        int emitted = items.size();
        if (problem != null) report(cat, problem);
        else if (l.op.equals("LTORG")) placePool();
        else if (l.op.equals("RESW") || l.op.equals("RESB")) {
            tape.flush();
            event("reserve", "reserve " + sh.size + " byte" + (sh.size == 1 ? "" : "s") + ", no object code");
        } else if (sh.target == Shape.Target.SYMBOL || sh.target == Shape.Target.LITERAL
                || (sh.kind == Shape.Kind.INSTR && (sh.fmt == 3 || sh.fmt == 4 || sh.fmt == 6))) {
            reference(l, sh);
        } else if (sh.data.length > 0) {
            emit(loc, sh.data, 0, sh.kind == Shape.Kind.INSTR ? "code" : "data", sh.fmt, "", l.no);
        }

        if (sh.size > 0 && items.size() == emitted) tape.flush();      // a hole in memory ends the record
        loc += sh.size;
        if (!memoryWarned && loc > 0x100000) {
            memoryWarned = true;
            report(Shape.Cat.MEMORY, "the program does not fit in the 1 MB memory of SIC/XE");
        }
        return sh;
    }

    // ------------------------------------------------------------------ references

    private void reference(Line l, Shape sh) {
        Ref.Kind kind = l.op.equals("WORD") ? Ref.Kind.WORD : switch (sh.fmt) { case 4 -> Ref.Kind.F4; case 6 -> Ref.Kind.F6; default -> Ref.Kind.F3; };
        Ref ref = new Ref(loc, l.no, kind, sh.opcode, sh.n, sh.i, sh.x);

        if (sh.target == Shape.Target.NONE || sh.target == Shape.Target.NUMBER) {
            emit(loc, Codec.numeric(ref, sh.value), 0, "code", sh.fmt, "", l.no);
            return;
        }

        List<Ref> pending;
        boolean known;
        int address;
        if (sh.target == Shape.Target.SYMBOL) {
            Sym s = symtab.computeIfAbsent(sh.name, Sym::new);
            pending = s.refs; known = s.defined; address = s.addr;
        } else {
            Lit lit = littab.computeIfAbsent(sh.name, k -> new Lit(k, sh.data));
            pending = lit.refs; known = lit.placed; address = lit.addr;
        }

        if (known) {
            try {
                emit(loc, Codec.encode(ref, address), ref.mask(), "code", sh.fmt, sh.name, l.no);
            } catch (Codec.OutOfRange e) {
                report(e.category, e.getMessage() + " (reference to " + sh.name + ")");
            }
        } else {
            pending.add(ref);
            try { emit(loc, Codec.encode(ref, null), 0, "dummy", sh.fmt, sh.name, l.no); }
            catch (Codec.OutOfRange e) { throw new IllegalStateException(e); }
            event("forward", sh.name + " is not known yet: dummy zeros written at " + Codec.hex6(loc) + ", reference queued");
        }
    }

    private void define(String label) {
        Sym s = symtab.computeIfAbsent(label, Sym::new);
        s.addr = loc;
        s.defined = true;
        event("define", label + " := " + Codec.hex6(loc));
        if (!s.refs.isEmpty()) {
            tape.flush();
            event("flush", "open T record closed before " + s.refs.size() + " correction" + (s.refs.size() == 1 ? "" : "s"));
            List<Ref> queue = new ArrayList<>(s.refs);
            s.refs.clear();
            for (Ref r : queue) correct(r, s.addr, label);
        }
    }

    private void placePool() {
        List<Lit> pool = new ArrayList<>();
        for (Lit lit : littab.values()) if (!lit.placed) pool.add(lit);
        if (pool.isEmpty()) { event("note", "no literal is waiting for a pool"); return; }
        for (Lit lit : pool) {
            lit.addr = loc;
            lit.placed = true;
            emit(loc, lit.data, 0, "pool", 0, lit.text, current.no);
            event("pool", lit.text + " placed at " + Codec.hex6(loc) + " (" + lit.data.length + " byte" + (lit.data.length == 1 ? "" : "s") + ")");
            loc += lit.data.length;
        }
        tape.flush();
        for (Lit lit : pool) {
            List<Ref> queue = new ArrayList<>(lit.refs);
            lit.refs.clear();
            for (Ref r : queue) correct(r, lit.addr, lit.text);
        }
    }

    private void correct(Ref r, int target, String label) {
        try {
            byte[] bytes = Codec.encode(r, target);
            tape.fix(r.addr(), bytes, r.mask());
            items.add(new Step.Item(r.addr(), Codec.hex(bytes), "fix", fmtOf(r), r.mask(), label, r.line()));
            event("fix", label + ": rewrite " + Codec.hex6(r.addr()) + " as " + Codec.hex(bytes) + " (mask " + String.format("%03X", r.mask()) + ")");
        } catch (Codec.OutOfRange e) {
            reportAt(r.line(), e.category, e.getMessage() + " (reference to " + label + "); no correction written");
        }
    }

    private static int fmtOf(Ref r) { return switch (r.kind()) { case F3 -> 3; case F4 -> 4; case F6 -> 6; case WORD -> 0; }; }

    private void finish(Line endLine) {
        placePool();
        for (Sym s : symtab.values()) {
            if (!s.defined && !s.refs.isEmpty()) {
                StringBuilder at = new StringBuilder();
                for (Ref r : s.refs) at.append(at.length() == 0 ? "" : ", ").append(r.line());
                reportAt(s.refs.get(0).line(), Shape.Cat.UNDEFINED, "undefined symbol '" + s.name + "' at END (used on line " + at + ")");
            }
        }
        tape.flush();
        length = loc - start;
        entry = firstInstruction != null ? firstInstruction : start;
        if (endLine != null && !endLine.operand.isEmpty()) {
            Sym target = symtab.get(endLine.operand);
            if (target != null && target.defined) entry = target.addr;
            else report(Shape.Cat.UNDEFINED, "undefined symbol '" + endLine.operand + "' in the END operand");
        }
        ended = true;
        event("end", "program length " + Codec.hex6(length) + ", entry point " + Codec.hex6(entry));
    }

    // ------------------------------------------------------------------ bookkeeping

    private void emit(int addr, byte[] data, int mask, String kind, int fmt, String target, int line) {
        tape.put(addr, data, mask);
        items.add(new Step.Item(addr, Codec.hex(data), kind, fmt, mask, target, line));
    }

    private void event(String type, String text) { events.add(new Step.Event(type, text)); }

    private void report(String cat, String text) { reportAt(current.no, cat, text); }

    private void reportAt(int line, String cat, String text) {
        problems.add(new Problem(line, origOf.getOrDefault(line, line), cat, text));
        if (line == current.no) lineHadError = true;
        event("error", "line " + line + ": " + text);
    }

    private List<Step.SymView> symView() {
        List<Step.SymView> out = new ArrayList<>();
        for (Sym s : symtab.values()) out.add(new Step.SymView(s.name, s.defined ? s.addr : -1, s.defined, refViews(s.refs)));
        return out;
    }

    private List<Step.LitView> litView() {
        List<Step.LitView> out = new ArrayList<>();
        for (Lit l : littab.values())
            out.add(new Step.LitView(l.text, l.data.length, l.placed ? l.addr : -1, l.placed, Codec.hex(l.data), refViews(l.refs)));
        return out;
    }

    private static List<Step.RefView> refViews(List<Ref> refs) {
        List<Step.RefView> out = new ArrayList<>();
        for (Ref r : refs) out.add(new Step.RefView(r.addr(), r.line(), r.kind().name()));
        return out;
    }

    private void fill(Step s) {
        s.syms = symView();
        s.lits = litView();
        s.doneCount = tape.done().size();
        s.open = tape.open() == null ? null : tape.open().text(sep);
        s.header = header();
        s.endRecord = endRecord();
    }

    private void snapshot(Line l, Integer locBefore, String kind, int size, int fmt) {
        Step s = new Step();
        s.index = steps.size();
        s.no = l.no;
        s.orig = l.origNo;
        s.loc = locBefore;
        s.next = loc;
        s.text = l.render();
        s.label = l.label;
        s.word = l.word();
        s.operand = l.operand;
        s.comment = l.comment;
        s.kind = kind;
        s.size = size;
        s.fmt = fmt;
        s.items = items;
        s.events = events;
        fill(s);
        steps.add(s);
    }
}
