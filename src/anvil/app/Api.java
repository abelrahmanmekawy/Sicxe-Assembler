package anvil.app;

import anvil.engine.*;

import java.util.*;

import static anvil.app.Json.obj;

/** Turns an {@link Assembly} into the JSON the workbench reads. */
final class Api {
    private Api() {}

    static String assemble(String source, String fileName, String student, String sep, boolean rearrange) {
        Assembly a = Assembly.of(source, sep, rearrange);
        OnePass p = a.pass;
        String stem = fileName.contains(".") ? fileName.substring(0, fileName.lastIndexOf('.')) : fileName;

        List<Object> problems = new ArrayList<>();
        for (OnePass.Problem e : p.problems())
            problems.add(obj("line", e.line(), "orig", e.orig(), "category", e.category(), "text", e.text()));

        List<Object> verdicts = new ArrayList<>();
        int moved = 0;
        for (Rearranger.Verdict v : a.verdicts) {
            if (v.moved()) moved++;
            verdicts.add(obj("label", v.label(), "orig", v.origNo(), "now", v.newNo(), "text", v.text(),
                "moved", v.moved(), "reason", v.reason(), "blocker", v.blockerOrig()));
        }

        List<Object> ordered = new ArrayList<>();
        for (Line l : a.ordered) ordered.add(obj("no", l.no, "orig", l.origNo, "text", l.render(), "remark", l.remark));

        List<Object> steps = new ArrayList<>();
        List<Step.SymView> prevSyms = null;
        List<Step.LitView> prevLits = null;
        for (Step s : p.steps()) {
            Map<String, Object> o = obj("i", s.index, "no", s.no, "orig", s.orig, "loc", s.loc, "next", s.next,
                "text", s.text, "label", s.label, "word", s.word, "operand", s.operand, "comment", s.comment,
                "kind", s.kind, "size", s.size, "fmt", s.fmt);
            List<Object> items = new ArrayList<>();
            for (Step.Item it : s.items)
                items.add(obj("addr", it.addr(), "hex", it.hex(), "kind", it.kind(), "fmt", it.fmt(), "mask", it.mask(), "target", it.target(), "line", it.line()));
            o.put("items", items);
            List<Object> events = new ArrayList<>();
            for (Step.Event e : s.events) events.add(obj("t", e.type(), "text", e.text()));
            o.put("events", events);
            if (!s.syms.equals(prevSyms)) { o.put("syms", symJson(s.syms)); prevSyms = s.syms; }
            if (!s.lits.equals(prevLits)) { o.put("lits", litJson(s.lits)); prevLits = s.lits; }
            o.put("done", s.doneCount);
            o.put("open", s.open);
            o.put("h", s.header);
            o.put("e", s.endRecord);
            steps.add(o);
        }

        List<Object> records = new ArrayList<>();
        for (Tape.Rec r : p.tape().done())
            records.add(obj("start", r.start, "bytes", r.size(), "mask", r.mask, "fix", r.correction, "digits", r.digits(),
                "items", new ArrayList<>(r.items), "text", r.text(a.sep)));

        Map<String, String> files = Main.outputs(a, stem, student);
        List<Object> fileList = new ArrayList<>();
        String[] kinds = {"obj", "trace", "rearranged"};
        int k = 0;
        for (Map.Entry<String, String> e : files.entrySet()) fileList.add(obj("kind", kinds[k++], "name", e.getKey(), "text", e.getValue()));

        Map<String, Object> out = obj(
            "ok", true,
            "program", obj("name", p.programName(), "start", p.startAddress(), "length", p.length(), "entry", p.entry(),
                "errors", p.problems().size(), "steps", p.steps().size(), "records", p.tape().done().size(), "sep", a.sep),
            "problems", problems,
            "rearrange", obj("moved", moved, "total", a.verdicts.size(), "verdicts", verdicts, "ordered", ordered, "enabled", rearrange),
            "steps", steps,
            "records", records,
            "symbols", symJson(p.symbols()),
            "literals", litJson(p.literals()),
            "files", fileList);
        return Json.write(out);
    }

    private static List<Object> refs(List<Step.RefView> refs) {
        List<Object> out = new ArrayList<>();
        for (Step.RefView r : refs) out.add(obj("addr", r.addr(), "line", r.line(), "kind", r.kind()));
        return out;
    }

    private static List<Object> symJson(List<Step.SymView> list) {
        List<Object> out = new ArrayList<>();
        for (Step.SymView s : list) out.add(obj("name", s.name(), "addr", s.defined() ? s.addr() : null, "def", s.defined(), "refs", refs(s.refs())));
        return out;
    }

    private static List<Object> litJson(List<Step.LitView> list) {
        List<Object> out = new ArrayList<>();
        for (Step.LitView l : list)
            out.add(obj("text", l.text(), "len", l.length(), "addr", l.placed() ? l.addr() : null, "placed", l.placed(), "hex", l.hex(), "refs", refs(l.refs())));
        return out;
    }
}
