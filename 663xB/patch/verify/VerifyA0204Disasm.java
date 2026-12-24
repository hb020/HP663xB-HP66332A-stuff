// Verify the A.02.04 patch in a Ghidra program made from 663xB-A.02.04.BIN:
//  * every code word of the cave decodes (Ghidra SLEIGH, independent of binutils)
//  * per routine, along every path: PUSH/POP pairing, SUBI n,SP argument pops,
//    empty stack model at RETSU and at tail branches, no delay slots,
//    callee-saved registers (R4-R7, AR3-AR7) and DP written only after a save
//  * every hook word / CALL retarget points at the right routine
// Script argument: path to patch/build/symbols.json. Prints a listing ("G ...").
//@category Firmware
import ghidra.app.script.GhidraScript;
import ghidra.app.util.PseudoDisassembler;
import ghidra.program.model.address.Address;
import ghidra.program.model.lang.Register;
import ghidra.program.model.listing.Instruction;
import ghidra.program.model.symbol.FlowType;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class VerifyA0204Disasm extends GhidraScript {
    private PseudoDisassembler dis;
    private final Map<String, Long> sym = new TreeMap<>();
    private final Set<Long> entries = new HashSet<>();
    private int failures = 0;

    private static final String[] ROUTINES = {
        "sv_volt_set", "sv_volt_q", "sv_vtrig_set", "sv_vtrig_q", "sv_trigger",
        "sv_meas_dc", "sv_meas_max", "sv_meas_min", "sv_meas_high", "sv_meas_low",
        "sv_imeas_dc", "sv_imeas_max", "sv_imeas_min", "sv_imeas_high", "sv_imeas_low", "sv_meas_common",
        "sv_mtr_dc", "sv_mtr_max", "sv_mtr_min", "sv_mtr_high", "sv_mtr_low", "sv_mtr_common",
        "sv_fp_get", "sv_fp_set", "sv_apply", "sv_pval", "sv_vset_signed", "sv_minptr",
        "sv_save_record", "sv_recall_idle", "sv_fp_program", "vl_reset", "vl_recall", "vl_clear",
        "vl_bounds", "vl_get_lo", "vl_get_hi", "vl_kind", "vl_enter_volt", "vl_set_lo", "vl_set_hi",
        "vl_adjust", "vl_knob", "vl_arrow", "vl_annunciators",
        "sv_pref", "sv_auto", "sv_pol_set", "sv_pol_apply", "sv_pol_q", "sv_pol_mget", "sv_set_mode"};
    private static final Set<String> CALLEE_SAVED = Set.of(
        "R4", "R5", "R6", "R7", "AR3", "AR4", "AR5", "AR6", "AR7", "DP");

    private Address word(long w) {
        return currentProgram.getAddressFactory().getDefaultAddressSpace().getAddress(w, true);
    }

    private void fail(String msg) {
        failures++;
        println("FAIL " + msg);
    }

    private Instruction decode(long a) throws Exception {
        return dis.disassemble(word(a));
    }

    private static String reg(String s) {
        s = s.trim().toUpperCase();
        return s.matches("R\\d+E") ? s.substring(0, s.length() - 1) : s;
    }

    private record State(long pc, List<String> stack) { }

    private void checkRoutine(String name) throws Exception {
        long entry = sym.get(name);
        Deque<State> work = new ArrayDeque<>();
        Map<Long, List<String>> seen = new HashMap<>();
        work.push(new State(entry, List.of()));
        int paths = 0;
        while (!work.isEmpty()) {
            State st = work.pop();
            long pc = st.pc();
            List<String> stack = new ArrayList<>(st.stack());
            if (pc != entry && entries.contains(pc)) {          // fell/branched into another routine
                if (!stack.isEmpty()) fail(name + ": branch to routine " + Long.toHexString(pc) + " with stack " + stack);
                paths++;
                continue;
            }
            if (seen.containsKey(pc)) {
                if (!seen.get(pc).equals(stack)) fail(name + ": inconsistent stack at " + Long.toHexString(pc));
                continue;
            }
            seen.put(pc, List.copyOf(stack));
            if (pc < sym.get("sv_start") || pc >= sym.get("vtab")) {
                fail(name + ": flow leaves the code range at " + Long.toHexString(pc));
                continue;
            }
            Instruction i = decode(pc);
            String m = i.getMnemonicString().toUpperCase();
            String ops = i.toString().substring(i.getMnemonicString().length()).trim();
            if (i.getDelaySlotDepth() != 0) fail(name + ": delay slot at " + Long.toHexString(pc));
            if (m.startsWith("PUSH")) {
                stack.add(reg(ops));
            } else if (m.startsWith("POP")) {
                String r = reg(ops);
                if (stack.isEmpty() || !stack.get(stack.size() - 1).equals(r)) {
                    fail(name + ": " + i + " at " + Long.toHexString(pc) + " does not match stack " + stack);
                } else {
                    stack.remove(stack.size() - 1);
                }
            } else if (m.equals("SUBI") && ops.toUpperCase().endsWith(",SP")) {
                int n = Integer.decode(ops.substring(1, ops.indexOf(',')));
                if (n > stack.size()) fail(name + ": SUBI below frame at " + Long.toHexString(pc));
                else stack.subList(stack.size() - n, stack.size()).clear();
            } else if (!m.startsWith("CALL") && !m.startsWith("RETS")) {
                for (Object o : i.getResultObjects()) {
                    if (o instanceof Register r && CALLEE_SAVED.contains(reg(r.getName()))
                            && !stack.contains(reg(r.getName()))) {
                        fail(name + ": writes " + r + " without saving it at " + Long.toHexString(pc) + ": " + i);
                    }
                }
                if (Arrays.stream(i.getResultObjects()).anyMatch(o -> o instanceof Register r
                        && (r.getName().equals("SP") || r.getName().equals("DP")))) {
                    fail(name + ": direct write of SP/DP at " + Long.toHexString(pc) + ": " + i);
                }
            }
            FlowType ft = i.getFlowType();
            if (m.startsWith("RETS")) {
                if (!stack.isEmpty()) fail(name + ": RETSU with stack " + stack + " at " + Long.toHexString(pc));
                paths++;
                continue;
            }
            if (ft.isJump()) {
                Address[] flows = i.getFlows();
                if (flows.length == 0 || ft.isComputed()) {                 // BU Rn: tail branch
                    if (!stack.isEmpty()) fail(name + ": computed tail branch with stack " + stack);
                    paths++;
                } else {
                    long t = flows[0].getAddressableWordOffset();
                    boolean local = t >= sym.get("sv_start") && t < sym.get("vtab");
                    if (!local || (entries.contains(t) && t != entry)) {     // tail branch
                        if (!stack.isEmpty()) fail(name + ": tail branch to " + Long.toHexString(t) + " with stack " + stack);
                        paths++;
                    } else {
                        work.push(new State(t, stack));
                    }
                }
                if (!ft.isConditional()) continue;
            }
            if (ft.hasFallthrough() || ft.isCall()) work.push(new State(pc + 1, stack));
        }
        println(String.format("ROUTINE %-15s %04x  %2d instructions, %d exit paths: stack balanced, callee-saved OK",
            name, entry, seen.size(), paths));
    }

    @Override public void run() throws Exception {
        dis = new PseudoDisassembler(currentProgram);
        String json = Files.readString(Path.of(getScriptArgs()[0]));
        Matcher mm = Pattern.compile("\"(\\w+)\":\\s*(\\d+)").matcher(json.substring(json.indexOf("\"symbols\"")));
        while (mm.find()) sym.put(mm.group(1), Long.parseLong(mm.group(2)));
        for (String r : ROUTINES) entries.add(sym.get(r));

        long start = sym.get("sv_start"), vtab = sym.get("vtab"), end = sym.get("sv_end");
        Map<Long, String> labels = new HashMap<>();
        sym.forEach((k, v) -> labels.merge(v, k, (a, b) -> a.startsWith("sv_") ? a : b));
        for (long a = start; a < vtab; a++) {
            Instruction i = decode(a);
            int raw = currentProgram.getMemory().getInt(word(a));
            if (labels.containsKey(a)) println("G " + labels.get(a) + ":");
            if (i == null) fail("no instruction at " + Long.toHexString(a));
            println(String.format("G %06x  %08x  %s", a, raw, i == null ? "???" : i.toString()));
        }
        for (long a = vtab; a < end; a++) {
            println(String.format("G %06x  %08x  .word (%s)", a, currentProgram.getMemory().getInt(word(a)),
                a < sym.get("vl_menu") ? "vtab" : "menu"));
        }
        for (String r : ROUTINES) checkRoutine(r);

        Object[][] dataHooks = {
            {0x339EL, "vl_menu"},
            {0x1DA1L, "sv_volt_set"}, {0x1DA4L, "sv_volt_q"}, {0x1D83L, "sv_vtrig_set"}, {0x1D86L, "sv_vtrig_q"},
            {0x20DFL, "sv_meas_dc"}, {0x20A3L, "sv_meas_max"}, {0x2094L, "sv_meas_min"},
            {0x20C1L, "sv_meas_high"}, {0x20B2L, "sv_meas_low"},
            {0x2144L, "sv_imeas_dc"}, {0x2108L, "sv_imeas_max"}, {0x20F9L, "sv_imeas_min"},
            {0x2126L, "sv_imeas_high"}, {0x2117L, "sv_imeas_low"},
            {0xC00BL, "sv_fp_get"}, {0xC00CL, "sv_fp_set"},
            {0xBD25L, "sv_mtr_dc"}, {0xBD2FL, "sv_mtr_max"}, {0xBD39L, "sv_mtr_min"},
            {0xBD43L, "sv_mtr_high"}, {0xBD4DL, "sv_mtr_low"},
            {0xBD26L, "sv_mtr_dc"}, {0xBD2AL, "sv_mtr_max"}, {0xBD34L, "sv_mtr_min"},
            {0xBD3EL, "sv_mtr_high"}, {0xBD48L, "sv_mtr_low"},
            {0x1F88L, "sv_pol_set"}, {0x1F8BL, "sv_pol_q"}, {0x1F84L, "pol_qdesc"},
            {0xB99BL, "pol_sstr"}, {0xB99CL, "pol_vals"},
            {0xBF42L, "sv_pol_mget"}, {0xBF43L, "sv_pol_apply"}};
        for (Object[] h : dataHooks) {
            long a = (Long) h[0];
            long v = currentProgram.getMemory().getInt(word(a)) & 0xFFFFFFFFL;
            boolean ok = v == sym.get((String) h[1]);
            if (!ok) fail("hook word " + Long.toHexString(a));
            println(String.format("HOOK %04x = %08x -> %-13s %s", a, v, h[1], ok ? "OK" : "WRONG"));
        }
        for (long a : new long[]{0x731D, 0x7372, 0x77FA}) {
            Instruction i = decode(a);
            Address[] f = i.getFlows();
            boolean ok = i.getFlowType().isCall() && f.length == 1 && f[0].getAddressableWordOffset() == sym.get("sv_trigger");
            if (!ok) fail("trigger call site " + Long.toHexString(a));
            println(String.format("HOOK %04x : %s %s", a, i, ok ? "-> sv_trigger OK" : "WRONG"));
        }
        StringBuilder ver = new StringBuilder(), comp = new StringBuilder();
        if (currentProgram.getMemory().getInt(word(0xc205)) != 0x8832f7) fail("reserved panel RAM");
        for (var entry : new TreeMap<>(Map.of(0x0818, "vl_reset", 0x487c, "vl_arrow", 0x4884, "vl_arrow",
            0x6097, "vl_knob", 0x60a4, "vl_knob", 0x4b0a, "vl_annunciators",
            0x0a85, "sv_pol_apply", 0x0a8a, "sv_pol_apply")).entrySet()) {
            int addr = entry.getKey(), opcode = addr == 0x4b0a ? 0x60000000 : 0x62000000;
            if (currentProgram.getMemory().getInt(word(addr)) != (opcode | sym.get(entry.getValue())))
                fail("wrong panel splice at " + Integer.toHexString(addr));
            println(String.format("HOOK %04x : %s -> %s", addr, decode(addr), entry.getValue()));
        }
        if (currentProgram.getMemory().getInt(word(0x6209)) != (0x60000000 | sym.get("sv_save_record")) ||
            currentProgram.getMemory().getInt(word(0x61C6)) != (0x62000000 | sym.get("sv_recall_idle")))
            fail("saved-state hooks");
        for (int k = 0; k < 7; k++) {
            ver.append((char) currentProgram.getMemory().getInt(word(0xBE97 + k)));
            comp.append((char) currentProgram.getMemory().getInt(word(0xBEA8 + k)));
        }
        println("VERSION .cinit revision \"" + ver + "\", COMP ROM? \"" + comp + "\"");
        if (!ver.toString().equals("A.02.04") || !comp.toString().equals("A02 A04")) fail("version strings");
        println(failures == 0 ? "RESULT PASS" : "RESULT FAIL (" + failures + ")");
        if (failures != 0) throw new IllegalStateException(failures + " verification failures");
    }
}
