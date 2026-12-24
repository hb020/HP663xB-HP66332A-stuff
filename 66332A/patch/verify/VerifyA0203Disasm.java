// Verify the A.02.03 patch in a Ghidra program made from 66332A-A.02.03.BIN:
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

public class VerifyA0203Disasm extends GhidraScript {
    private PseudoDisassembler dis;
    private final Map<String, Long> sym = new TreeMap<>();
    private final Set<Long> entries = new HashSet<>();
    private int failures = 0;

    private static final String[] ROUTINES = {
        "sv_volt_set", "sv_volt_q", "sv_vtrig_set", "sv_vtrig_q", "sv_trigger",
        "sv_meas_dc", "sv_meas_max", "sv_meas_min", "sv_meas_high", "sv_meas_low", "sv_meas_common",
        "sv_mtr_dc", "sv_mtr_max", "sv_mtr_min", "sv_mtr_high", "sv_mtr_low", "sv_mtr_common",
        "sv_fp_get", "sv_fp_set", "sv_apply", "sv_pval", "sv_vset_signed", "sv_minptr",
        "sv_save_record", "sv_recall_idle", "sv_acq_open", "sv_relay_applied", "sv_fp_program",
        "vl_reset", "vl_recall", "vl_clear", "vl_bounds", "vl_get_lo", "vl_get_hi", "vl_kind",
        "vl_enter_volt", "vl_set_lo", "vl_set_hi", "vl_adjust", "vl_knob", "vl_arrow", "vl_annunciators",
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
            Instruction i = null;
            try { i = decode(a); } catch (Exception e) { }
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
            {0x3400L, "vl_menu"},
            {0x1DADL, "sv_volt_set"}, {0x1DB0L, "sv_volt_q"}, {0x1D8FL, "sv_vtrig_set"}, {0x1D92L, "sv_vtrig_q"},
            {0xBF97L, "sv_fp_get"}, {0xBF98L, "sv_fp_set"},
            {0xBC9AL, "sv_mtr_dc"}, {0xBCA4L, "sv_mtr_max"}, {0xBCAEL, "sv_mtr_min"},
            {0xBCB8L, "sv_mtr_high"}, {0xBCC2L, "sv_mtr_low"},
            {0xBC9BL, "sv_mtr_dc"}, {0xBC9FL, "sv_mtr_max"}, {0xBCA9L, "sv_mtr_min"},
            {0xBCB3L, "sv_mtr_high"}, {0xBCBDL, "sv_mtr_low"},
            {0x1F94L, "sv_pol_set"}, {0x1F97L, "sv_pol_q"}, {0x1F90L, "pol_qdesc"},
            {0xB959L, "pol_sstr"}, {0xB95AL, "pol_vals"},
            {0xBECEL, "sv_pol_mget"}, {0xBECFL, "sv_pol_apply"}};
        for (Object[] h : dataHooks) {
            long a = (Long) h[0];
            long v = currentProgram.getMemory().getInt(word(a)) & 0xFFFFFFFFL;
            boolean ok = v == sym.get((String) h[1]);
            if (!ok) fail("hook word " + Long.toHexString(a));
            println(String.format("HOOK %04x = %08x -> %-13s %s", a, v, h[1], ok ? "OK" : "WRONG"));
        }
        for (long a : new long[]{0x72AE, 0x7306, 0x77C2}) {
            Instruction i = decode(a);
            Address[] f = i.getFlows();
            boolean ok = i.getFlowType().isCall() && f.length == 1 && f[0].getAddressableWordOffset() == sym.get("sv_trigger");
            if (!ok) fail("trigger call site " + Long.toHexString(a));
            println(String.format("HOOK %04x : %s %s", a, i, ok ? "-> sv_trigger OK" : "WRONG"));
        }
        Map<Integer, String> splices = Map.ofEntries(Map.entry(0x5398, "sv_meas_dc"),
            Map.entry(0x0813, "vl_reset"), Map.entry(0x4b5c, "vl_annunciators"),
            Map.entry(0x48ce, "vl_arrow"), Map.entry(0x48d6, "vl_arrow"),
            Map.entry(0x602d, "vl_knob"), Map.entry(0x603a, "vl_knob"),
            Map.entry(0x543C, "sv_meas_max"), Map.entry(0x5465, "sv_meas_min"),
            Map.entry(0x53EA, "sv_meas_high"), Map.entry(0x5413, "sv_meas_low"),
            Map.entry(0x52A0, "sv_meas_dc"), Map.entry(0x5344, "sv_meas_max"),
            Map.entry(0x536D, "sv_meas_min"), Map.entry(0x52F2, "sv_meas_high"),
            Map.entry(0x531B, "sv_meas_low"),
            Map.entry(0x619C, "sv_save_record"), Map.entry(0x6159, "sv_recall_idle"),
            Map.entry(0x5613, "sv_acq_open"), Map.entry(0x5D5E, "sv_relay_applied"),
            Map.entry(0x0A7E, "sv_pol_apply"), Map.entry(0x0A83, "sv_pol_apply"));
        for (var entry : new TreeMap<>(splices).entrySet()) {
            int a = entry.getKey();
            int opcode = Set.of(0x6159, 0x5613, 0x5D5E, 0x0813, 0x48ce, 0x48d6, 0x602d, 0x603a, 0x0A7E, 0x0A83)
                .contains(a) ? 0x62000000 : 0x60000000;
            if (currentProgram.getMemory().getInt(word(a)) != (opcode | sym.get(entry.getValue())))
                fail("wrong splice at " + Integer.toHexString(a));
            println(String.format("HOOK %04x : %s -> %s", a, decode(a), entry.getValue()));
        }
        if (currentProgram.getMemory().getInt(word(0xBE97)) != 0) fail("reclaimed DC statistic cell");
        if (currentProgram.getMemory().getInt(word(0xc191)) != 0x8832f7) fail("reserved panel RAM");
        StringBuilder ver = new StringBuilder(), comp = new StringBuilder();
        for (int k = 0; k < 7; k++) {
            ver.append((char) currentProgram.getMemory().getInt(word(0xBE2B + k)));
            comp.append((char) currentProgram.getMemory().getInt(word(0xC546 + k)));
        }
        println("VERSION .cinit revision \"" + ver + "\", COMP ROM? \"" + comp + "\"");
        if (!ver.toString().equals("A.02.03") || !comp.toString().equals("A02 A03")) fail("version strings");
        println(failures == 0 ? "RESULT PASS" : "RESULT FAIL (" + failures + ")");
        if (failures != 0) throw new IllegalStateException(failures + " verification failures");
    }
}
