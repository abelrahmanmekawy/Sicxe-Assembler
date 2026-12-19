package anvil.engine;

import java.util.*;

/**
 * R1.  Labeled variable definitions move to just under START, one at a time in source order,
 * but only while no format 3 instruction that was in range in the original layout would be pushed
 * out of the -2048..2047 window.  Every instruction is re-checked on every trial, because moving one
 * variable can carry a previously moved one out of reach.
 */
public final class Rearranger {
    private Rearranger() {}

    public static final int LOW = -2048, HIGH = 2047;

    /** What happened to one variable. */
    public record Verdict(String label, int origNo, String text, boolean moved, String reason,
                          int blockerOrig, int newNo) {}

    public record Outcome(List<Line> lines, List<Verdict> verdicts) {}

    // -------------------------------------------------------------- layout simulation

    /** Displacement of every format 3 instruction (keyed by original line) that points at a known target. */
    static Map<Integer, Integer> displacements(List<Line> order, int start) {
        int loc = start;
        Map<String, Integer> symbols = new HashMap<>();
        Map<String, Integer> pooled = new HashMap<>();
        LinkedHashMap<String, Integer> pending = new LinkedHashMap<>();
        record Use(Line line, Shape shape, int pc) {}
        List<Use> uses = new ArrayList<>();
        for (Line l : order) {
            if (l.remark) continue;
            Shape s = Shape.of(l);
            if (!l.label.isEmpty() && !l.op.equals("START")) symbols.putIfAbsent(l.label, loc);
            if (s.kind == Shape.Kind.INSTR && s.fmt == 3 && s.error == null
                    && (s.target == Shape.Target.SYMBOL || s.target == Shape.Target.LITERAL))
                uses.add(new Use(l, s, loc + 3));
            if (s.kind == Shape.Kind.INSTR && s.error == null && s.target == Shape.Target.LITERAL
                    && !pooled.containsKey(s.name))
                pending.putIfAbsent(s.name, s.data.length);
            if (!l.op.equals("START")) loc += s.size;
            if (l.op.equals("LTORG") || l.op.equals("END")) {
                for (Map.Entry<String, Integer> e : pending.entrySet()) { pooled.put(e.getKey(), loc); loc += e.getValue(); }
                pending.clear();
            }
        }
        Map<Integer, Integer> out = new LinkedHashMap<>();
        for (Use u : uses) {
            Map<String, Integer> table = u.shape.target == Shape.Target.SYMBOL ? symbols : pooled;
            Integer at = table.get(u.shape.name);
            if (at != null) out.put(u.line.origNo, at - u.pc);
        }
        return out;
    }

    static boolean isVariable(Line l) {
        if (l.remark || l.label.isEmpty()) return false;
        if (!Set.of("RESW", "RESB", "WORD", "BYTE").contains(l.op)) return false;
        return !(l.op.equals("WORD") && Shape.of(l).target == Shape.Target.SYMBOL);
    }

    static List<Line> arrange(List<Line> lines, Set<Integer> moved) {
        List<Line> top = new ArrayList<>(), rest = new ArrayList<>();
        for (Line l : lines) (moved.contains(l.origNo) ? top : rest).add(l);
        int at = 0;
        for (int k = 0; k < rest.size(); k++)
            if (!rest.get(k).remark && rest.get(k).op.equals("START")) { at = k + 1; break; }
        List<Line> out = new ArrayList<>(rest.subList(0, at));
        out.addAll(top);
        out.addAll(rest.subList(at, rest.size()));
        return out;
    }

    static int startAddress(List<Line> lines) {
        for (Line l : lines) {
            if (l.remark) continue;
            if (!l.op.equals("START")) return 0;
            try { return Integer.parseInt(l.operand.isEmpty() ? "0" : l.operand, 16); } catch (NumberFormatException e) { return 0; }
        }
        return 0;
    }

    public static Outcome run(List<Line> lines) {
        int start = startAddress(lines);
        Map<Integer, Integer> before = displacements(lines, start);
        Map<Integer, Line> byOrig = new HashMap<>();
        Map<String, Integer> labelCount = new HashMap<>();
        for (Line l : lines) {
            byOrig.put(l.origNo, l);
            if (!l.remark && !l.label.isEmpty() && !l.op.equals("START")) labelCount.merge(l.label, 1, Integer::sum);
        }

        Set<Integer> moved = new LinkedHashSet<>();
        List<Verdict> verdicts = new ArrayList<>();
        List<Object[]> draft = new ArrayList<>();     // {Line, moved, reason, blocker}
        for (Line l : lines) {
            if (l.remark || l.label.isEmpty() || !Set.of("RESW", "RESB", "WORD", "BYTE").contains(l.op)) continue;
            if (!isVariable(l)) { draft.add(new Object[]{l, false, "a WORD whose operand is a label is never moved", 0}); continue; }
            if (labelCount.getOrDefault(l.label, 0) > 1) { draft.add(new Object[]{l, false, "the label is defined more than once", 0}); continue; }
            Set<Integer> trialSet = new LinkedHashSet<>(moved);
            trialSet.add(l.origNo);
            Map<Integer, Integer> after = displacements(arrange(lines, trialSet), start);
            int blocker = 0, blockerDisp = 0;
            for (Map.Entry<Integer, Integer> e : after.entrySet()) {
                Integer was = before.get(e.getKey());
                if (was != null && was >= LOW && was <= HIGH && (e.getValue() < LOW || e.getValue() > HIGH)) {
                    blocker = e.getKey(); blockerDisp = e.getValue(); break;
                }
            }
            if (blocker == 0) { moved.add(l.origNo); draft.add(new Object[]{l, true, "", 0}); }
            else {
                Line c = byOrig.get(blocker);
                draft.add(new Object[]{l, false, "'" + c.brief() + "' (source line " + blocker + ") would need displacement "
                    + blockerDisp + ", outside " + LOW + ".." + HIGH, blocker});
            }
        }

        List<Line> ordered = arrange(lines, moved);
        int no = 1;
        for (Line l : ordered) l.no = no++;
        for (Object[] d : draft) {
            Line l = (Line) d[0];
            verdicts.add(new Verdict(l.label, l.origNo, l.brief(), (Boolean) d[1], (String) d[2], (Integer) d[3], l.no));
        }
        return new Outcome(ordered, verdicts);
    }

    public static String text(List<Line> ordered) {
        StringBuilder b = new StringBuilder();
        for (Line l : ordered) b.append(l.render()).append('\n');
        return b.toString();
    }
}
