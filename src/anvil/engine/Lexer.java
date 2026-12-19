package anvil.engine;

import java.util.*;

/**
 * Splits source text into {@link Line}s.
 *
 * Accepted layout (free format or the classic fixed columns of TESTFW):
 *   [line-number] [LABEL] OPERATION [OPERAND] [comment]
 * A '.' in the first non-blank position makes a comment line.  In fixed files a token that
 * starts at column 36 or later is a comment, so "END" with a remark and "RSUB" with a remark
 * are read correctly.
 */
public final class Lexer {
    private Lexer() {}

    static final int COMMENT_COL = 35;   // 0-based index of column 36
    static final int OP_FIELD_END = 17;  // operation tokens that start after this are not in the fixed field

    private record Tok(String text, int col) {}

    public static List<Line> lex(String text) {
        List<Line> out = new ArrayList<>();
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        String[] rows = text.split("\r\n|\r|\n", -1);
        for (int k = 0; k < rows.length; k++) {
            String row = rows[k];
            if (row.isBlank()) continue;
            Line line = parse(row, k + 1);
            out.add(line);
            if (!line.remark && line.op.equals("END")) break;
        }
        return out;
    }

    static List<Tok> tokens(String row) {
        List<Tok> toks = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean quoted = false;
        int start = 0, col = 0;
        for (char ch : expandTabs(row).toCharArray()) {
            if (ch == '\u2018' || ch == '\u2019' || ch == '\u00B4') ch = '\'';
            if (ch == '\'') quoted = !quoted;
            if (Character.isWhitespace(ch) && !quoted) {
                if (cur.length() > 0) { toks.add(new Tok(cur.toString(), start)); cur.setLength(0); }
            } else {
                if (cur.length() == 0) start = col;
                cur.append(ch);
            }
            col++;
        }
        if (cur.length() > 0) toks.add(new Tok(cur.toString(), start));
        return toks;
    }

    static String expandTabs(String s) {
        if (s.indexOf('\t') < 0) return s;
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c == '\t') { do b.append(' '); while (b.length() % 8 != 0); }
            else b.append(c);
        }
        return b.toString();
    }

    static Line parse(String row, int number) {
        Line line = new Line(number, row.stripTrailing());
        String trimmed = row.strip();
        if (trimmed.startsWith(".")) { line.remark = true; return line; }

        List<Tok> toks = new ArrayList<>(tokens(row));
        boolean colOne = !Character.isWhitespace(row.charAt(0));
        // optional leading line number (labels never start with a digit)
        if (toks.size() > 1 && toks.get(0).text.chars().allMatch(Character::isDigit)) {
            Tok num = toks.remove(0);
            colOne = toks.get(0).col - (num.col + num.text.length()) <= 1 || !Isa.isOperation(toks.get(0).text);
        }
        boolean firstOp = Isa.isOperation(toks.get(0).text);
        boolean secondOp = toks.size() > 1 && Isa.isOperation(toks.get(1).text);
        boolean hasLabel = colOne ? (!firstOp || secondOp) : (!firstOp && secondOp);
        if (hasLabel) {
            String l = toks.remove(0).text;
            line.label = l.endsWith(":") ? l.substring(0, l.length() - 1) : l;
        }
        if (toks.isEmpty()) return line;

        Tok opTok = toks.remove(0);
        String word = opTok.text;
        if (word.charAt(0) == '+' || word.charAt(0) == '&') { line.prefix = word.substring(0, 1); word = word.substring(1); }
        line.op = word.toUpperCase(Locale.ROOT);

        boolean fixedComment = !toks.isEmpty() && opTok.col <= OP_FIELD_END && toks.get(0).col >= COMMENT_COL;
        boolean mayTakeOperand;
        if (Isa.takesNoOperand(line.op)) {
            // a stray token inside the operand field is kept so that it can be reported as a bad operand
            mayTakeOperand = !toks.isEmpty() && toks.get(0).col < COMMENT_COL
                && (toks.size() == 1 || toks.get(1).text.startsWith(".")
                    || (toks.get(0).col <= OP_FIELD_END && toks.get(1).col >= COMMENT_COL));
        } else {
            mayTakeOperand = true;
        }
        if (!toks.isEmpty() && !toks.get(0).text.startsWith(".") && mayTakeOperand && !fixedComment) {
            StringBuilder operand = new StringBuilder(toks.remove(0).text);
            while (!toks.isEmpty() && (operand.toString().endsWith(",") || toks.get(0).text.startsWith(","))) {
                operand.append(toks.remove(0).text);
            }
            line.operand = operand.toString();
        }
        StringBuilder rest = new StringBuilder();
        for (Tok t : toks) { if (rest.length() > 0) rest.append(' '); rest.append(t.text); }
        line.comment = rest.toString();
        return line;
    }
}
