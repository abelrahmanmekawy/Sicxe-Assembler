package anvil.engine;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Everything that can be known about ONE statement without looking at any other:
 * its size, its format and flag bits, what its operand points at, and any local error.
 * The rearranger and the assembler both use it, so they always agree about sizes.
 */
public final class Shape {
    public enum Kind { INSTR, DIRECTIVE, UNKNOWN }
    public enum Target { NONE, NUMBER, SYMBOL, LITERAL }

    public static final Pattern SYMBOL = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]*$");
    static final Pattern DECIMAL = Pattern.compile("^[+-]?\\d+$");

    public Kind kind = Kind.UNKNOWN;
    public int size;
    public int fmt;                 // 1..6 for instructions
    public int opcode;
    public int n, i, x;
    public Target target = Target.NONE;
    public String name = "";        // symbol or normalised literal text
    public long value;              // numeric operand or reserve count
    public byte[] data = new byte[0];
    public String error;            // null when the statement is locally fine
    public String category = "";    // short class of the error, see Problem

    /** Error categories required by R8. */
    public static final class Cat {
        public static final String DUPLICATE = "duplicate label";
        public static final String UNKNOWN = "unknown instruction";
        public static final String OPERAND = "bad operand";
        public static final String UNDEFINED = "undefined symbol";
        public static final String RANGE = "displacement out of range";
        public static final String FORMAT5 = "format 5 error";
        public static final String FORMAT6 = "format 6 error";
        public static final String PREFIX = "wrong prefix";
        public static final String HEX = "odd hex digits";
        public static final String LABEL = "bad label";
        public static final String STRUCTURE = "program structure";
        public static final String MEMORY = "memory";
    }

    private void fail(String cat, String text) { this.category = cat; this.error = text; }

    // ------------------------------------------------------------------ constants

    /** Result of reading C'..' or X'..'. */
    public record Const(byte[] data, int size, String error, String category) {}

    public static Const constant(String text) {
        if (text.length() < 3 || text.charAt(1) != '\'' || text.charAt(text.length() - 1) != '\''
                || "CcXx".indexOf(text.charAt(0)) < 0)
            return new Const(new byte[0], 0, "expected C'...' or X'...' but found " + text, Cat.OPERAND);
        char kind = Character.toUpperCase(text.charAt(0));
        String body = text.substring(2, text.length() - 1);
        if (body.isEmpty()) return new Const(new byte[0], 0, "empty constant " + text, Cat.OPERAND);
        if (kind == 'C') {
            for (char c : body.toCharArray())
                if (c > 255) return new Const(new byte[0], body.length(), "character outside Latin-1 in " + text, Cat.OPERAND);
            return new Const(body.getBytes(StandardCharsets.ISO_8859_1), body.length(), null, null);
        }
        int size = (body.length() + 1) / 2;
        for (char c : body.toCharArray())
            if (Character.digit(c, 16) < 0) return new Const(new byte[0], size, "invalid hex digit in " + text, Cat.OPERAND);
        if (body.length() % 2 != 0)
            return new Const(new byte[0], size, "odd number of hex digits in " + text, Cat.HEX);
        byte[] out = new byte[size];
        for (int k = 0; k < size; k++) out[k] = (byte) Integer.parseInt(body.substring(2 * k, 2 * k + 2), 16);
        return new Const(out, size, null, null);
    }

    // ------------------------------------------------------------------ analysis

    public static Shape of(Line line) {
        Shape s = new Shape();
        String op = line.op;
        if (Isa.DIRECTIVES.contains(op)) s.directive(line);
        else if (Isa.lookup(op) != null) s.instruction(line);
        else {
            boolean unsupported = Isa.UNSUPPORTED.contains(op);
            s.kind = Kind.UNKNOWN;
            s.size = unsupported ? 0 : (line.prefix.equals("+") ? 4 : 3);
            s.fail(Cat.UNKNOWN, (unsupported ? "directive not supported: " : "unknown instruction ") + "'" + line.word() + "'");
        }
        if (s.error == null && !line.label.isEmpty() && !SYMBOL.matcher(line.label).matches())
            s.fail(Cat.LABEL, "invalid label '" + line.label + "'");
        return s;
    }

    private void directive(Line line) {
        kind = Kind.DIRECTIVE;
        String operand = line.operand;
        switch (line.op) {
            case "WORD" -> {
                size = 3;
                if (DECIMAL.matcher(operand).matches()) {
                    target = Target.NUMBER;
                    try { value = Long.parseLong(operand.startsWith("+") ? operand.substring(1) : operand); }
                    catch (NumberFormatException e) { value = Long.MAX_VALUE; }
                    if (value < -0x800000L || value > 0xFFFFFFL) fail(Cat.OPERAND, "WORD value " + operand + " does not fit in 3 bytes");
                    else {
                        int v = (int) (value & 0xFFFFFF);
                        data = new byte[]{(byte) (v >> 16), (byte) (v >> 8), (byte) v};
                    }
                } else if (SYMBOL.matcher(operand).matches()) {
                    target = Target.SYMBOL;
                    name = operand;
                } else fail(Cat.OPERAND, "WORD needs a decimal constant or a label, found '" + operand + "'");
            }
            case "BYTE" -> {
                Const c = constant(operand);
                size = c.size();
                if (c.error() != null) fail(c.category(), c.error());
                else data = c.data();
            }
            case "RESW", "RESB" -> {
                if (!operand.isEmpty() && operand.chars().allMatch(Character::isDigit) && operand.length() < 10) {
                    value = Long.parseLong(operand);
                    long bytes = value * (line.op.equals("RESW") ? 3 : 1);
                    if (bytes > 0x7FFFFFL) { fail(Cat.MEMORY, line.op + " " + operand + " is larger than the memory of the machine"); size = 0; }
                    else size = (int) bytes;
                } else fail(Cat.OPERAND, line.op + " needs a decimal count, found '" + operand + "'");
            }
            case "LTORG" -> { if (!operand.isEmpty()) fail(Cat.OPERAND, "LTORG takes no operand (found '" + operand + "')"); }
            default -> { /* START and END are handled by the assembler */ }
        }
        if (!line.prefix.isEmpty() && error == null) fail(Cat.PREFIX, "prefix '" + line.prefix + "' is not allowed on " + line.op);
    }

    private void instruction(Line line) {
        Isa.Op op = Isa.lookup(line.op);
        kind = Kind.INSTR;
        opcode = op.code();
        fmt = op.fmt();
        if (op.fmt() != 3) {
            size = switch (op.fmt()) { case 1 -> 1; case 2 -> 2; default -> 3; };
            if (!line.prefix.isEmpty()) fail(Cat.PREFIX, "prefix '" + line.prefix + "' is not allowed on format " + op.fmt() + " instruction " + line.op);
            else if (op.fmt() == 1) {
                if (!line.operand.isEmpty()) fail(Cat.OPERAND, line.op + " takes no operand (found '" + line.operand + "')");
                else data = new byte[]{(byte) opcode};
            } else if (op.fmt() == 2) format2(line);
            else format5(line);
            return;
        }
        fmt = switch (line.prefix) { case "+" -> 4; case "&" -> 6; default -> 3; };
        size = fmt == 4 ? 4 : 3;
        memoryOperand(line);
    }

    private void format2(Line line) {
        String[] parts = line.operand.isEmpty() ? new String[0] : line.operand.split(",", -1);
        String name = line.op;
        int wanted = (name.equals("CLEAR") || name.equals("TIXR") || name.equals("SVC")) ? 1 : 2;
        if (parts.length != wanted) { fail(Cat.OPERAND, name + " needs " + wanted + " operand(s)"); return; }
        int[] nib = new int[2];
        for (int k = 0; k < parts.length; k++) {
            String p = parts[k].strip().toUpperCase(Locale.ROOT);
            boolean number = !p.isEmpty() && p.chars().allMatch(Character::isDigit) && p.length() < 4;
            if (name.equals("SVC")) {
                if (!number || Integer.parseInt(p) > 15) { fail(Cat.OPERAND, "SVC number must be 0..15, found '" + p + "'"); return; }
                nib[k] = Integer.parseInt(p);
            } else if ((name.equals("SHIFTL") || name.equals("SHIFTR")) && k == 1) {
                if (!number || Integer.parseInt(p) < 1 || Integer.parseInt(p) > 16) { fail(Cat.OPERAND, name + " count must be 1..16, found '" + p + "'"); return; }
                nib[k] = Integer.parseInt(p) - 1;
            } else {
                Integer r = Isa.REGISTERS.get(p);
                if (r == null) { fail(Cat.OPERAND, "'" + p + "' is not a register (" + name + ")"); return; }
                nib[k] = r;
            }
        }
        data = new byte[]{(byte) opcode, (byte) (nib[0] << 4 | nib[1])};
    }

    private void format5(Line line) {
        String[] parts = line.operand.split(",", -1);
        if (parts.length != 2) { fail(Cat.OPERAND, line.op + " needs register,constant"); return; }
        String reg = parts[0].strip().toUpperCase(Locale.ROOT), k = parts[1].strip();
        if (!Isa.FORMAT5_REGISTERS.contains(reg)) {
            fail(Cat.FORMAT5, "register '" + parts[0].strip() + "' is not allowed in format 5 (use A, X, L, B, S or T)");
        } else if (!DECIMAL.matcher(k).matches() || k.length() > 9 || Long.parseLong(k.replace("+", "")) < 0 || Long.parseLong(k.replace("+", "")) > 255) {
            fail(Cat.FORMAT5, "constant '" + k + "' must be a decimal number from 0 to 255");
        } else {
            data = new byte[]{(byte) opcode, (byte) (Isa.REGISTERS.get(reg) << 4), (byte) Integer.parseInt(k.replace("+", ""))};
        }
    }

    private void memoryOperand(Line line) {
        String text = line.operand;
        if (line.op.equals("RSUB")) {
            if (fmt == 6) { n = 0; i = 0; } else { n = 1; i = 1; }
            if (!text.isEmpty()) fail(Cat.OPERAND, line.word() + " takes no operand (found '" + text + "')");
            return;
        }
        if (text.isEmpty()) { fail(Cat.OPERAND, line.op + " needs an operand"); return; }

        String upper = text.toUpperCase(Locale.ROOT);
        if (upper.endsWith(",X")) { x = 1; text = text.substring(0, text.length() - 2).stripTrailing(); }
        if (text.isEmpty()) { fail(Cat.OPERAND, "missing operand before ,X"); return; }
        char mode = (text.charAt(0) == '#' || text.charAt(0) == '@') ? text.charAt(0) : 0;
        if (mode != 0) text = text.substring(1);

        if (fmt == 6) {
            if (x == 1) { fail(Cat.FORMAT6, "indexed addressing (,X) is not possible in format 6"); return; }
            if (mode != 0) { fail(Cat.FORMAT6, "'" + mode + "' (" + (mode == '#' ? "immediate" : "indirect") + ") is not possible in format 6"); return; }
            n = 0; i = 0;
        } else {
            n = mode == '#' ? 0 : 1;
            i = mode == '@' ? 0 : 1;
            if (x == 1 && mode != 0) { fail(Cat.OPERAND, "',X' cannot be combined with '" + mode + "'"); return; }
        }

        if (text.startsWith("=")) {
            Const c = constant(text.substring(1));
            if (c.error() != null) { fail(c.category(), c.error()); return; }
            if (mode == '#') { fail(Cat.OPERAND, "a literal cannot be used with '#'"); return; }
            String body = text.substring(1);
            char kind2 = Character.toUpperCase(body.charAt(0));
            String digits = body.substring(1);
            if (kind2 == 'X') digits = digits.toUpperCase(Locale.ROOT);
            target = Target.LITERAL;
            name = "=" + kind2 + digits;
            data = c.data();
        } else if (DECIMAL.matcher(text).matches()) {
            target = Target.NUMBER;
            try { value = Long.parseLong(text.startsWith("+") ? text.substring(1) : text); }
            catch (NumberFormatException e) { value = Long.MAX_VALUE; }
            long lo = fmt == 3 ? -2048 : fmt == 4 ? -0x80000 : 0;
            long hi = fmt == 3 ? 4095 : fmt == 4 ? 0xFFFFF : 0xFFFF;
            if (value < lo || value > hi) {
                if (fmt == 6) fail(Cat.FORMAT6, "format 6 address " + text + " is outside 0000..FFFF");
                else if (fmt == 3) fail(Cat.RANGE, "constant " + text + " is outside " + lo + ".." + hi + " (use +" + line.op + " for a larger value)");
                else fail(Cat.OPERAND, "constant " + text + " is outside " + lo + ".." + hi);
            }
        } else if (SYMBOL.matcher(text).matches()) {
            target = Target.SYMBOL;
            name = text;
        } else {
            fail(Cat.OPERAND, "'" + line.operand + "' is not a label, literal or number (expressions are not supported)");
        }
    }
}
