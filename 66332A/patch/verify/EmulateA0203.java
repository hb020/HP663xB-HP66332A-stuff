// P-code emulation test of the A.02.03 patch (signed voltage -> Relay Option 760 polarity).
//
// Runs the patch routines and the original A.01.03 routines in Ghidra's emulator on a
// program imported from 66332A-A.02.03.BIN (BinaryLoader, TMS320C3x:LE:32:default):
//  * RAM 0x880000..0x8832FF is initialized from the image's .cinit records;
//  * the TI floating-point user ops (ti_*) are implemented exactly on the 40-bit format;
//  * stubs: the option probe FUN_3FF9 (present = 0/1), the RTOS critical-section entry
//    0x87FF2B (R0 = IE; IE = @0x1D2E), the event posts FUN_5BC6/FUN_5C4A and the
//    acquisition wait, statistic calculation, panel meter getters and state I/O.
//    Native scalar handlers and save/recall-copy routines run alongside the original
//    range check (FUN_5015), VOLT setter (FUN_6799), trigger (FUN_7795) and IRQ restore (FUN_8EC1);
//  * every call checks stack balance and the callee-saved registers, diffs all of RAM,
//    and records patch writes to VSET/VTRIG/OUTSTATE/VTRIG_PEND with the IE value.
// Prints PASS/FAIL per check and "RESULT PASS" when everything holds.
//@category Firmware
import ghidra.app.emulator.EmulatorHelper;
import ghidra.pcode.emulate.BreakCallBack;
import ghidra.pcode.memstate.MemoryFaultHandler;
import ghidra.pcode.memstate.MemoryState;
import ghidra.pcode.pcoderaw.PcodeOpRaw;
import ghidra.program.model.address.Address;
import ghidra.program.model.lang.Register;
import ghidra.program.model.pcode.Varnode;

import java.math.BigInteger;
import java.util.*;

public class EmulateA0203 extends PanelLimitChecks {
    // ---- addresses ------------------------------------------------------------------------
    static final long RAM_BASE = 0x880000, RAM_LAST = 0x8832FF;
    static final long VMAX = 0x8803FD, VSET = 0x881AD7, VTRIG = 0x881AD8, VTRIG2 = 0x881AD9,
        OUTSTATE = 0x881AE6, POL_APPLIED = 0x8819D6, TRIG_ARMED = 0x881C9F, PEND2 = 0x881CA0,
        PEND = 0x881CA1, IEMASK = 0x881D2E, FP_MINPTR = 0x881B28, VMIN0 = 0x881B20, MODELS = 0x8803AE;
    static final long STACK = 0x8C0000, PARAM = 0x8D0000, OUT = 0x8D0010, RET_MAGIC = 0xFFF0;
    static final long ACQ_POL = 0x88198C, BUFFER = 0x8817C9, ISR_BUFFER = 0x8807C7;
    static final long IE_RUN = 0x0007, IE_MASKED = 0x0001;
    static final long CONFIG = 0x880422, CONFIG_WORD = 0x3E, POL_TABLE = 0x880103, POL_MENU = 0x8819B4;
    static final long LIM_ACTIVE = 0x8832F8, LIM_FLASH = 0x8832FD;
    static final long NV_LOCK = 0x9B0F, NV_UNLOCK = 0x9B45, NV_WRITE = 0x2B10, NV_CHECKSUM = 0x2B77;
    static final long BIT23 = 1L << 23, OUT_BASE = 0x25;
    static final int NUM = 1, KW = 2;      // parameter types: anything but 2 is numeric
    static final long ERR_RANGE = 0xFFFFFFE1L;  // -31

    static final long P_PROBE = 0x3FF9, P_IRQ_ENTER = 0x87FF2B, P_IRQ_LEAVE = 0x8EC1,
        P_POST_OV = 0x5BC6, P_POST_SEQ = 0x5C4A;
    static final long O_VOLT = 0x667A, O_VOLT_Q = 0x668D, O_VTRIG = 0x66A1, O_VTRIG_Q = 0x66C2,
        O_FP_GET = 0x678F, O_FP_SET = 0x6799, O_TRIG = 0x7795;
    static final String[] MEAS = {"dc", "max", "min", "high", "low"};
    static final long[] O_MEAS = {0x5383, 0x5429, 0x5452, 0x53D7, 0x5400};
    static final long[] O_IMEAS = {0x528B, 0x5331, 0x535A, 0x52DF, 0x5308};   // current DC/MAX/MIN/HIGH/LOW
    static final long[] I_OBJ = {0x8804CF, 0x8804D1, 0x8804D7, 0x8804DD, 0x8804E3};  // current meter getter words
    static final long[] STATS = {0x5093, 0x5204, 0x521E, 0x50EE, 0x5179};
    // EEPROM, locks, event queue and unrelated recall setters; the native record copy and ABORt run.
    static final Set<Long> STATE_IO = Set.of(0x9B0FL, 0x9B45L, 0x2B10L, 0x2B77L, 0x996CL,
        0x2818L, 0x27C7L, 0x5CB2L, 0x67E3L, 0x67BFL, 0x6817L, 0x627FL, 0x5B4DL, 0x6CF2L);
    static final long[] O_MTR = {0x316D, 0x31A9, 0x31B8, 0x318B, 0x319A};
    static final int[] MIRROR = {0, 2, 1, 4, 3};
    static final String[] SAVED = {"R4", "R5", "R6E", "R7E", "AR3", "AR4", "AR5", "AR6", "AR7", "DP"};

    private final Map<String, Long> sym = new HashMap<>();
    private byte[] ramImage;
    private EmulatorHelper emu;
    private int present;
    private long autoMask;                  // 1 << AUTO_BIT, read from relay_mode.inc
    private final List<String> log = new ArrayList<>();
    private final List<String> caveWrites = new ArrayList<>();
    private final Set<String> faults = new TreeSet<>();
    private final Map<Long, Long> stubValue = new HashMap<>();
    private long stubStatus;
    private int retFixes, passes, failures;

    // ---- TMS320C3x floating point ---------------------------------------------------------
    static double ext2d(long x) {
        int e = (byte) (x >>> 32);
        if (e == -128) return 0.0;
        long m = x & 0xFFFFFFFFL;
        double f = (m & 0x7FFFFFFFL) / 2147483648.0;
        return Math.scalb((m & 0x80000000L) != 0 ? -2.0 + f : 1.0 + f, e);
    }

    static long d2ext(double v, int fb) {
        if (v == 0.0) return 0x80L << 32;
        boolean s = v < 0;
        double a = Math.abs(v), scale = Math.scalb(1.0, fb);
        int e = Math.getExponent(a);
        double m = Math.scalb(a, -e);
        long f;
        if (!s) {
            f = Math.round((m - 1.0) * scale);
            if (f >= (1L << fb)) { e++; f = 0; }
        } else if (m == 1.0) {
            e--; f = 0;
        } else {
            f = Math.round((2.0 - m) * scale);
            if (f >= (1L << fb)) { e--; f = 0; }
        }
        if (e > 127 || e < -127) throw new ArithmeticException("TI float range: " + v);
        return ((long) (e & 0xFF) << 32) | (s ? 0x80000000L : 0) | (f << (31 - fb));
    }

    static long ldf32(long w) { return (((w >>> 24) & 0xFF) << 32) | ((w & 0xFFFFFFL) << 8); }
    static long stf32(long x) { return (((x >>> 32) & 0xFF) << 24) | ((x >>> 8) & 0xFFFFFFL); }
    static long f(double v) { return stf32(d2ext(v, 23)); }
    static double w2d(long w) { return ext2d(ldf32(w)); }

    private abstract static class Op extends BreakCallBack {
        abstract long apply(long[] in);
        @Override public boolean pcodeCallback(PcodeOpRaw op) {
            MemoryState ms = emulate.getMemoryState();
            long[] in = new long[op.getNumInputs() - 1];
            for (int i = 1; i < op.getNumInputs(); i++) in[i - 1] = ms.getBigInteger(op.getInput(i), false).longValue();
            Varnode out = op.getOutput();
            long r = apply(in);
            if (out != null) {
                BigInteger mask = BigInteger.ONE.shiftLeft(8 * out.getSize()).subtract(BigInteger.ONE);
                ms.setValue(out, BigInteger.valueOf(r).and(mask));
            }
            return true;
        }
    }

