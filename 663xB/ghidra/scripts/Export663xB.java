// Export the analyzed program as a word-addressed listing and per-function pseudocode.
//@category Firmware
import java.io.*;
import java.nio.file.*;
import ghidra.app.decompiler.*;
import ghidra.app.script.GhidraScript;
import ghidra.program.model.address.Address;
import ghidra.program.model.listing.*;
import ghidra.program.model.symbol.Symbol;

public class Export663xB extends GhidraScript {
    private Address w(int n) {
        return currentProgram.getAddressFactory().getDefaultAddressSpace().getAddress(n, true);
    }

    @Override public void run() throws Exception {
        Path dir = Files.createDirectories(Path.of(getScriptArgs()[0]));
        var listing = currentProgram.getListing();
        int functions = 0, success = 0, romCode = 0, ramCode = 0, strings = 0;
        try (var asm = Files.newBufferedWriter(dir.resolve("firmware.asm"));
             var text = Files.newBufferedWriter(dir.resolve("strings.tsv"));
             var c = Files.newBufferedWriter(dir.resolve("firmware.pseudo.c"));
             var index = Files.newBufferedWriter(dir.resolve("functions.tsv"))) {
            asm.write("; DSP word address | raw 32-bit word | assembly or .word (data/unclassified)\n");
            asm.write("; ROM offsets are word addresses times four. Relocated code is listed after ROM.\n");
            text.write("rom_word\tbyte_offset\ttext\n");
            for (int[] range : new int[][] {{0,0x10000}, {0x87fe00,0x87ff80}}) {
                for (int n=range[0]; n<range[1]; n++) {
                    Address a = w(n);
                    Symbol label = currentProgram.getSymbolTable().getPrimarySymbol(a);
                    if (label != null && !label.isDynamic()) asm.write("\n" + label.getName() + ":\n");
                    if (n == 0xe2c7) {
                        for (int k=n; k<0x10000; k++) {
                            if (getInt(w(k)) != 0) throw new IllegalStateException("Expected zero-filled tail");
                        }
                        asm.write("; 00e2c7..00ffff: 0x1d39 words of 0x00000000\n");
                        break;
                    }
                    Instruction i = listing.getInstructionAt(a);
                    String decoded = i == null ? ".word" : i.toString();
                    if (i != null) {
                        if (n < 0x10000) romCode++; else ramCode++;
                        for (Address target : i.getFlows()) {
                            Function f = getFunctionAt(target);
                            if (f != null) decoded += " ; " + f.getName();
                        }
                    } else if (n >= 0xd2c9 && n < 0xd449) {
                        decoded += String.format(" ; copied to %06x", 0x87fe00 + n - 0xd2c9);
                    }
                    asm.write(String.format("%06x  %08x  %s%n", n, getInt(a), decoded));
                }
            }
            for (int n=0; n<0xe2c7; n++) {
                int first=n;
                var str = new StringBuilder();
                while (n<0xe2c7 && getInstructionAt(w(n)) == null) {
                    int ch=getInt(w(n));
                    if (ch<32 || ch>126) break;
                    str.append((char)ch);
                    n++;
                }
                if (str.length()>=4 && n<0xe2c7 && getInt(w(n))==0) {
                    text.write(String.format("%06x\t%06x\t%s%n", first, first*4, str));
                    strings++;
                }
            }

            c.write("/* Ghidra pseudocode, NOT original C or a buildable firmware image.\n" +
                " * Addresses in function headers are DSP word addresses. TI floats are not IEEE.\n" +
                " * Inferred types, stack slots, indirect control flow and status flags need review. */\n");
            index.write("word_address\trom_file_offset\tfunction\tdecompilation\n");
            DecompInterface decomp = new DecompInterface();
            try {
                var options = new DecompileOptions();
                options.setMaxJumpTableEntries(256);
                decomp.setOptions(options);
                if (!decomp.openProgram(currentProgram)) throw new IOException(decomp.getLastMessage());
                for (Function f : listing.getFunctions(true)) {
                    monitor.checkCancelled();
                    int n = (int)f.getEntryPoint().getAddressableWordOffset();
                    int offset = (n < 0x10000 ? n : n-0x87fe00+0xd2c9)*4;
                    var res = decomp.decompileFunction(f, 5, monitor);
                    boolean ok = res.decompileCompleted() && res.getDecompiledFunction() != null;
                    c.write(String.format("%n/* DSP %06x | ROM +0x%06x | %s */%n", n, offset, f.getName()));
                    if (ok) {
                        c.write(res.getDecompiledFunction().getC());
                        success++;
                    } else {
                        c.write("/* Not decompiled: " + res.getErrorMessage() + " */\n");
                    }
                    index.write(String.format("%06x\t%06x\t%s\t%s%n", n, offset, f.getName(),
                        ok ? "emitted" : res.getErrorMessage().replace('\n',' ')));
                    functions++;
                }
            } finally { decomp.dispose(); }
        }
        println(String.format("Decoded %d ROM instructions + %d at relocated RAM addresses; " +
            "%d/%d functions emitted; %d printable NUL-terminated word-string candidates.",
            romCode, ramCode, success, functions, strings));
    }
}
