package anvil.engine;

import java.util.List;

/** The complete machine state after one line of the rearranged source (R7). */
public final class Step {
    public record RefView(int addr, int line, String kind) {}
    public record SymView(String name, int addr, boolean defined, List<RefView> refs) {}
    public record LitView(String text, int length, int addr, boolean placed, String hex, List<RefView> refs) {}
    /** kind: code | dummy | data | pool | fix. */
    public record Item(int addr, String hex, String kind, int fmt, int mask, String target, int line) {}
    /** type: start | define | forward | fix | pool | reserve | flush | error | end | note. */
    public record Event(String type, String text) {}

    public int index;
    public int no, orig;
    public Integer loc;               // LOCCTR before the line (null for comment lines)
    public int next;                  // LOCCTR after the line
    public String text, label = "", word = "", operand = "", comment = "";
    public String kind;               // remark | start | code | data | reserve | ltorg | end | error
    public int size;                  // bytes the line occupies
    public int fmt;                   // instruction format when relevant
    public List<Item> items;
    public List<Event> events;
    public List<SymView> syms;
    public List<LitView> lits;
    public int doneCount;             // finished T records so far
    public String open;               // the open T record, or null
    public String header, endRecord;
}
