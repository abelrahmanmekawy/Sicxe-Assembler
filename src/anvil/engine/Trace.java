package anvil.engine;

import java.util.*;

/** R7: the text trace.  The state is shown after every line of the rearranged source. */
public final class Trace {
    private Trace() {}

    private static final String HEAVY = "=".repeat(78);
    private static final String LIGHT = "-".repeat(78);

    private static String refs(List<Step.RefView> refs) {
        if (refs.isEmpty()) return "-";
        StringBuilder b = new StringBuilder();
        for (Step.RefView r : refs) { if (b.length() > 0) b.append(", "); b.append(Codec.hex6(r.addr())).append(" (line ").append(r.line()).append(')'); }
        return b.toString();
    }

    private static void symbolTable(StringBuilder o, List<Step.SymView> syms, String indent) {
        if (syms.isEmpty()) { o.append(indent).append("(no symbols yet)\n"); return; }
        o.append(indent).append(String.format("%-10s %-8s %-8s %s%n", "SYMBOL", "ADDRESS", "DEFINED", "PENDING REFERENCES"));
        for (Step.SymView s : syms)
            o.append(indent).append(String.format("%-10s %-8s %-8s %s%n", s.name(), s.defined() ? Codec.hex6(s.addr()) : "------", s.defined() ? "yes" : "NO", refs(s.refs())));
    }

    private static void literalTable(StringBuilder o, List<Step.LitView> lits, String indent) {
        if (lits.isEmpty()) { o.append(indent).append("(no literals yet)\n"); return; }
        o.append(indent).append(String.format("%-16s %-4s %-8s %-7s %s%n", "LITERAL", "LEN", "ADDRESS", "PLACED", "PENDING REFERENCES"));
        for (Step.LitView l : lits)
            o.append(indent).append(String.format("%-16s %-4d %-8s %-7s %s%n", l.text(), l.length(), l.placed() ? Codec.hex6(l.addr()) : "------", l.placed() ? "yes" : "NO", refs(l.refs())));
    }

    public static String render(Assembly a) {
        OnePass p = a.pass;
        StringBuilder o = new StringBuilder();
        o.append(HEAVY).append('\n');
        o.append("ANVIL  |  one-pass SIC/XE assembler  |  trace\n");
        o.append(String.format("program %-6s   start %s   length %s   entry %s   errors %d%n",
            p.programName(), Codec.hex6(p.startAddress()), Codec.hex6(p.length()), Codec.hex6(p.entry()), p.problems().size()));
        o.append(HEAVY).append("\n\n");

        o.append("PART 1 - REARRANGEMENT (R1)\n").append(LIGHT).append('\n');
        if (a.verdicts.isEmpty()) {
            o.append("no labeled variable definitions were considered\n");
        } else {
            long moved = a.verdicts.stream().filter(Rearranger.Verdict::moved).count();
            o.append(moved).append(" of ").append(a.verdicts.size()).append(" variables moved under START\n\n");
            for (Rearranger.Verdict v : a.verdicts) {
                if (v.moved()) o.append(String.format("  MOVED      %-8s source line %d -> line %d%n", v.label(), v.origNo(), v.newNo()));
                else o.append(String.format("  STAYS      %-8s at line %d: %s%n", v.label(), v.newNo(), v.reason()));
            }
        }

        o.append("\nPART 2 - THE PASS, ONE BLOCK PER LINE (R7)\n").append(LIGHT).append('\n');
        List<Tape.Rec> done = p.tape().done();
        for (Step s : p.steps()) {
            o.append('\n');
            o.append(String.format("#%03d  LOCCTR %s  |  %s%n", s.no, s.loc == null ? "------" : Codec.hex6(s.loc), s.text));
            if (s.kind.equals("remark")) { o.append("      (comment line, state unchanged)\n"); continue; }
            StringBuilder obj = new StringBuilder();
            for (Step.Item it : s.items) {
                if (it.kind().equals("fix")) continue;
                if (obj.length() > 0) obj.append(' ');
                obj.append(it.hex());
                if (it.kind().equals("dummy")) obj.append(" (dummy zeros)");
            }
            o.append("  object code : ").append(obj.length() == 0 ? "(none)" : obj).append('\n');
            for (Step.Event e : s.events) o.append(e.type().equals("error") ? "  ** ERROR ** " : "  - ").append(e.text()).append('\n');
            o.append("  symbol table\n");
            symbolTable(o, s.syms, "      ");
            o.append("  literal table\n");
            literalTable(o, s.lits, "      ");
            o.append("  records so far\n");
            o.append("      ").append(s.header).append('\n');
            for (int k = 0; k < s.doneCount; k++) o.append("      ").append(done.get(k).text(a.sep)).append('\n');
            if (s.open != null) o.append("      ").append(s.open).append("      <-- open record\n");
            if (s.endRecord != null) o.append("      ").append(s.endRecord).append('\n');
        }

        o.append('\n').append("PART 3 - RESULT\n").append(LIGHT).append('\n');
        o.append("final symbol table\n");
        symbolTable(o, p.symbols(), "  ");
        o.append("final literal table\n");
        literalTable(o, p.literals(), "  ");
        o.append("object program\n");
        for (String ln : p.objectProgram().split("\n")) o.append("  ").append(ln).append('\n');
        o.append("errors: ").append(p.problems().size()).append('\n');
        for (OnePass.Problem e : p.problems())
            o.append(String.format("  line %d (source line %d) [%s] %s%n", e.line(), e.orig(), e.category(), e.text()));
        return o.toString();
    }
}
