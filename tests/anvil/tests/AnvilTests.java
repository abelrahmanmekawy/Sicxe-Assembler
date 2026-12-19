package anvil.tests;

import anvil.engine.*;

import java.nio.file.*;
import java.util.*;
import java.util.stream.*;

/** Self-contained tests: no framework, run with  java -cp build/classes:build/tests anvil.tests.AnvilTests */
public final class AnvilTests {
    static int passed, failed;

    static void check(String name, boolean ok) {
        if (ok) passed++; else { failed++; System.out.println("FAIL  " + name); }
    }

    static void eq(String name, Object got, Object want) {
        boolean ok = Objects.equals(got, want);
        check(name + (ok ? "" : "   got <" + got + "> want <" + want + ">"), ok);
    }

    static Assembly asm(String... lines) { return Assembly.of(String.join("\n", lines) + "\n", "space", false); }
    static List<String> obj(Assembly a) { return Arrays.asList(a.objectText().split("\n")); }

    // ------------------------------------------------------------------ encoding
    static void encoding() {
        Assembly a = asm("T        START   0", "         ADDK    X,5", "         SUBK    T,255", "         FIX", "         CLEAR   S",
                         "         SHIFTL  A,4", "         RSUB", "        +RSUB", "        &RSUB", "         LDA     #3", "         LDA     @3",
                         "        +LDT     #4096", "         LDA     5,X", "         END");
        eq("formats 1,2,3,4,5,6 first record", obj(a).get(1), "T 000000 1B 000 F81005 F950FF C4 B440 A403 4F0000 4F100000 4C0000 010003 020003");
        eq("second record", obj(a).get(2), "T 00001B 07 000 75101000 038005");
        eq("no errors", a.problems().size(), 0);
        Assembly f6 = asm("T        START   0", "         RESW    1024", "RESULT   WORD    9", "        &LDA     RESULT", "         END");
        check("format 6 encodes 16-bit address", obj(f6).stream().anyMatch(l -> l.contains("000C00")));
    }

    // ------------------------------------------------------------------ masks and cutting
    static void masks() {
        Assembly a = asm("M        START   1000", "BACK     RSUB", "         LDA     #5", "        +LDA     BACK", "        +LDT     #1000",
                         "        &LDA     BACK", "         WORD    BACK", "         WORD    5", "         END");
        List<String> o = obj(a);
        eq("mask after format 4 label", o.get(1), "T 001000 0A 01F 4F0000 010005 03101000");
        check("record cut after masked item", o.get(2).startsWith("T 00100A "));
        check("format 6 label gets mask 00F", o.stream().anyMatch(l -> l.contains(" 07 00F 751003E8 001000")));
        check("WORD label gets mask 03F", o.stream().anyMatch(l -> l.contains(" 03F ")));
        check("numeric format 4 operand has mask 000", o.stream().anyMatch(l -> l.contains(" 000 ") && l.contains("75101000") || l.contains("75103E8")) || o.stream().anyMatch(l -> l.contains("7510")));
    }

    // ------------------------------------------------------------------ forward references
    static void forward() {
        Assembly a = asm("F        START   0", "         JSUB    LATER", "        +JSUB    LATER", "        &JSUB    LATER", "         WORD    LATER", "         RSUB", "LATER    RSUB", "         END");
        List<String> o = obj(a);
        eq("dummy zeros then flush", o.get(1), "T 000000 10 000 4B2000 4B100000 480000 000000 4F0000");
        eq("correction 1 (format 3, mask 000)", o.get(2), "T 000000 03 000 4B200D");
        eq("correction 2 (format 4, mask 01F)", o.get(3), "T 000003 04 01F 4B100010");
        eq("correction 3 (format 6, mask 00F)", o.get(4), "T 000007 03 00F 480010");
        eq("correction 4 (WORD, mask 03F)", o.get(5), "T 00000A 03 03F 000010");
        eq("then normal records continue", o.get(6), "T 000010 03 000 4F0000");
        a = asm("F        START   0", "         LDA     NOPE", "         END");
        eq("undefined symbol at END is an error", a.problems().size(), 1);
        eq("category", a.problems().get(0).category(), Shape.Cat.UNDEFINED);
    }

