// Verify word addressing, branch displacement, delay slots and entry points.
//@category Firmware
import ghidra.app.script.GhidraScript;
import ghidra.app.util.PseudoDisassembler;
import ghidra.program.model.address.Address;
import ghidra.program.model.listing.Instruction;

public class Check66332 extends GhidraScript {
    private Address word(int w) {
        return currentProgram.getAddressFactory().getDefaultAddressSpace().getAddress(w, true);
    }

    @Override public void run() throws Exception {
        PseudoDisassembler d = new PseudoDisassembler(currentProgram);
        for (int[] pair : new int[][] {
                {0x8e47, -1}, {0x8e7e, 0x8e82}, {0x8e95, 0x8e92},
                {0x8ebb, 0x4de6}, {0x8ebc, 0x904a}, {0x8ed6, 0x8ed6}}) {
            Instruction i = d.disassemble(word(pair[0]));
            println(i.getAddress() + "  " + i + "  " + java.util.Arrays.toString(i.getFlows()));
            if (i.getLength() != 4 ||
                    (pair[1] >= 0 && !java.util.Arrays.asList(i.getFlows()).contains(word(pair[1])))) {
                throw new IllegalStateException("Incorrect decoding at " + i.getAddress());
            }
        }
        if (d.disassemble(word(0x8e95)).getDelaySlotDepth() != 3) {
            throw new IllegalStateException("Expected three delay slots");
        }
        if (getFunctionAt(word(0xb649)) != null) {
            var decomp = new ghidra.app.decompiler.DecompInterface();
            try {
                if (!decomp.openProgram(currentProgram)) throw new IllegalStateException(decomp.getLastMessage());
                for (int pc : new int[]{0x59, 0xb649, 0x4de6}) {
                    var res = decomp.decompileFunction(getFunctionAt(word(pc)), 10, monitor);
                    if (!res.decompileCompleted()) throw new IllegalStateException(res.getErrorMessage());
                    println(res.getDecompiledFunction().getC());
                }
            } finally { decomp.dispose(); }
        }
    }
}
