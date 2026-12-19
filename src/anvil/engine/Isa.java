package anvil.engine;

import java.util.*;

/** The machine: opcode table, registers and the directive vocabulary. */
public final class Isa {
    private Isa() {}

    /** Mnemonic information.  fmt is the base format: 1, 2, 3 (also +4 / &6) or 5. */
    public record Op(String name, int code, int fmt) {}

    private static final Map<String, Op> TABLE = new LinkedHashMap<>();
    public static final Set<String> DIRECTIVES = Set.of("START", "END", "LTORG", "RESW", "RESB", "WORD", "BYTE");
    public static final Set<String> UNSUPPORTED = Set.of("BASE", "NOBASE", "EQU", "ORG", "USE", "CSECT");
    public static final Map<String, Integer> REGISTERS = new HashMap<>();
    public static final List<String> FORMAT5_REGISTERS = List.of("A", "X", "L", "B", "S", "T");

    private static void add(int fmt, String spec) {
        String[] w = spec.trim().split("\\s+");
        for (int k = 0; k < w.length; k += 2) TABLE.put(w[k], new Op(w[k], Integer.parseInt(w[k + 1], 16), fmt));
    }

    static {
        add(1, "FIX C4 FLOAT C0 NORM C8");
        add(2, "ADDR 90 CLEAR B4 COMPR A0 DIVR 9C MULR 98 RMO AC SHIFTL A4 SHIFTR A8 SUBR 94 SVC B0 TIXR B8");
        add(3, "ADD 18 ADDF 58 AND 40 COMP 28 COMPF 88 DIV 24 DIVF 64 J 3C JEQ 30 JGT 34 JLT 38 JSUB 48 "
             + "LDA 00 LDB 68 LDCH 50 LDF 70 LDL 08 LDS 6C LDT 74 LDX 04 LPS D0 MUL 20 MULF 60 OR 44 RD D8 "
             + "RSUB 4C SSK EC STA 0C STB 78 STCH 54 STF 80 STI D4 STL 14 STS 7C STSW E8 STT 84 STX 10 "
             + "SUB 1C SUBF 5C TD E0 TIX 2C WD DC");
        add(5, "ADDK F8 SUBK F9");
        String[] names = {"A", "X", "L", "B", "S", "T", "F"};
        for (int k = 0; k < names.length; k++) REGISTERS.put(names[k], k);
        REGISTERS.put("PC", 8);
        REGISTERS.put("SW", 9);
    }

    public static Op lookup(String mnemonic) { return TABLE.get(mnemonic); }
    public static Collection<Op> all() { return Collections.unmodifiableCollection(TABLE.values()); }

    public static boolean isOperation(String word) {
        String w = stripPrefix(word).toUpperCase(Locale.ROOT);
        return TABLE.containsKey(w) || DIRECTIVES.contains(w) || UNSUPPORTED.contains(w);
    }

    /** Operations that never take an operand. */
    public static boolean takesNoOperand(String name) {
        Op op = TABLE.get(name);
        return name.equals("LTORG") || name.equals("RSUB") || (op != null && op.fmt() == 1);
    }

    public static String stripPrefix(String w) {
        int k = 0;
        while (k < w.length() && (w.charAt(k) == '+' || w.charAt(k) == '&')) k++;
        return w.substring(k);
    }
}