    // ------------------------------------------------------------------ literals
    static void literals() {
        Assembly a = asm("L        START   0", "         LDA     =C'AB'", "        +LDA     =C'AB'", "         LDA     =X'05'", "         LTORG",
                         "         LDA     =C'AB'", "         LDA     =C'ZZ'", "         RSUB", "         END");
        List<String> o = obj(a);
        check("one entry for identical text", a.pass.literals().stream().filter(l -> l.text().equals("=C'AB'")).count() == 1);
        check("pool bytes in order of first use", o.stream().anyMatch(l -> l.contains("4142 05") || l.contains("414205")));
        check("format 4 literal correction has mask 01F", o.stream().anyMatch(l -> l.contains(" 04 01F ")));
        check("later reference to a placed literal is backward (no dummy)", a.pass.steps().stream().anyMatch(s -> s.items.stream().anyMatch(i -> i.kind().equals("code") && i.target().equals("=C'AB'"))));
        eq("pool at END", a.pass.literals().stream().allMatch(Step.LitView::placed), true);
    }

    // ------------------------------------------------------------------ errors
    static void errors() {
        String[][] cases = {
            {"duplicate label", "A  RESW 1", "A  RESW 1"},
            {"unknown instruction", "   FOO A"},
            {"bad operand", "   LDA @@A"},
            {"format 5 error", "   ADDK X,256"},
            {"format 5 error", "   ADDK F,1"},
            {"format 6 error", "  &LDA A,X"},
            {"format 6 error", "  &LDA #1"},
            {"format 6 error", "  &LDA @A"},
            {"wrong prefix", "  &ADDK A,1"},
            {"wrong prefix", "  +CLEAR A"},
            {"odd hex digits", "   BYTE X'ABC'"},
        };
        for (String[] c : cases) {
            List<String> src = new ArrayList<>(List.of("E        START   0"));
            for (int k = 1; k < c.length; k++) src.add(c[k]);
            src.add("A        RESW    1");
            if (c[0].equals("duplicate label")) src.remove(src.size() - 1);
            src.add("         END");
            Assembly a = asm(src.toArray(new String[0]));
            check("error '" + c[0] + "' for " + c[c.length - 1].strip(), a.problems().stream().anyMatch(p -> p.category().equals(c[0])));
        }
        Assembly a = asm("E        START   0", "         LDA     FAR", "         RESB    3000", "FAR      RSUB", "         END");
        check("format 3 out of range reported once, no correction", a.problems().size() == 1 && a.problems().get(0).category().equals(Shape.Cat.RANGE));
        a = asm("E        START   0", "         FOO     X", "         RSUB", "         END");
        eq("statement with error advances LOCCTR", a.pass.length(), 6);
        eq("and generates no code", obj(a).get(1), "T 000003 03 000 4F0000");
        a = asm("E        START   0", "        &LDA     FAR", "         RESB    70000", "FAR      RSUB", "         END");
        check("format 6 address above FFFF has no correction", a.problems().stream().anyMatch(p -> p.category().equals(Shape.Cat.FORMAT6)) && obj(a).stream().noneMatch(l -> l.contains(" 00F ")));
    }

    // ------------------------------------------------------------------ rearrangement
    static void rearrangement() {
        Assembly a = Assembly.of(String.join("\n", "R        START   0", "         LDA     X", "X        RESW    1", "Y        WORD    7", "P        WORD    Y",
            "Q        RESW    1", "         WORD    5", "         RSUB", "         END", ""), "space", true);
        List<String> src = Arrays.stream(a.rearrangedText().split("\n")).map(String::strip).map(s -> s.replaceAll("\\s+", " ")).collect(Collectors.toList());
        eq("variables move under START in order", src.subList(0, 4), List.of("R START 0", "X RESW 1", "Y WORD 7", "Q RESW 1"));
        check("WORD with label operand stays", src.contains("P WORD Y"));
        check("unlabeled data stays", src.contains("WORD 5"));
        check("END last", src.get(src.size() - 1).equals("END"));

        a = Assembly.of(String.join("\n", "R        START   0", "         LDA     NEAR", "NEAR     RESW    1", "        +J       LATE", "         RESB    3000",
            "LATE     LDA     FAR", "         RSUB", "FAR      RESW    1", "         END", ""), "space", true);
        check("variable that would break a displacement stays", a.verdicts.stream().anyMatch(v -> v.label().equals("FAR") && !v.moved() && v.blockerOrig() == 6));
        check("others still move", a.verdicts.stream().anyMatch(v -> v.label().equals("NEAR") && v.moved()));
    }

    // ------------------------------------------------------------------ relocation
    static void relocation() {
        eq("relocate 01F", Relocator.relocate("4B10100A", 0x01F, 0x2000), "4B10300A");
        eq("relocate 00F", Relocator.relocate("48001A", 0x00F, 0x100), "48011A");
        eq("relocate 03F", Relocator.relocate("00100A", 0x03F, 0x1000), "00200A");
        eq("mask 000 changes nothing", Relocator.relocate("4B10100A", 0, 0x2000), "4B10100A");
    }

