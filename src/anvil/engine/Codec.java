package anvil.engine;

/** Encoding of formats 3, 4, 6 and WORD, with the range checks of R4 and R8. */
public final class Codec {
    private Codec() {}

    /** Raised when an address does not fit its field. */
    public static final class OutOfRange extends Exception {
        private static final long serialVersionUID = 1L;
        public final String category;
        OutOfRange(String category, String text) { super(text); this.category = category; }
    }

    /** Dummy zeros are produced with target == null. */
    public static byte[] encode(Ref r, Integer target) throws OutOfRange {
        switch (r.kind()) {
            case WORD -> {
                int v = target == null ? 0 : target;
                if (v > 0xFFFFFF) throw new OutOfRange(Shape.Cat.OPERAND, "address " + hex(v) + " does not fit in a WORD");
                return new byte[]{(byte) (v >> 16), (byte) (v >> 8), (byte) v};
            }
            case F6 -> {
                int v = target == null ? 0 : target;
                if (v > 0xFFFF) throw new OutOfRange(Shape.Cat.FORMAT6, "format 6 address " + hex(v) + " is above FFFF");
                return new byte[]{(byte) r.opcode(), (byte) (v >> 8), (byte) v};
            }
            case F4 -> {
                int v = target == null ? 0 : target;
                if (v > 0xFFFFF) throw new OutOfRange(Shape.Cat.OPERAND, "format 4 address " + hex(v) + " does not fit in 20 bits");
                return f4(r, v);
            }
            default -> {
                int disp = 0;
                if (target != null) {
                    disp = target - (r.addr() + 3);
                    if (disp < -2048 || disp > 2047)
                        throw new OutOfRange(Shape.Cat.RANGE, "format 3 displacement " + disp + " is outside -2048..2047");
                }
                return f3(r, disp, true);
            }
        }
    }

    /** An item whose operand is a plain number (no symbol, so no PC-relative bit). */
    public static byte[] numeric(Ref r, long value) {
        return switch (r.kind()) {
            case F6 -> new byte[]{(byte) r.opcode(), (byte) (value >> 8), (byte) value};
            case F4 -> f4(r, (int) (value & 0xFFFFF));
            default -> f3(r, (int) (value & 0xFFF), false);
        };
    }

    private static int first(Ref r) { return r.opcode() | r.n() << 1 | r.i(); }

    private static byte[] f3(Ref r, int disp, boolean pcRelative) {
        int flags = r.x() << 3 | (pcRelative ? 0b010 : 0);          // x b p e
        return new byte[]{(byte) first(r), (byte) (flags << 4 | (disp >> 8 & 0xF)), (byte) disp};
    }

    private static byte[] f4(Ref r, int address) {
        int flags = r.x() << 3 | 1;                                   // x b p e, e = 1
        return new byte[]{(byte) first(r), (byte) (flags << 4 | (address >> 16 & 0xF)), (byte) (address >> 8), (byte) address};
    }

    public static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte v : b) s.append(Character.toUpperCase(Character.forDigit(v >> 4 & 0xF, 16))).append(Character.toUpperCase(Character.forDigit(v & 0xF, 16)));
        return s.toString();
    }

    public static String hex(int v) { return Integer.toHexString(v).toUpperCase(); }
    public static String hex6(int v) { return String.format("%06X", v); }
}
