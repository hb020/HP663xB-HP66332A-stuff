// Set up a fresh raw import of the specific 6632B A.01.04 image.
//@category Firmware
import java.math.BigInteger;
import java.util.*;
import ghidra.app.cmd.disassemble.DisassembleCommand;
import ghidra.app.script.GhidraScript;
import ghidra.program.model.address.*;
import ghidra.program.model.data.*;
import ghidra.program.model.listing.*;
import ghidra.program.model.mem.MemoryBlock;
import ghidra.program.model.symbol.*;

public class Analyze663xB extends GhidraScript {
    private Address w(int n) {
        return currentProgram.getAddressFactory().getDefaultAddressSpace().getAddress(n, true);
    }

    private int value(int n) throws Exception { return getInt(w(n)); }

    private void label(int n, String name) throws Exception {
        createLabel(w(n), name, true, SourceType.USER_DEFINED);
    }

    private void words(int n, int count) throws Exception {
        createData(w(n), new ArrayDataType(DWordDataType.dataType, count, 4));
    }

    private void dp(int first, int last, int page) throws Exception {
        currentProgram.getProgramContext().setValue(currentProgram.getRegister("DP"),
            w(first), w(last).add(3), BigInteger.valueOf(page));
    }

    private void signature(int pc, DataType result, DataType[] types, String... names) throws Exception {
        Function f = getFunctionAt(w(pc));
        var args = new ArrayList<Parameter>();
        for (int i=0; i<types.length; i++) args.add(new ParameterImpl(names[i], types[i], currentProgram));
        f.setReturnType(result, SourceType.USER_DEFINED);
        f.replaceParameters(args, Function.FunctionUpdateType.DYNAMIC_STORAGE_ALL_PARAMS,
            true, SourceType.USER_DEFINED);
    }

    private int recoverSwitches(AddressSet allowed) throws Exception {
        Set<Integer> resolved = new HashSet<>();
        AddressSet cases;
        do {
            cases = new AddressSet();
            for (Instruction ins : currentProgram.getListing().getInstructions(true)) {
                int pc = (int)ins.getAddress().getAddressableWordOffset();
                int ar = value(pc) - 0x68000008;
                if (ar<0 || ar>7 || resolved.contains(pc)) continue;
                int index = (value(pc-3) >>> 16) - 0x04f1;
                if (index!=0 && index!=1) continue;
                int max = value(pc-3) & 0xffff;
                if (max>255 || value(pc-2) != ((0x51f1+index)<<16 | max+1) ||
                    value(pc-1) != (0x08484000 + (ar<<16) + (ar<<8) + (index<<14))) continue;
                int slot=0;
                for (int j=4;j<=10;j++) {
                    if ((value(pc-j)>>>16) == 0x0828+ar) { slot = value(pc-j)&0xffff; break; }
                }
                if (slot==0 || slot>0x32ff) continue;
                int table = value(0x880000+slot);
                if (table<0xc57b || table+max+1>=0xd2c9) continue;
                for (int j=0;j<=max+1;j++) {
                    Address target = w(value(table+j));
                    if (!allowed.contains(target)) throw new IllegalStateException("Bad switch at " + w(pc));
                    currentProgram.getReferenceManager().addMemoryReference(w(pc), target,
                        RefType.COMPUTED_JUMP, SourceType.ANALYSIS, 0);
                    if (currentProgram.getListing().getDefinedDataAt(w(table+j)) == null)
                        createMemoryReference(createDWord(w(table+j)),target,RefType.DATA);
                    if (getInstructionAt(target)==null) cases.add(target);
                }
                setEOLComment(w(pc), String.format("Switch: %d table slots at ROM word 0x%x", max+2, table));
                resolved.add(pc);
            }
            if (!cases.isEmpty()) new DisassembleCommand(cases, allowed, true).applyTo(currentProgram, monitor);
        } while (!cases.isEmpty());
        return resolved.size();
    }