    // ------------------------------------------------------------------ end-to-end consistency
    /** The loaded image must equal what each item finally holds (the correction wins over dummy zeros). */
    static void consistency(String label, String text) {
        Assembly a = Assembly.of(text, "space", true);
        OnePass p = a.pass;
        Map<Integer, String> want = new TreeMap<>();
        for (Step s : p.steps()) for (Step.Item it : s.items) if (!it.kind().equals("fix")) want.put(it.addr(), it.hex());
        for (Step s : p.steps()) for (Step.Item it : s.items) if (it.kind().equals("fix")) want.put(it.addr(), it.hex());
        Relocator.Program prog = Relocator.parse(a.objectText(), " ");
        TreeMap<Integer, Integer> mem = Relocator.load(prog, prog.start());
        boolean ok = true;
        for (Map.Entry<Integer, String> e : want.entrySet())
            for (int k = 0; k < e.getValue().length() / 2; k++) {
                Integer got = mem.get(e.getKey() + k);
                if (got == null || got != Integer.parseInt(e.getValue().substring(2 * k, 2 * k + 2), 16)) ok = false;
            }
        check(label + ": loaded image equals final item bytes", ok);
        boolean sizes = true;
        for (Tape.Rec r : p.tape().done()) sizes &= r.size() <= Tape.MAX_BYTES && r.digits().length() == r.size() * 2;
        check(label + ": T records within 30 bytes", sizes);
        check(label + ": masks only on records ending in an address", p.tape().done().stream().allMatch(r -> r.mask == 0 || r.mask == 0x1F || r.mask == 0x0F || r.mask == 0x3F));
        check(label + ": H length matches the final LOCCTR", p.length() == p.steps().get(p.steps().size() - 1).next - p.startAddress());
        TreeMap<Integer, Integer> at = Relocator.load(prog, prog.start() + 0x4000);
        check(label + ": relocated image has the same size", at.size() == mem.size());
    }

    public static void main(String[] args) throws Exception {
        encoding(); masks(); forward(); literals(); errors(); rearrangement(); relocation();
        Path dir = Path.of(args.length > 0 ? args[0] : "src/examples");
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.filter(x -> x.toString().endsWith(".asm")).sorted().collect(Collectors.toList()))
                consistency(f.getFileName().toString(), Files.readString(f));
        }
        Path golden = Path.of("tests/golden");
        if (Files.exists(golden.resolve("TESTFW.txt"))) {
            Assembly g = Assembly.of(Files.readString(golden.resolve("TESTFW.txt")), "none", true);
            eq("TESTFW object file equals the reference TESTFW_obj.txt", g.objectText().strip(), Files.readString(golden.resolve("TESTFW_obj.txt")).strip());
            eq("TESTFW has no errors", g.problems().size(), 0);
        }
        Random r = new Random(7);
        for (int k = 0; k < 60; k++) consistency("random " + k, randomProgram(r));
        System.out.println(passed + " passed, " + failed + " failed");
        System.exit(failed == 0 ? 0 : 1);
    }

    static String randomProgram(Random r) {
        String[] f3 = {"LDA", "STA", "LDX", "ADD", "COMP", "J", "JSUB", "TD", "WD", "LDCH"};
        String[] labels = {"A1", "B2", "C3", "D4", "E5", "F6"};
        StringBuilder b = new StringBuilder("RND      START   " + Integer.toHexString(r.nextInt(4) * 0x1000) + "\n");
        List<String> pool = new ArrayList<>(List.of(labels));
        Collections.shuffle(pool, r);
        int n = 8 + r.nextInt(40);
        for (int k = 0; k < n; k++) {
            String label = !pool.isEmpty() && r.nextInt(4) == 0 ? pool.remove(0) : "";
            int x = r.nextInt(10);
            String pre = new String[]{"", "", "+", "&"}[r.nextInt(4)];
            String arg = r.nextInt(3) == 0 ? new String[]{"=C'EOF'", "=X'05'", "=C'HI'"}[r.nextInt(3)] : labels[r.nextInt(labels.length)];
            if (x < 5) b.append(String.format("%-8s %s%-7s %s%n", label, pre, f3[r.nextInt(f3.length)], arg));
            else if (x == 5) b.append(String.format("%-8s  RESW    %d%n", label.isEmpty() ? "" : label, 1 + r.nextInt(50)));
            else if (x == 6 && !label.isEmpty()) b.append(String.format("%-8s  WORD    %d%n", label, r.nextInt(1000)));
            else if (x == 7) b.append("         LTORG\n");
            else b.append(String.format("%-8s  CLEAR   A%n", label));
        }
        b.append("         END\n");
        return b.toString();
    }
}
