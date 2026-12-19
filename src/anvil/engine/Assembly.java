package anvil.engine;

import java.util.*;

/** One whole run: lex, rearrange, assemble.  The three output files are produced from it. */
public final class Assembly {
    public final String source;
    public final String sep;
    public final List<Line> original;
    public final List<Line> ordered;
    public final List<Rearranger.Verdict> verdicts;
    public final OnePass pass;

    private Assembly(String source, String sep, List<Line> original, List<Line> ordered,
                     List<Rearranger.Verdict> verdicts, OnePass pass) {
        this.source = source; this.sep = sep; this.original = original; this.ordered = ordered;
        this.verdicts = verdicts; this.pass = pass;
    }

    public static String separator(String name) {
        return switch (name == null ? "space" : name) { case "caret" -> "^"; case "none" -> ""; default -> " "; };
    }

    public static Assembly of(String source, String sepName, boolean rearrange) {
        String sep = separator(sepName);
        List<Line> original = Lexer.lex(source);
        List<Line> ordered;
        List<Rearranger.Verdict> verdicts;
        if (rearrange) {
            Rearranger.Outcome o = Rearranger.run(original);
            ordered = o.lines();
            verdicts = o.verdicts();
        } else {
            ordered = original;
            verdicts = List.of();
            int n = 1;
            for (Line l : ordered) l.no = n++;
        }
        return new Assembly(source, sep, original, ordered, verdicts, OnePass.run(ordered, sep));
    }

    public String objectText() { return pass.objectProgram(); }
    public String rearrangedText() { return Rearranger.text(ordered); }
    public String traceText() { return Trace.render(this); }
    public List<OnePass.Problem> problems() { return pass.problems(); }
}
