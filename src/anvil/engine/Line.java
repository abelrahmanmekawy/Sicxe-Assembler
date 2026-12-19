package anvil.engine;

/** One source line after lexing.  Mutable only for the line number given by the rearranger. */
public final class Line {
    public final int origNo;        // line number in the file as submitted
    public int no;                  // line number in the rearranged source
    public final String raw;
    public String label = "";
    public String prefix = "";      // "", "+" or "&"
    public String op = "";          // upper case, no prefix
    public String operand = "";
    public String comment = "";
    public boolean remark;          // whole line is a comment

    public Line(int origNo, String raw) { this.origNo = origNo; this.raw = raw; }

    public String word() { return prefix + op; }

    /** Short human form used in messages: LABEL +OP OPERAND. */
    public String brief() {
        StringBuilder b = new StringBuilder();
        for (String p : new String[]{label, word(), operand}) {
            if (p.isEmpty()) continue;
            if (b.length() > 0) b.append(' ');
            b.append(p);
        }
        return b.toString();
    }

    /** Canonical fixed layout: label 1-8, prefix 9, operation 10-17, operand 19-35, comment 36+. */
    public String render() {
        if (remark) return raw.stripTrailing();
        StringBuilder b = new StringBuilder();
        b.append(pad(label, 8)).append(prefix.isEmpty() ? " " : prefix).append(pad(op, 8)).append(' ');
        b.append(pad(operand, 17));
        if (!comment.isEmpty()) b.append(' ').append(comment);
        return b.toString().stripTrailing();
    }

    static String pad(String s, int w) {
        if (s.length() >= w) return s;
        return s + " ".repeat(w - s.length());
    }
}