    private void op(String name, java.util.function.ToLongFunction<long[]> fn) {
        emu.registerCallOtherCallback(name, new Op() { long apply(long[] in) { return fn.applyAsLong(in); } });
    }

    private void registerFloatOps() {
        op("ti_ldf32", in -> ldf32(in[0] & 0xFFFFFFFFL));
        op("ti_stf32", in -> stf32(in[0]));
        op("ti_short_float", in -> {
            long h = in[0] & 0xFFFF;
            int e = (int) (h << 48 >> 60);
            if (e == -8) return 0x80L << 32;
            return ((long) (e & 0xFF) << 32) | ((h >> 11 & 1) << 31) | ((h & 0x7FF) << 20);
        });
        op("ti_addf", in -> d2ext(ext2d(in[0]) + ext2d(in[1]), 31));
        op("ti_subf", in -> d2ext(ext2d(in[0]) - ext2d(in[1]), 31));
        op("ti_mpyf", in -> d2ext(ext2d(in[0]) * ext2d(in[1]), 31));
        op("ti_negf", in -> d2ext(-ext2d(in[0]), 31));
        op("ti_absf", in -> d2ext(Math.abs(ext2d(in[0])), 31));
        op("ti_fix", in -> (long) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, Math.floor(ext2d(in[0])))));
        op("ti_float", in -> d2ext((int) in[0], 31));
        op("ti_norm", in -> in[0]);
        op("ti_rnd", in -> d2ext(ext2d(in[0]), 23));
        op("ti_lde", in -> (in[1] & 0xFF00000000L) | (in[0] & 0xFFFFFFFFL));
        op("ti_ldm", in -> (in[0] & 0xFF00000000L) | (in[1] & 0xFFFFFFFFL));
        op("ti_is_negative", in -> (in[0] >>> 31) & 1);
        op("ti_is_zero", in -> ((in[0] >>> 32) & 0xFF) == 0x80 ? 1 : 0);
        emu.registerDefaultCallOtherCallback(new BreakCallBack() {
            @Override public boolean pcodeCallback(PcodeOpRaw op) {
                throw new IllegalStateException("unexpected user op " + op.getInput(0).getOffset()
                    + " at " + Long.toHexString(pc()));
            }
        });
    }

    // ---- memory / registers ---------------------------------------------------------------
    private Address word(long w) {
        return currentProgram.getAddressFactory().getDefaultAddressSpace().getAddress(w, true);
    }
    protected long rd(long w) {
        byte[] b = emu.readMemory(word(w), 4);
        return (b[0] & 0xFFL) | (b[1] & 0xFFL) << 8 | (b[2] & 0xFFL) << 16 | (b[3] & 0xFFL) << 24;
    }
    protected void wr(long w, long v) { emu.writeMemoryValue(word(w), 4, v & 0xFFFFFFFFL); }
    private long reg(String r) { return emu.readRegister(r).longValue(); }
    private void setReg(String r, long v) { emu.writeRegister(r, v); }
    private long pc() { return emu.getExecutionAddress().getAddressableWordOffset(); }
    private void setPc(long w) {
        emu.writeRegister(emu.getPCRegister(), w);
        if (pc() != w) throw new IllegalStateException("PC write semantics: wrote " + Long.toHexString(w) + " read " + Long.toHexString(pc()));
    }
    protected long sym(String s) { return sym.get(s); }

    private void loadRamImage() {
        try {
            var mem = currentProgram.getMemory();
            ramImage = new byte[(int) (RAM_LAST - RAM_BASE + 1) * 4];
            long s = mem.getInt(word(0x42)) & 0xFFFFFFFFL;
            int records = 0;
            while (true) {
                long n = mem.getInt(word(s)) & 0xFFFFFFFFL;
                if (n == 0) break;
                long dest = mem.getInt(word(s + 1)) & 0xFFFFFFFFL;
                for (long i = 0; i < n; i++) {
                    int v = mem.getInt(word(s + 2 + i));
                    int off = (int) (dest + i - RAM_BASE) * 4;
                    for (int k = 0; k < 4; k++) ramImage[off + k] = (byte) (v >>> (8 * k));
                }
                s += n + 2;
                records++;
            }
            if (records != 304) throw new IllegalStateException("cinit records: " + records);
        } catch (ghidra.program.model.mem.MemoryAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- fresh machine state --------------------------------------------------------------
    // option 0: Relay Option 760 absent, AUTO stored; 1: present, AUTO; 2: present, manual
    protected void reset(int option) { resetMode(option == 0 ? 0 : 1, option != 2); }

    private void resetMode(int optionPresent, boolean auto) {
        if (emu != null) emu.dispose();
        emu = new EmulatorHelper(currentProgram);
        emu.setMemoryFaultHandler(new MemoryFaultHandler() {
            @Override public boolean uninitializedRead(Address a, int size, byte[] buf, int off) {
                String what = a.toString();
                if (a.isRegisterAddress()) {
                    Register reg = currentProgram.getLanguage().getRegister(a, size);
                    if (reg == null) reg = currentProgram.getLanguage().getRegister(a, 1);
                    what += "=" + (reg == null ? "?" : reg.getName()) + "/" + size;
                }
                faults.add("uninitialized read " + what + " @pc=" + (emu == null ? "?" : emu.getExecutionAddress()));
                return true;
            }
            @Override public boolean unknownAddress(Address a, boolean write) {
                faults.add("unknown address " + a); return false;
            }
        });
        registerFloatOps();
        present = optionPresent;
        emu.writeMemory(word(RAM_BASE), ramImage);
        emu.writeMemory(word(STACK), new byte[0x400 * 4]);
        emu.writeMemory(word(PARAM), new byte[0x40 * 4]);
        for (Register reg : currentProgram.getLanguage().getRegisters()) {
            if (reg.isBaseRegister() && !reg.isProcessorContext() && !reg.isProgramCounter())
                emu.writeRegister(reg, BigInteger.ZERO);
        }
        wr(VMAX, 0x0423CCCDL);                   // 20.475 V (66332A)
        wr(VSET, f(1.0)); wr(VTRIG, f(1.0)); wr(VTRIG2, f(0.5));
        wr(OUTSTATE, OUT_BASE);
        wr(IEMASK, IE_MASKED);
        wr(POL_APPLIED, 0); wr(TRIG_ARMED, 0); wr(PEND, 0); wr(PEND2, 0);
        wr(CONFIG, auto ? rd(CONFIG) | autoMask : rd(CONFIG) & ~autoMask);
        setReg("DP", 0x88); setReg("SP", STACK); setReg("IE", IE_RUN); setReg("GIE", 1); setReg("ST", 0);
        setReg("R4", 0x44444444L); setReg("R5", 0x55555555L);
        emu.writeRegister("R6E", BigInteger.valueOf(ldf32(f(6.5))));
        emu.writeRegister("R7E", BigInteger.valueOf(ldf32(f(-7.25))));
        setReg("AR3", 0x8C0F00); setReg("AR4", 0xA4); setReg("AR5", 0xA5); setReg("AR6", 0xA6); setReg("AR7", 0xA7);
        stubValue.clear();
        stubStatus = 0;
    }

    private void retFromStub() {
        long sp = reg("SP");
        long ret = rd(sp);
        setReg("SP", sp - 1);
        setPc(ret);
    }

    private boolean stub(long p) {
        long sp = reg("SP");
        if (p == P_PROBE) { log.add("probe"); setReg("R0", present); }
        else if (p == P_IRQ_ENTER) { log.add("irq_enter"); setReg("R0", reg("IE")); setReg("IE", rd(IEMASK)); }
        else if (p == P_POST_OV) log.add("post_5BC6");
        else if (p == P_POST_SEQ) log.add("post_5C4A");
        else if (p == 0x68c1) log.add("display format");
        else if (p == 0x57f8) log.add("post inhibit during reset");
        else if (p == 0xb463) setReg("R0", (int) reg("R0") / (int) reg("R1"));
        else if (p == 0xb4ed) setReg("R0", (int) reg("R0") % (int) reg("R1"));
        else if (p == NV_LOCK || p == NV_UNLOCK || p == NV_WRITE || p == NV_CHECKSUM) {
            log.add(String.format("nv_%04x(%x,%x,%x)", p, rd(sp - 1), rd(sp - 2), rd(sp - 3)));
            setReg("R0", 0);
        }
        else if (STATE_IO.contains(p)) setReg("R0", 0);
        else if (p == 0x5724) {
            if (rd(sp - 2) != 0) log.add("acq_ch" + rd(sp - 2));   // voltage (channel 0) logs stay as before
            setReg("R0", stubStatus);
        }
        else if (p == 0x5238) {
            long stat = rd(sp - 2);
            int i = 0;
            while (i < STATS.length && STATS[i] != stat) i++;
            if (i == STATS.length || rd(sp - 1) != BUFFER)
                throw new IllegalStateException("unexpected statistic/descriptor: " + Long.toHexString(stat));
            log.add("stat_" + MEAS[i]);
            emu.writeRegister("R0E", BigInteger.valueOf(ldf32(stubValue.get(O_MEAS[i]))));
        }
        else {
            for (int i = 0; i < 5; i++) {
                if (p == O_MTR[i]) {
                    long out = rd(sp - 1);
                    log.add("mtr_" + MEAS[i] + "(" + Long.toHexString(out) + ")");
                    wr(out, stubValue.get(p));
                    emu.writeRegister("R0E", BigInteger.valueOf(ldf32(stubValue.get(p))));
                    retFromStub();
                    return true;
                }
            }
            return false;
        }
        retFromStub();
        return true;
    }

    private static final long[] WATCH = {VSET, VTRIG, OUTSTATE, PEND, FP_MINPTR};
    private static final Set<Long> CRITICAL = Set.of(VSET, VTRIG, OUTSTATE, PEND);

    static class Result {
        long r0; long r0e; Map<Long, Long> diff = new TreeMap<>(); List<String> log; String error;
        long out;
    }

    // call f(args[0], args[1], ...): arguments pushed right to left, caller pops
    private Result call(long func, long... args) throws Exception {
        Result res = new Result();
        log.clear();
        caveWrites.clear();
        Map<String, BigInteger> saved = new HashMap<>();
        for (String r : SAVED) saved.put(r, emu.readRegister(r));
        long ie0 = reg("IE");
        byte[] before = emu.readMemory(word(RAM_BASE), ramImage.length);
        long sp = reg("SP"), base = sp;
        for (int i = args.length - 1; i >= 0; i--) wr(++sp, args[i]);
        wr(++sp, RET_MAGIC);
        setReg("SP", sp);
        setPc(func);
        int steps = 0;
        while (pc() != RET_MAGIC) {
            if (++steps > 20000) { res.error = "step limit"; break; }
            long p = pc();
            if (stub(p)) continue;
            long iw = rd(p);
            boolean isCall = (iw >>> 24) == 0x62 || (iw >>> 26) == 0x1c || (iw >>> 26) == 0x1d;
            long sp0 = reg("SP");
            long[] w0 = new long[WATCH.length];
            for (int k = 0; k < WATCH.length; k++) w0[k] = rd(WATCH[k]);
            if (!emu.step(monitor)) { res.error = "emulation error at " + Long.toHexString(p) + ": " + emu.getLastError(); break; }
            if (isCall && reg("SP") == sp0 + 1) {
                long ra = rd(sp0 + 1);
                if (ra == (p + 1) * 4) { wr(sp0 + 1, p + 1); retFixes++; }
                else if (ra != p + 1) { res.error = "odd return address " + Long.toHexString(ra) + " at " + Long.toHexString(p); break; }
            }
            for (int k = 0; k < WATCH.length; k++) {
                long w1 = rd(WATCH[k]);
                if (w1 != w0[k] && p >= sym("sv_start") && p < sym("vtab")) {
                    caveWrites.add(String.format("%04x wrote %06x=%08x IE=%x", p, WATCH[k], w1, reg("IE")));
                    if (CRITICAL.contains(WATCH[k]) && reg("IE") != rd(IEMASK)) {
                        res.error = String.format("unmasked write of %06x at %04x (IE=%x)", WATCH[k], p, reg("IE"));
                    }
                }
            }
            if (p == P_IRQ_LEAVE) log.add("irq_leave");
            else if (p == O_FP_SET) log.add("FUN_6799");
            else if (p == O_TRIG) log.add("FUN_7795");
        }
        if (res.error == null && reg("SP") != base + args.length) {
            res.error = "stack imbalance: SP " + Long.toHexString(reg("SP")) + " expected " + Long.toHexString(base + args.length);
        }
        if (res.error == null) {
            for (String r : SAVED) {
                BigInteger v = emu.readRegister(r);
                if (!v.equals(saved.get(r))) res.error = "callee-saved " + r + " changed " + saved.get(r).toString(16) + " -> " + v.toString(16);
            }
        }
        if (res.error == null && reg("IE") != ie0) res.error = "IE not restored: " + Long.toHexString(reg("IE"));
        setReg("SP", base);
        byte[] after = emu.readMemory(word(RAM_BASE), ramImage.length);
        for (int o = 0; o < after.length; o += 4) {
            long a = 0, b = 0;
            for (int k = 0; k < 4; k++) { a |= (before[o + k] & 0xFFL) << (8 * k); b |= (after[o + k] & 0xFFL) << (8 * k); }
            if (a != b) res.diff.put(RAM_BASE + o / 4, b);
        }
        res.r0 = reg("R0") & 0xFFFFFFFFL;
        res.r0e = emu.readRegister("R0E").longValue();
        res.log = new ArrayList<>(log);
        res.out = rd(OUT);
        return res;
    }

    // ---- checks -----------------------------------------------------------------------------
    protected long invoke(long entry, long... args) throws Exception {
        Result r = call(entry, args);
        if (r.error != null) throw new IllegalStateException(Long.toHexString(entry) + ": " + dump(r));
        return r.r0;
    }
    protected void check(String name, boolean ok, String detail) {
        if (ok) { passes++; println("PASS " + name); }
        else { failures++; println("FAIL " + name + " :: " + detail); }
    }
    private static String fmt(long w) { return String.format("%08x(%s)", w, w2d(w)); }
    private static String dump(Result r) {
        StringBuilder sb = new StringBuilder("R0=" + Long.toHexString(r.r0) + " out=" + fmt(r.out) + " diff={");
        r.diff.forEach((k, v) -> sb.append(String.format("%06x=%08x ", k, v)));
        return sb.append("} log=").append(r.log).append(r.error == null ? "" : " ERROR " + r.error).toString();
    }
    private void param(int type, long value) { wr(PARAM, type); wr(PARAM + 1, value); }
    private void expect(String name, Result r, long r0, Map<Long, Long> diff, List<String> mustLog) {
        boolean ok = r.error == null && r.r0 == r0 && r.diff.equals(new TreeMap<>(diff))
            && (mustLog == null || r.log.containsAll(mustLog));
        check(name, ok, dump(r));
    }
    private static Map<Long, Long> m(long... kv) {
        Map<Long, Long> x = new TreeMap<>();
        for (int i = 0; i < kv.length; i += 2) x.put(kv[i], kv[i + 1] & 0xFFFFFFFFL);
        return x;
    }
    private static List<String> without(List<String> l, String drop) {
        List<String> x = new ArrayList<>(l); x.removeIf(drop::equals); return x;
    }

    interface Setup { void run() throws Exception; }

    // run the original and the wrapper (option absent) from identical states and compare all effects
    // in every configuration that must behave as stock: option absent (AUTO stored or not), manual mode
    private void same(String name, Setup setup, long orig, long wrapper, long... args) throws Exception {
        String[] tags = {"absent", "absent manual", "manual"};
        int[][] cfg = {{0, 1}, {0, 0}, {1, 0}};
        for (int c = 0; c < 3; c++) {
            resetMode(cfg[c][0], cfg[c][1] != 0); setup.run(); Result a = call(orig, args);
            resetMode(cfg[c][0], cfg[c][1] != 0); setup.run(); Result b = call(wrapper, args);
            boolean ok = a.error == null && b.error == null && a.r0 == b.r0 && a.out == b.out
                && a.diff.equals(b.diff) && without(a.log, "probe").equals(without(b.log, "probe"));
            if (orig == O_FP_GET && a.r0e != b.r0e) ok = false;
            check(tags[c] + " " + name, ok, "orig: " + dump(a) + "\n      patch: " + dump(b));
        }
    }

    private String romString(long a) {
        StringBuilder sb = new StringBuilder();
        for (long w; (w = rd(a)) != 0; a++) sb.append((char) w);
        return sb.toString();
    }

    @Override public void run() throws Exception {
        String json = java.nio.file.Files.readString(java.nio.file.Path.of(getScriptArgs()[0]));
        var mm = java.util.regex.Pattern.compile("\"(\\w+)\":\\s*(\\d+)").matcher(json.substring(json.indexOf("\"symbols\"")));
        while (mm.find()) sym.put(mm.group(1), Long.parseLong(mm.group(2)));
        var inc = java.nio.file.Path.of(getScriptArgs()[0]).toAbsolutePath().getParent()
            .resolve("../../../common/relay_mode.inc").normalize();
        var bm = java.util.regex.Pattern.compile("(?m)^\\s*\\.set\\s+AUTO_BIT\\s*,\\s*(\\d+)")
            .matcher(java.nio.file.Files.readString(inc));
        if (!bm.find()) throw new IllegalStateException("AUTO_BIT not found in " + inc);
        autoMask = 1L << Integer.parseInt(bm.group(1));
        println("INFO AUTO_BIT " + bm.group(1) + " (" + inc.getFileName() + ")");
        loadRamImage();
        long F5 = f(5), FM5 = f(-5), F3 = f(3), FM3 = f(-3), F0 = 0x80000000L, VMX = 0x0423CCCDL, VMXN = 0x04DC3333L;
        long[] meas = new long[5], mtr = new long[5];
        for (int i = 0; i < 5; i++) { meas[i] = f(4.0 + 0.25 * i); mtr[i] = f(2.0 + 0.125 * i); }

        // ---- 0. emulator self-test on original code --------------------------------------
        check("float codec", f(20.475) == VMX && f(-20.475) == VMXN && f(15.356) == 0x0375B22DL
            && f(-10.238) == 0x03DC3127L && w2d(F0) == 0.0 && w2d(f(-2)) == -2.0, "codec mismatch " + Long.toHexString(f(-20.475)));
        reset(0); wr(VSET, f(3.25));
        Result r = call(O_FP_GET, OUT);
        check("native FUN_678F returns VSET", r.error == null && r.out == f(3.25) && ext2d(r.r0e) == 3.25, dump(r));
        reset(0); r = call(O_FP_SET, F5);
        expect("native FUN_6799(5.0)", r, 0, m(VSET, F5, VTRIG, F5), List.of("post_5BC6", "post_5C4A"));
        reset(0); r = call(O_FP_SET, f(25));
        expect("native FUN_6799(25.0) out of range", r, ERR_RANGE, m(), null);
        reset(0); r = call(O_FP_SET, f(-0.001));
        expect("native FUN_6799(-0.001) out of range", r, ERR_RANGE, m(), null);
        reset(0); r = call(O_FP_SET, VMX);
        expect("native FUN_6799(Vmax) accepted", r, 0, m(VSET, VMX, VTRIG, VMX), null);

        // ---- 1. option absent: identical to A.01.03 -------------------------------------------
        long[][] scalars = {{NUM, F5}, {NUM, FM5}, {NUM, f(25)}, {NUM, F0}, {KW, 0}, {KW, 1}};
        for (long[] p : scalars) {
            String d = (p[0] == KW ? (p[1] == 0 ? "MIN" : "MAX") : String.valueOf(w2d(p[1])));
            same("VOLT " + d, () -> param((int) p[0], p[1]), O_VOLT, sym("sv_volt_set"), PARAM);
            same("VOLT:TRIG " + d, () -> param((int) p[0], p[1]), O_VTRIG, sym("sv_vtrig_set"), PARAM);
            same("VOLT? " + d, () -> { param((int) p[0], p[1]); wr(VSET, f(3)); wr(OUTSTATE, OUT_BASE | BIT23); },
                O_VOLT_Q, sym("sv_volt_q"), PARAM, OUT);
            same("VOLT:TRIG? " + d, () -> { param((int) p[0], p[1]); wr(VTRIG, f(2.5)); wr(PEND, 1); },
                O_VTRIG_Q, sym("sv_vtrig_q"), PARAM, OUT);
            if (p[0] == NUM) same("front-panel set " + d, () -> { }, O_FP_SET, sym("sv_fp_set"), p[1]);
        }
        same("front-panel get", () -> wr(VSET, f(7.5)), O_FP_GET, sym("sv_fp_get"), OUT);
        reset(0); wr(FP_MINPTR, 0xD51B); r = call(sym("sv_fp_get"), OUT);
        check("absent front-panel get restores min pointer", r.error == null && rd(FP_MINPTR) == VMIN0, dump(r));
        for (int armed = 0; armed <= 1; armed++) {
            final int a = armed;
            same("trigger armed=" + a, () -> { wr(TRIG_ARMED, a); wr(PEND, 1); wr(VTRIG, f(7.5)); },
                O_TRIG, sym("sv_trigger"));
        }
        for (int pol = 0; pol <= 2; pol += 2) {
            final int pa = pol;
            for (int i = 0; i < 5; i++) {
                final int k = i;
                for (int pres = 0; pres <= 1; pres++) {
                    reset(pres); wr(POL_APPLIED, pa); stubValue.put(O_MEAS[k], meas[k]); wr(OUT, 0x12345678);
                    Result b = call(O_MEAS[k], PARAM, OUT);
                    check("NORM (@0x19D6=" + pa + ", option " + pres + ") MEAS:VOLT " + MEAS[k] + " unchanged",
                        b.error == null && b.r0 == 0 && b.out == meas[k] && b.diff.isEmpty()
                            && b.log.equals(List.of("stat_" + MEAS[k])), dump(b));
                    reset(pres); wr(POL_APPLIED, pa); stubValue.put(O_MTR[k], mtr[k]);
                    Result a = call(O_MTR[k], OUT);
                    reset(pres); wr(POL_APPLIED, pa); stubValue.put(O_MTR[k], mtr[k]);
                    b = call(sym("sv_mtr_" + MEAS[k]), OUT);
                    check("NORM (@0x19D6=" + pa + ", option " + pres + ") meter " + MEAS[k] + " unchanged",
                        a.error == null && b.error == null && a.r0e == b.r0e && a.out == b.out && a.log.equals(b.log),
                        dump(a) + " / " + dump(b));
                }
            }
        }

        for (int pol = 0; pol <= 2; pol += 2) {
            for (int k = 0; k < 5; k++) {
                for (int pres = 0; pres <= 1; pres++) {
                    reset(pres); wr(POL_APPLIED, pol); stubValue.put(O_MEAS[k], meas[k]); wr(OUT, 0x12345678);
                    Result b = call(O_IMEAS[k], PARAM, OUT);
                    check("NORM (@0x19D6=" + pol + ", option " + pres + ") MEAS:CURR " + MEAS[k] + " unchanged",
                        b.error == null && b.r0 == 0 && b.out == meas[k] && b.diff.isEmpty()
                            && b.log.equals(List.of("acq_ch1", "stat_" + MEAS[k])), dump(b));
                }
            }
        }
        for (int k = 0; k < 5; k++)
            check("current meter object " + MEAS[k] + " -> sv_mtr_" + MEAS[k],
                rd(I_OBJ[k]) == sym("sv_mtr_" + MEAS[k]), Long.toHexString(rd(I_OBJ[k])));

        // ---- 2. option present: SCPI VOLT -----------------------------------------------------
        reset(1); param(NUM, FM5); r = call(sym("sv_volt_set"), PARAM);
        expect("VOLT -5 -> REV, VSET 5", r, 0, m(OUTSTATE, OUT_BASE | BIT23, VSET, F5, VTRIG, F5),
            List.of("probe", "irq_enter", "irq_leave", "FUN_6799", "post_5BC6", "post_5C4A"));
        check("VOLT -5 order: commit under IE mask, then FUN_6799",
            r.log.indexOf("irq_leave") < r.log.indexOf("FUN_6799") && r.log.indexOf("FUN_6799") < r.log.indexOf("post_5BC6")
                && caveWrites.size() == 2 && caveWrites.stream().allMatch(s -> s.endsWith("IE=" + IE_MASKED)),
            r.log + " " + caveWrites);
        param(NUM, 0);
        r = call(sym("sv_volt_q"), PARAM, OUT);
        check("VOLT? after VOLT -5 -> -5", r.error == null && r.r0 == 0 && r.out == FM5, dump(r));
        reset(1); wr(OUTSTATE, OUT_BASE | BIT23); wr(VSET, F5); param(NUM, F5); r = call(sym("sv_volt_set"), PARAM);
        expect("VOLT +5 from REV -> NORM", r, 0, m(OUTSTATE, OUT_BASE, VTRIG, F5), null);
        reset(1); wr(OUTSTATE, OUT_BASE | BIT23); wr(VSET, F5); param(NUM, F0); r = call(sym("sv_volt_set"), PARAM);
        expect("VOLT 0 from REV -> NORM, VSET 0", r, 0, m(OUTSTATE, OUT_BASE, VSET, F0, VTRIG, F0), null);
        reset(1); param(KW, 0); r = call(sym("sv_volt_set"), PARAM);
        expect("VOLT MIN -> -Vmax: REV, VSET 20.475", r, 0, m(OUTSTATE, OUT_BASE | BIT23, VSET, VMX, VTRIG, VMX), null);
        reset(1); wr(OUTSTATE, OUT_BASE | BIT23); param(KW, 1); r = call(sym("sv_volt_set"), PARAM);
        expect("VOLT MAX -> +Vmax: NORM", r, 0, m(OUTSTATE, OUT_BASE, VSET, VMX, VTRIG, VMX), null);
        reset(1); param(NUM, VMXN); r = call(sym("sv_volt_set"), PARAM);
        expect("VOLT -20.475 (exact) accepted", r, 0, m(OUTSTATE, OUT_BASE | BIT23, VSET, VMX, VTRIG, VMX), null);
        for (double bad : new double[]{-25, 25, -20.6, 20.6}) {
            reset(1); param(NUM, f(bad)); r = call(sym("sv_volt_set"), PARAM);
            expect("VOLT " + bad + " -> -31 (-222), nothing changed", r, ERR_RANGE, m(), null);
            check("VOLT " + bad + " no event posted", !r.log.contains("post_5C4A") && !r.log.contains("irq_enter"), dump(r));
        }
        reset(1); wr(OUTSTATE, OUT_BASE | BIT23 | 0x100); wr(PEND, 5); wr(VTRIG, f(2)); param(NUM, f(4)); r = call(sym("sv_volt_set"), PARAM);
        expect("VOLT 4 keeps other OUTSTATE bits and a pending VOLT:TRIG", r, 0, m(OUTSTATE, OUT_BASE | 0x100, VSET, f(4)), null);

        // ---- SCPI VOLT? -------------------------------------------------------------------------
        Object[][] vq = {{OUT_BASE | BIT23, NUM, 0L, FM5}, {OUT_BASE, NUM, 0L, F5}, {OUT_BASE, KW, 0L, VMXN},
                         {OUT_BASE | BIT23, KW, 1L, VMX}};
        for (Object[] c : vq) {
            reset(1); wr(VSET, F5); wr(OUTSTATE, (Long) c[0]); param((Integer) c[1], (Long) c[2]);
            r = call(sym("sv_volt_q"), PARAM, OUT);
            check("VOLT? " + ((Integer) c[1] == KW ? ((Long) c[2] == 0 ? "MIN" : "MAX") : "")
                    + " polarity " + (((Long) c[0] & BIT23) != 0 ? "REV" : "NORM") + " -> " + w2d((Long) c[3]),
                r.error == null && r.r0 == 0 && r.out == (Long) c[3] && r.diff.isEmpty(), dump(r));
        }

        // ---- SCPI VOLT:TRIG and VOLT:TRIG? ----------------------------------------------------
        reset(1); param(NUM, FM3); r = call(sym("sv_vtrig_set"), PARAM);
        expect("VOLT:TRIG -3 -> VTRIG 3, pending 7 (REV); output untouched", r, 0, m(VTRIG, F3, PEND, 7), null);
        check("VOLT:TRIG -3 under IE mask, no event", caveWrites.size() == 2 && caveWrites.stream().allMatch(s -> s.endsWith("IE=" + IE_MASKED))
            && !r.log.contains("post_5C4A"), caveWrites + " " + r.log);
        reset(1); param(NUM, F3); r = call(sym("sv_vtrig_set"), PARAM);
        expect("VOLT:TRIG 3 -> pending 5 (NORM)", r, 0, m(VTRIG, F3, PEND, 5), null);
        reset(1); param(NUM, F0); r = call(sym("sv_vtrig_set"), PARAM);
        expect("VOLT:TRIG 0 -> pending 5", r, 0, m(VTRIG, F0, PEND, 5), null);
        reset(1); param(KW, 0); r = call(sym("sv_vtrig_set"), PARAM);
        expect("VOLT:TRIG MIN -> 20.475 pending 7", r, 0, m(VTRIG, VMX, PEND, 7), null);
        reset(1); param(NUM, f(-25)); r = call(sym("sv_vtrig_set"), PARAM);
        expect("VOLT:TRIG -25 -> -31, nothing changed", r, ERR_RANGE, m(), null);
        Object[][] tq = {{7L, OUT_BASE, -3.0}, {5L, OUT_BASE | BIT23, 3.0}, {0L, OUT_BASE | BIT23, -3.0},
                         {0L, OUT_BASE, 3.0}, {1L, OUT_BASE | BIT23, -3.0}, {1L, OUT_BASE, 3.0}};
        for (Object[] c : tq) {
            reset(1); wr(VTRIG, F3); wr(PEND, (Long) c[0]); wr(OUTSTATE, (Long) c[1]); param(NUM, 0);
            r = call(sym("sv_vtrig_q"), PARAM, OUT);
            check("VOLT:TRIG? pending=" + c[0] + " polarity " + (((Long) c[1] & BIT23) != 0 ? "REV" : "NORM") + " -> " + c[2],
                r.error == null && r.r0 == 0 && r.out == f((Double) c[2]) && r.diff.isEmpty(), dump(r));
        }
        reset(1); param(KW, 0); r = call(sym("sv_vtrig_q"), PARAM, OUT);
        check("VOLT:TRIG? MIN -> -20.475", r.error == null && r.out == VMXN, dump(r));

        // ---- trigger (*TRG, TRIG:IMM, INIT ... ) -----------------------------------------------
        reset(1); wr(TRIG_ARMED, 1); wr(PEND, 7); wr(VTRIG, F3); wr(VSET, F5); r = call(sym("sv_trigger"));
        expect("trigger, pending 7 -> REV and VSET 3 committed, pending cleared", r, 0,
            m(OUTSTATE, OUT_BASE | BIT23, VSET, F3, PEND, 0, TRIG_ARMED, 0), List.of("irq_enter", "irq_leave", "FUN_7795", "post_5C4A"));
        check("trigger commit under IE mask before FUN_7795", caveWrites.size() == 2 && caveWrites.stream().allMatch(s -> s.endsWith("IE=" + IE_MASKED))
            && r.log.indexOf("irq_leave") < r.log.indexOf("FUN_7795"), caveWrites + " " + r.log);
        reset(1); wr(TRIG_ARMED, 1); wr(PEND, 5); wr(VTRIG, F3); wr(VSET, F5); wr(OUTSTATE, OUT_BASE | BIT23 | 0x100);
        r = call(sym("sv_trigger"));
        expect("trigger, pending 5 -> NORM (INIT:CONT keeps armed)", r, 0, m(OUTSTATE, OUT_BASE | 0x100, VSET, F3, PEND, 0), null);
        reset(1); wr(TRIG_ARMED, 0); wr(PEND, 7); wr(VTRIG, F3); wr(VSET, F5); r = call(sym("sv_trigger"));
        expect("trigger not armed -> nothing applied", r, 0, m(), null);
        reset(1); wr(TRIG_ARMED, 1); wr(PEND, 1); wr(VTRIG, F3); wr(VSET, F5); wr(OUTSTATE, OUT_BASE | BIT23);
        r = call(sym("sv_trigger"));
        expect("trigger, legacy pending 1 -> polarity untouched", r, 0, m(VSET, F3, PEND, 0, TRIG_ARMED, 0), null);
        check("legacy pending: no critical section in the patch", !r.log.contains("irq_enter"), r.log.toString());

        // ---- MEAS / meter in REV ------------------------------------------------------------------
        for (int i = 0; i < 5; i++) {
            reset(1); wr(POL_APPLIED, 1); wr(ACQ_POL, 1);
            for (int k = 0; k < 5; k++) { stubValue.put(O_MEAS[k], meas[k]); stubValue.put(O_MTR[k], mtr[k]); }
            wr(OUT, 0x12345678);
            r = call(O_MEAS[i], PARAM, OUT);
            int j = MIRROR[i];
            check("REV MEAS:VOLT " + MEAS[i] + " -> -(" + MEAS[j] + ")",
                r.error == null && r.r0 == 0 && r.out == f(-w2d(meas[j]))
                    && r.log.equals(List.of("stat_" + MEAS[j])),
                dump(r));
            r = call(sym("sv_mtr_" + MEAS[i]), OUT);
            check("REV meter " + MEAS[i] + " -> -(" + MEAS[j] + "), R0 too",
                r.error == null && r.out == f(-w2d(mtr[j])) && ext2d(r.r0e) == -w2d(mtr[j])
                    && r.log.equals(List.of("mtr_" + MEAS[j] + "(" + Long.toHexString(OUT) + ")")), dump(r));
        }
        for (int i = 0; i < 5; i++) {
            reset(1); wr(POL_APPLIED, 1); wr(ACQ_POL, 1);
            for (int k = 0; k < 5; k++) stubValue.put(O_MEAS[k], meas[k]);
            wr(OUT, 0x12345678);
            r = call(O_IMEAS[i], PARAM, OUT);
            int j = MIRROR[i];
            check("REV MEAS:CURR " + MEAS[i] + " -> -(" + MEAS[j] + ")",
                r.error == null && r.r0 == 0 && r.out == f(-w2d(meas[j]))
                    && r.log.equals(List.of("acq_ch1", "stat_" + MEAS[j])), dump(r));
        }
        reset(1); wr(ACQ_POL, 2); stubValue.put(O_MEAS[0], F5); wr(OUT, 0x12345678);
        r = call(O_IMEAS[0], PARAM, OUT);
        check("mixed sweep: MEAS:CURR -> 0x57, *out untouched", r.error == null && r.r0 == 0x57 &&
            r.out == 0x12345678 && r.log.equals(List.of("acq_ch1")), dump(r));
        long SENT = f(9.91e37);
        reset(1); wr(ACQ_POL, 1); stubValue.put(O_MEAS[0], SENT); r = call(O_MEAS[0], PARAM, OUT);
        check("REV MEAS 9.91e37 sentinel kept", r.error == null && r.out == SENT, dump(r));
        reset(1); wr(POL_APPLIED, 1); stubValue.put(O_MTR[0], SENT); r = call(sym("sv_mtr_dc"), OUT);
        check("REV meter 9.91e37 sentinel kept", r.error == null && r.out == SENT, dump(r));
        reset(1); wr(POL_APPLIED, 1); stubValue.put(O_MEAS[0], F5); stubStatus = 0xFFFFFF1AL; wr(OUT, 0x12345678);
        r = call(O_MEAS[0], PARAM, OUT);
        check("REV MEAS error status passed through, *out untouched", r.error == null && r.r0 == 0xFFFFFF1AL && r.out == 0x12345678, dump(r));

        reset(1); param(2, 0); stubValue.put(O_MEAS[0], F5);
        for (int polarity : new int[]{0, 1}) {
            wr(POL_APPLIED, polarity); wr(BUFFER, 2); setReg("AR2", BUFFER);
            r = call(sym("sv_acq_open"));
            check("publish SCPI sweep " + polarity, r.error == null && rd(ISR_BUFFER) == BUFFER &&
                rd(ACQ_POL) == polarity, dump(r));
            wr(BUFFER, 1); setReg("R0", 1 - polarity); r = call(sym("sv_relay_applied"));
            check("reversal after acquisition keeps tag " + polarity, r.error == null &&
                rd(ACQ_POL) == polarity && rd(POL_APPLIED) == 1 - polarity, dump(r));
            r = call(O_MEAS[0], PARAM, OUT);
            check("FETC retains acquisition sign " + polarity, r.error == null && r.r0 == 0 &&
                r.out == (polarity == 0 ? F5 : FM5), dump(r));
        }
        wr(BUFFER, 3); setReg("AR2", BUFFER); r = call(sym("sv_acq_open"));
        setReg("R0", 1); r = call(sym("sv_relay_applied"));
        setReg("R0", 0); r = call(sym("sv_relay_applied"));
        wr(BUFFER, 1); wr(OUT, 0x12345678); r = call(O_MEAS[0], PARAM, OUT);
        check("mixed sweep stays invalid after switching back", r.error == null && r.r0 == 0x57 &&
            r.out == 0x12345678 && r.log.isEmpty(), dump(r));
        wr(BUFFER, 2); setReg("AR2", BUFFER); r = call(sym("sv_acq_open"));
        wr(BUFFER, 1); r = call(O_MEAS[0], PARAM, OUT);
        check("new stable sweep replaces mixed sweep", r.error == null && r.r0 == 0 && r.out == F5, dump(r));

        // ---- front panel ---------------------------------------------------------------------------
        reset(1); wr(VSET, F5); wr(OUTSTATE, OUT_BASE | BIT23); r = call(sym("sv_fp_get"), OUT);
        check("front-panel get REV -> -5, min pointer -> -Vmax in ROM",
            r.error == null && r.out == FM5 && ext2d(r.r0e) == -5.0 && rd(FP_MINPTR) == sym("vtab") + 1 && rd(sym("vtab") + 1) == VMXN
                && r.diff.equals(m(FP_MINPTR, sym("vtab") + 1)), dump(r));
        reset(1); wr(VSET, F5); r = call(sym("sv_fp_get"), OUT);
        check("front-panel get NORM -> +5", r.error == null && r.out == F5, dump(r));
        reset(1); wr(VMAX, f(30)); r = call(sym("sv_fp_get"), OUT);
        check("front-panel get, Vmax not in vtab -> min pointer 0x881B20 (0 V)", r.error == null && rd(FP_MINPTR) == VMIN0, dump(r));
        Set<Long> modelVmax = new TreeSet<>();
        for (int i = 0; i < 9; i++) modelVmax.add(rd(rd(MODELS + 6L * i + 4) + 5));
        for (long vm : modelVmax) {
            reset(1); wr(VMAX, vm); r = call(sym("sv_fp_get"), OUT);
            long ptr = rd(FP_MINPTR);
            check("model Vmax " + w2d(vm) + " -> min pointer " + Long.toHexString(ptr) + " = " + w2d(rd(ptr)),
                r.error == null && ptr >= sym("vtab") && ptr < sym("sv_end") && w2d(rd(ptr)) == -w2d(vm), dump(r));
        }
        reset(1); r = call(sym("sv_fp_set"), FM5);
        expect("front-panel set -5 -> REV, VSET 5", r, 0, m(OUTSTATE, OUT_BASE | BIT23, VSET, F5, VTRIG, F5), List.of("post_5BC6", "post_5C4A"));
        reset(1); r = call(sym("sv_fp_set"), f(-21));
        expect("front-panel set -21 -> -31, nothing changed", r, ERR_RANGE, m(), null);
        // knob/arrow sequence across zero: +0.1 -> -0.1 -> 0.0 (|f(-0.1)| == f(0.1) exactly in TI format)
        reset(1); wr(VSET, f(0.1)); wr(VTRIG, f(0.1)); r = call(sym("sv_fp_set"), f(-0.1));
        expect("front-panel step +0.1 -> -0.1: REV, VSET/VTRIG stay 0.1", r, 0, m(OUTSTATE, OUT_BASE | BIT23), List.of("post_5BC6", "post_5C4A"));
        check("front-panel step +0.1 -> -0.1: VSET reads 0.1", rd(VSET) == f(0.1) && rd(VTRIG) == f(0.1), dump(r));
        r = call(sym("sv_fp_get"), OUT);
        check("front-panel get after step shows -0.1", r.error == null && r.out == f(-0.1) && ext2d(r.r0e) == w2d(f(-0.1)), dump(r));
        reset(1); wr(OUTSTATE, OUT_BASE | BIT23); wr(VSET, f(0.1)); wr(VTRIG, f(0.1)); r = call(sym("sv_fp_set"), F0);
        expect("front-panel step -0.1 -> 0.0: NORM, VSET 0", r, 0, m(OUTSTATE, OUT_BASE, VSET, F0, VTRIG, F0), List.of("post_5BC6", "post_5C4A"));

        for (int pol : new int[]{0, 1}) for (int staged : new int[]{0, 1}) {
            reset(1); wr(OUTSTATE, OUT_BASE | (pol * BIT23)); wr(VSET, F5);
            param(NUM, staged == 0 ? F3 : FM3); r = call(sym("sv_vtrig_set"), PARAM);
            long slot = rd(0x881AE7) + 0x43 + 16;   // *SAV 1
            long[] record = new long[16];
            for (int i = 0; i < 16; i++) record[i] = rd(VSET + i);
            if (pol != staged) record[1] = FM3;
            r = call(0x6191, 1);
            boolean exact = r.error == null && rd(VTRIG) == F3;
            for (int i = 0; i < 16; i++) exact &= rd(slot + i) == record[i];
            check("save complete record " + pol + "/" + staged, exact, dump(r));
            wr(TRIG_ARMED, 1); wr(VSET, F0);
            r = call(0x6144, slot);
            check("recall idle " + pol + "/" + staged, r.error == null && rd(VSET) == F5 &&
                rd(TRIG_ARMED) == 0 && rd(PEND) == 0, dump(r));
            param(NUM, 0); r = call(sym("sv_vtrig_q"), PARAM, OUT);
            check("recalled VOLT:TRIG? " + pol + "/" + staged,
                r.error == null && r.out == (staged == 0 ? F3 : FM3), dump(r));
            r = call(0x6191, 2);
            check("re-save idle sign " + pol + "/" + staged, r.error == null && rd(slot + 17) == record[1], dump(r));
            if (pol != staged) {
                present = 0; r = call(0x6144, slot);
                check("absent recall of marked slot " + pol, r.error == null && rd(VTRIG) == F3 &&
                    rd(PEND) == 0, dump(r));
            }
        }
        relayMode(meas, mtr);
        panelLimits(true, EmulateA0203::f);
        // ---- summary -------------------------------------------------------------------------------
        println("INFO return-address corrections (CALL pushes inst_next in byte units): " + retFixes);
        println("INFO memory faults: " + (faults.isEmpty() ? "none" : faults.toString()));
        if (!faults.isEmpty()) failures++;
        if (emu != null) emu.dispose();
        println(String.format("RESULT %s (%d passed, %d failed)", failures == 0 ? "PASS" : "FAIL", passes, failures));
        if (failures != 0) throw new IllegalStateException(failures + " emulation failures");
    }

    // ---- OUTP:REL:POL NORM|REV|AUTO and the persistent AUTO preference ---------------------------
    private void relayMode(long[] meas, long[] mtr) throws Exception {
        long F3 = f(3), FM3 = f(-3), F5 = f(5), FM5 = f(-5);
        long ERR_HW = 0xFFFFFFDDL;   // -35, stock "Hardware missing"
        reset(1);
        long cfgAuto = rd(CONFIG), cfgManual = cfgAuto & ~autoMask;
        check("cinit choice table -> pol_sstr / pol_vals",
            rd(POL_TABLE) == sym("pol_sstr") && rd(POL_TABLE + 1) == sym("pol_vals"), Long.toHexString(rd(POL_TABLE)));
        check("cinit panel RELAY polarity object -> sv_pol_mget / sv_pol_apply",
            rd(POL_MENU) == sym("sv_pol_mget") && rd(POL_MENU + 1) == sym("sv_pol_apply"), "");
        String[] keys = new String[3];
        for (int i = 0; i < 3; i++) keys[i] = romString(rd(sym("pol_sstr") + i));
        check("parser keywords NORM/REV/AUTO with values 0/1/2",
            keys[0].equals("NORM") && keys[1].equals("REV") && keys[2].equals("AUTO") && rd(sym("pol_sstr") + 3) == 0
                && rd(sym("pol_vals")) == 0 && rd(sym("pol_vals") + 1) == 1 && rd(sym("pol_vals") + 2) == 2,
            String.join(",", keys));
        String[] answers = {"NORM", "REV", "AUTO_NORM", "AUTO_REV"};
        boolean qok = rd(sym("pol_qdesc")) == sym("pol_qstr") && rd(sym("pol_qdesc") + 1) == 0 && rd(sym("pol_qstr") + 4) == 0;
        for (int i = 0; i < 4; i++) qok &= romString(rd(sym("pol_qstr") + i)).equals(answers[i]);
        check("query strings NORM/REV/AUTO_NORM/AUTO_REV", qok, "");

        // queries
        for (int auto = 0; auto <= 1; auto++) for (int rev = 0; rev <= 1; rev++) {
            reset(auto == 1 ? 1 : 2); wr(OUTSTATE, OUT_BASE | (rev * BIT23)); wr(OUT, 0x12345678);
            Result r = call(sym("sv_pol_q"), PARAM, OUT);
            check("OUTP:REL:POL? -> " + answers[2 * auto + rev], r.error == null && r.r0 == 0
                && r.out == 2 * auto + rev && r.diff.isEmpty(), dump(r));
            r = call(sym("sv_pol_mget"), OUT);
            check("panel RELAY polarity index " + (auto == 1 ? 2 : rev), r.error == null && r.out == (auto == 1 ? 2 : rev)
                && r.r0 == r.out && r.diff.isEmpty(), dump(r));
        }
        // option absent: setter and query are stock "Hardware missing", nothing stored
        for (int sel = 0; sel <= 2; sel++) {
            for (int auto = 0; auto <= 1; auto++) {
                resetMode(0, auto == 1); wr(PARAM + 1, sel);
                Result r = call(sym("sv_pol_set"), PARAM);
                expect("absent OUTP:REL:POL " + keys[sel] + (auto == 1 ? " (AUTO stored)" : "") + " -> -35, nothing changed",
                    r, ERR_HW, m(), null);
            }
        }
        reset(0); wr(OUT, 0x12345678);
        Result r = call(sym("sv_pol_q"), PARAM, OUT);
        check("absent OUTP:REL:POL? -> -35, no answer", r.error == null && r.r0 == ERR_HW && r.out == 0x12345678, dump(r));
        reset(0); r = call(0x592D, PARAM, OUT);
        check("stock OUTP:REL:POL? absent also -35", r.error == null && r.r0 == ERR_HW, dump(r));

        // manual -> AUTO: one CONFIG word write and checksum under the NVRAM lock, limits cleared
        String nvWrite = String.format("nv_%04x(%x,%x,%x)", NV_WRITE, CONFIG_WORD - 1, CONFIG - 1, 2);
        reset(2); wr(OUTSTATE, OUT_BASE | BIT23); wr(LIM_ACTIVE, 3); wr(LIM_FLASH, 1); wr(PARAM + 1, 2);
        r = call(sym("sv_pol_set"), PARAM);
        List<String> nv = r.log.stream().filter(x -> x.startsWith("nv_")).toList();
        expect("manual -> AUTO: only CONFIG bit set, polarity kept, limits cleared", r, 0,
            m(CONFIG, cfgAuto, LIM_ACTIVE, 0, LIM_FLASH, 0), null);
        check("manual -> AUTO: lock, pair write of CONFIG, checksum, unlock; no sequencer post",
            nv.size() == 4 && nv.get(0).startsWith(String.format("nv_%04x(4,0,", NV_LOCK))
                && nv.get(1).equals(nvWrite)
                && nv.get(2).startsWith(String.format("nv_%04x(%x,", NV_CHECKSUM, CONFIG_WORD - 1))
                && nv.get(3).startsWith(String.format("nv_%04x(4,", NV_UNLOCK))
                && !r.log.contains("post_5C4A"), r.log.toString());
        check("only bit " + Long.numberOfTrailingZeros(autoMask) + " differs", (cfgAuto ^ cfgManual) == autoMask, "");
        // repeated selections: no EEPROM write, no side effects
        reset(1); wr(LIM_ACTIVE, 3); wr(PARAM + 1, 2);
        r = call(sym("sv_pol_set"), PARAM);
        expect("AUTO -> AUTO: no write, limits kept", r, 0, m(), null);
        check("AUTO -> AUTO: no NVRAM access", r.log.stream().noneMatch(x -> x.startsWith("nv_")), r.log.toString());
        reset(2); wr(LIM_ACTIVE, 3); wr(PARAM + 1, 1);
        r = call(sym("sv_pol_set"), PARAM);
        expect("manual REV: stock setter only", r, 0, m(OUTSTATE, OUT_BASE | BIT23), List.of("post_5C4A"));
        check("manual REV: no NVRAM access", r.log.stream().noneMatch(x -> x.startsWith("nv_")), r.log.toString());
        reset(2); wr(PARAM + 1, 1); Result stock = call(0x5921, PARAM);
        reset(2); wr(PARAM + 1, 1); r = call(sym("sv_pol_set"), PARAM);
        check("manual REV equals stock OUTP:REL:POL REV", r.error == null && stock.error == null && r.r0 == stock.r0
            && r.diff.equals(stock.diff) && without(r.log, "probe").equals(without(stock.log, "probe")),
            dump(stock) + " / " + dump(r));
        // AUTO -> NORM/REV: leaves AUTO, programs the polarity, signed trigger data back to stock magnitudes
        for (int sel = 0; sel <= 1; sel++) {
            reset(1); wr(OUTSTATE, OUT_BASE | ((1 - sel) * BIT23)); wr(PEND, 7); wr(VTRIG, F3); wr(LIM_ACTIVE, 3);
            wr(PARAM + 1, sel);
            r = call(sym("sv_pol_set"), PARAM);
            expect("AUTO -> " + keys[sel] + ": manual, polarity programmed, pending 7 -> 1", r, 0,
                m(CONFIG, cfgManual, OUTSTATE, OUT_BASE | (sel * BIT23), PEND, 1, LIM_ACTIVE, 0), List.of("post_5C4A"));
            check("AUTO -> " + keys[sel] + ": trigger metadata under IE mask",
                r.log.indexOf("irq_enter") >= 0 && r.log.indexOf("irq_enter") < r.log.indexOf("irq_leave"), r.log.toString());
        }
        reset(1); wr(PEND, 0); wr(VTRIG, FM3); wr(PARAM + 1, 0);
        r = call(sym("sv_pol_set"), PARAM);
        expect("AUTO -> NORM: recalled opposite-sign VTRIG marker -> magnitude", r, 0,
            m(CONFIG, cfgManual, VTRIG, F3), null);
        reset(1); wr(PEND, 1); wr(VTRIG, F3); wr(PARAM + 1, 0);
        r = call(sym("sv_pol_set"), PARAM);
        expect("AUTO -> NORM: stock pending 1 kept", r, 0, m(CONFIG, cfgManual), null);
        // panel setter index and the COMP POL entry (same routine, sel 0/1)
        reset(2); r = call(sym("sv_pol_apply"), 2);
        expect("panel RELAY polarity AUTO", r, 0, m(CONFIG, cfgAuto), null);
        reset(1); r = call(sym("sv_pol_apply"), 1);
        expect("COMP POL / panel REV from AUTO -> manual REV", r, 0, m(CONFIG, cfgManual, OUTSTATE, OUT_BASE | BIT23), null);
        resetMode(0, true); r = call(sym("sv_pol_apply"), 1);
        expect("panel / COMP POL absent -> -35", r, ERR_HW, m(), null);

        // manual: VOLT keeps polarity and the stock range
        reset(2); wr(OUTSTATE, OUT_BASE | BIT23); param(NUM, F5);
        r = call(sym("sv_volt_set"), PARAM);
        expect("manual REV + VOLT 5: polarity stays REV", r, 0, m(VSET, F5, VTRIG, F5), null);
        reset(2); param(NUM, FM5);
        r = call(sym("sv_volt_set"), PARAM);
        expect("manual VOLT -5 -> -31 (stock)", r, ERR_RANGE, m(), null);
        // manual: readings and meter are stock even in REV
        for (int k = 0; k < 5; k++) {
            reset(2); wr(POL_APPLIED, 1); wr(ACQ_POL, 1); stubValue.put(O_MEAS[k], meas[k]); stubValue.put(O_MTR[k], mtr[k]);
            wr(OUT, 0x12345678);
            r = call(O_MEAS[k], PARAM, OUT);
            check("manual REV MEAS:VOLT " + MEAS[k] + " unsigned", r.error == null && r.r0 == 0 && r.out == meas[k]
                && r.log.equals(List.of("stat_" + MEAS[k])), dump(r));
            r = call(sym("sv_mtr_" + MEAS[k]), OUT);
            check("manual REV meter " + MEAS[k] + " unsigned", r.error == null && r.out == mtr[k]
                && r.log.equals(List.of("mtr_" + MEAS[k] + "(" + Long.toHexString(OUT) + ")")), dump(r));
        }
        reset(2); wr(ACQ_POL, 2); stubValue.put(O_MEAS[0], F5);
        r = call(O_MEAS[0], PARAM, OUT);
        check("manual: mixed-sweep tag ignored", r.error == null && r.r0 == 0 && r.out == F5, dump(r));
        // acquisitions opened in manual are untagged; AUTO fetches of them are rejected
        reset(2); wr(POL_APPLIED, 1); wr(BUFFER, 2); setReg("AR2", BUFFER);
        r = call(sym("sv_acq_open"));
        check("manual acquisition tag 3", r.error == null && rd(ACQ_POL) == 3 && rd(ISR_BUFFER) == BUFFER, dump(r));
        wr(BUFFER, 1); stubValue.put(O_MEAS[0], F5); wr(OUT, 0x12345678);
        r = call(O_MEAS[0], PARAM, OUT);
        check("manual fetch of untagged acquisition: stock", r.error == null && r.r0 == 0 && r.out == F5, dump(r));
        wr(CONFIG, rd(CONFIG) | autoMask); wr(OUT, 0x12345678);
        r = call(O_MEAS[0], PARAM, OUT);
        check("AUTO fetch of manual acquisition -> 0x57 (603), *out untouched", r.error == null && r.r0 == 0x57
            && r.out == 0x12345678, dump(r));
        reset(1); wr(POL_APPLIED, 1); setReg("AR2", BUFFER); r = call(sym("sv_acq_open"));
        check("AUTO acquisition tag = applied polarity", r.error == null && rd(ACQ_POL) == 1, dump(r));
    }
}