    @Override public void run() throws Exception {
        if (!"eefbbe4ecf28d7a29a3163ecee0d6e9eb8c7fc9f5c9f36582c762cecadb52c10"
                .equals(currentProgram.getExecutableSHA256()) ||
                !w(0).equals(currentProgram.getMinAddress()) || value(0) != 0x8e7f) {
            throw new IllegalArgumentException("Expected a fresh A.01.04 import at word zero");
        }
        MemoryBlock rom = getMemoryBlock(w(0));
        rom.setName("EEPROM");
        rom.setWrite(false);
        rom.setExecute(true);
        int base = value(0x57), last = value(0x58);
        byte[] globals = new byte[(last - base + 1) * 4];
        int cinit = value(0x42), s = cinit, records = 0, initialized = 0;
        while (value(s) != 0) {
            int count = value(s), dest = value(s + 1);
            if (count < 1 || count > globals.length / 4 ||
                    dest < base || dest + count > last + 1 || s + 2 + count > 0xc57a) {
                throw new IllegalStateException("Bad initialization record at " + w(s));
            }
            System.arraycopy(getBytes(w(s + 2), 4 * count), 0, globals, (dest - base)*4, count*4);
            createDWord(w(s));
            createMemoryReference(createDWord(w(s+1)), w(dest), RefType.DATA);
            words(s+2, count);
            s += count + 2;
            records++;
            initialized += count;
        }
        if (s != 0xc57a || records != 301 || initialized != 2663) {
            throw new IllegalStateException("Unexpected end of initializer table");
        }
        createDWord(w(s));
        MemoryBlock ram = createMemoryBlock("RAM_after_cinit", w(base), globals, false);
        ram.setWrite(true);
        ram.setExecute(false);
        int dest = value(0x8806e7), src = value(0x8806e8), limit = value(0x8806e9);
        if (dest != 0x87fe00 || src != 0xd2c9 || limit != 0xd449) {
            throw new IllegalStateException("Unexpected relocated segment");
        }
        MemoryBlock fast = createMemoryBlock("Relocated_ISR_code", w(dest),
            getBytes(w(src), (limit-src)*4), false);
        fast.setWrite(true);
        fast.setExecute(true);
        currentProgram.getMemory().createUninitializedBlock("ISR_stack_area",
            w(0x87ff80), 0x80*4, false).setWrite(true);
        words(src, limit-src);
        words(0xe2c7, 0x10000-0xe2c7);
        label(src, "ram_code_load_image");
        label(0xe2c7, "zero_filled_tail");
        label(cinit, "cinit_records");
        label(0x8806d2, "firmware_revision");
        label(0xbe97, "firmware_revision_initializer");
        label(0x10d6, "model_name_HP6632B");
        label(0x139f, "model_name_table");
        label(0x8806e7, "ram_code_destination");
        label(0x8806e8, "ram_code_rom_start");
        label(0x8806e9, "ram_code_rom_end");
        label(0x42, "cinit_pointer");
        for (int i=0x40; i<=0x58; i++) createDWord(w(i));
        for (int i=0x139f; i<=0x13a6; i++) {
            createMemoryReference(createDWord(w(i)), w(value(i)), RefType.DATA);
            int str = value(i), end = str;
            while (value(end)!=0) end++;
            currentProgram.getListing().createData(w(str), Unicode32DataType.dataType, 4*(end-str+1));
        }
        currentProgram.getListing().createData(w(0x8806d2), Unicode32DataType.dataType, 32);

        TreeMap<Integer,String> starts = new TreeMap<>();
        for (int i=0; i<0x40; i++) {
            Data vector = createDWord(w(i));
            int target = value(i);
            if (target == 0) continue;
            createMemoryReference(vector, w(target), RefType.DATA);
            starts.put(target, String.format("vector_%02x_handler", i));
            addEntryPoint(w(target));
        }
        starts.put(0x8e7f, "reset_entry");
        starts.put(0x4d98, "install_ram_code");
        starts.put(0x9082, "application_entry");
        starts.put(0xb68b, "copy_words");
        starts.put(0xb69d, "fill_words");
        starts.put(0x59, "write_iof");
        starts.put(0x77, "classify_iof_pins");
        starts.put(0xbcf, "map_scpi_error_code");
        starts.put(0x0771, "scpi_option_query");
        starts.put(0x0ac0, "comp_rom_query");
        starts.put(0x3f7d, "read_relay_status");
        starts.put(0x3f97, "relay_option_present");
        starts.put(0x4fc7, "check_float_range");
        starts.put(0x66eb, "scpi_voltage_set");
        starts.put(0x66fe, "scpi_voltage_query");
        starts.put(0x6712, "scpi_voltage_trigger_set");
        starts.put(0x6733, "scpi_voltage_trigger_query");
        starts.put(0x6800, "voltage_get");
        starts.put(0x680a, "voltage_set");
        starts.put(0x77cd, "apply_trigger");
        setPlateComment(w(0x4d98), "Clear 0x200 words at 0x87fe00; copy 0x180 words from ROM 0xd2c9.");
        setPreComment(w(0x8ec4), "Walk {count, destination, words[count]} records until count == 0.");
        setPreComment(w(0x8ef4), "Tail branch after the RAM code has been installed.");

        AddressSet allowed = new AddressSet(w(0x59), w(cinit).subtract(1));
        allowed.add(w(dest), w(dest+limit-src).subtract(1));
        dp(0x59, 0x8e7e, 0x88);
        int page = 0;
        for (int i=0x8e7f; i<=0x8ef4; i++) {
            dp(i, i, page);
            if ((value(i) >>> 16) == 0x5070) page = value(i) & 0xff;
        }
        dp(0x8ef5, cinit-1, 0x88);
        dp(dest, dest+limit-src-1, 0x88);
        for (AddressRange r : allowed) {
            int first = (int)r.getMinAddress().getAddressableWordOffset();
            int end = (int)r.getMaxAddress().getAddressableWordOffset();
            for (int i=first; i<end; i++) {
                if (value(i)==0x0f2b0000 && value(i+1)==0x080b0014) starts.putIfAbsent(i, null);
            }
        }
        AddressSet seeds = new AddressSet();
        for (int entry : starts.keySet()) seeds.add(w(entry));
        DisassembleCommand dis = new DisassembleCommand(seeds, allowed, true);
        dis.applyTo(currentProgram, monitor);
        int switches = recoverSwitches(allowed);
        for (Instruction i : currentProgram.getListing().getInstructions(true)) {
            int pc = (int)i.getAddress().getAddressableWordOffset();
            for (int op=0; op<i.getNumOperands(); op++) {
                if (i.getDefaultOperandRepresentation(op).startsWith("@")) {
                    int pageAtPC = currentProgram.getProgramContext().getValue(currentProgram.getRegister("DP"),
                        w(pc), false).intValue();
                    Address ref = w((pageAtPC<<16) | (value(pc)&0xffff));
                    createMemoryReference(i, op, ref, i.getMnemonicString().replace("_","").startsWith("ST")
                        ? RefType.WRITE : RefType.READ);
                }
            }
            if (i.getFlowType().isCall()) {
                for (Address to : i.getFlows()) {
                    if (allowed.contains(to)) starts.putIfAbsent((int)to.getAddressableWordOffset(), null);
                }
            }
            // Delayed branch through the saved PC in a standard AR3-frame epilogue.
            if (value(pc) == 0x68200001) {
                for (int back=1; back<=10; back++) {
                    if (value(pc-back) == 0x08410b01) {
                        i.setFlowOverride(FlowOverride.RETURN);
                        break;
                    }
                }
            }
        }
        for (var entry : starts.entrySet()) {
            Address a = w(entry.getKey());
            if (getInstructionAt(a) == null) {
                throw new IllegalStateException("Entry not decoded: " + a);
            }
            if (entry.getValue() != null) label(entry.getKey(), entry.getValue());
            Function f = getFunctionAt(a);
            if (f == null && createFunction(a, entry.getValue()) == null) {
                throw new IllegalStateException("Cannot create function at " + a);
            }
        }
        DataType u32 = UnsignedIntegerDataType.dataType;
        DataType ptr = PointerDataType.getPointer(u32, currentProgram.getDataTypeManager());
        signature(0x59, u32, new DataType[]{u32}, "output");
        signature(0xb68b, ptr, new DataType[]{ptr,ptr,u32}, "dst","src","count");
        signature(0xb69d, ptr, new DataType[]{ptr,u32,u32}, "dst","value","count");
        signature(0xbcf, IntegerDataType.dataType, new DataType[]{IntegerDataType.dataType}, "code");
        signature(0x4d98, VoidDataType.dataType, new DataType[]{});
        println("Mapped " + records + " RAM records, " + initialized + " words; seeded " +
            starts.size() + " functions and resolved " + switches + " computed switches.");
    }
}
