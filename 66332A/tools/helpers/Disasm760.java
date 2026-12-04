//@category Firmware
import ghidra.app.script.GhidraScript;
import ghidra.app.util.PseudoDisassembler;
import ghidra.program.model.address.Address;
import ghidra.program.model.listing.Instruction;

public class Disasm760 extends GhidraScript {
    private Address word(long w) {
        return currentProgram.getAddressFactory().getDefaultAddressSpace().getAddress(w, true);
    }
    @Override public void run() throws Exception {
        PseudoDisassembler d = new PseudoDisassembler(currentProgram);
        String[] args = getScriptArgs();
        for (String r : args) {
            String[] p = r.split("-");
            long a = Long.parseLong(p[0], 16), b = Long.parseLong(p[1], 16);
            println("RANGE " + p[0] + "-" + p[1]);
            for (long x = a; x <= b; x++) {
                Instruction i = null;
                try { i = d.disassemble(word(x)); } catch (Exception e) { }
                int raw = currentProgram.getMemory().getInt(word(x));
                println(String.format("D %06x  %08x  %s", x, raw, i == null ? ".word" : i.toString()));
            }
        }
    }
}
