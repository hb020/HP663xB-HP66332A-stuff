// Add confirmed C32 peripheral/diagnostic names; export intermediate code on C timeout.
//@category Firmware
import java.nio.file.*;
import java.util.List;
import ghidra.app.decompiler.*;
import ghidra.app.script.GhidraScript;
import ghidra.program.model.address.Address;
import ghidra.program.model.data.*;
import ghidra.program.model.symbol.*;

public class Finish663xB extends GhidraScript {
    private Address w(int n) {
        return currentProgram.getAddressFactory().getDefaultAddressSpace().getAddress(n, true);
    }

    private void annotate(Path dir) throws Exception {
        var mmio = currentProgram.getMemory().createUninitializedBlock("C32_peripherals",
            w(0x808000), 0x1800*4, false);
        mmio.setWrite(true);
        mmio.setVolatile(true);
        int[] offsets = {0,0x20,0x24,0x28,0x30,0x40,0x42,0x43,0x44,0x60,0x64,0x68};
        String[] names = {"DMA0_control","timer0_control","timer0_counter","timer0_period",
            "timer1_control","serial_control","serial_tx_control","serial_rx_control",
            "serial_timer_control","IOSTRB_control","STRB0_control","STRB1_control"};
        for (int i=0;i<offsets.length;i++) {
            createLabel(w(0x808000+offsets[i]), names[i], true);
            createDWord(w(0x808000+offsets[i]));
        }
        createLabel(w(0x881c09), "diagnostic_catalog", true);
        createLabel(w(0x881caf), "diagnostic_catalog_ptr", true);
        setPlateComment(w(0x7011),"lookup_error_text(code): scan diagnostic_catalog until code == -1; return the word-string address or zero.");
        setPlateComment(w(0x87fe00),"TINT1 (timer 1); first word of the segment copied from 0xd2c9.");
        setPlateComment(w(0x87ff2c),"TRAP0; code stored at ROM word 0xd3f5.");
        try (var out = Files.newBufferedWriter(dir.resolve("diagnostics.tsv"))) {
            out.write("code\tram_record\trom_string_word\tmessage\n");
            int p = getInt(w(0x881caf));
            for (; getInt(w(p)) != -1; p+=2) {
                if (p>=0x881cad) throw new IllegalStateException("Diagnostic table missing sentinel");
                int str = getInt(w(p+1));
                var msg = new StringBuilder();
                for (int ch; (ch=getInt(w(str+msg.length())))!=0;) {
                    if (ch<32 || ch>126 || msg.length()>512) throw new IllegalStateException("Bad diagnostic at " + w(str));
                    msg.append((char)ch);
                }
                createDWord(w(p));
                createMemoryReference(createDWord(w(p+1)), w(str), RefType.DATA);
                currentProgram.getListing().createData(w(str), Unicode32DataType.dataType, 4*(msg.length()+1));
                out.write(String.format("%d\t%06x\t%06x\t%s%n",getInt(w(p)),p,str,msg));
            }
        }

    }

    @Override public void run() throws Exception {
        Path dir = Path.of(getScriptArgs()[0]);
        if (getInt(w(0x881caf)) != 0x881c09) throw new IllegalStateException("Missing initialized globals");
        if (getMemoryBlock("C32_peripherals") == null) annotate(dir);
        var decomp = new DecompInterface();
        int tried=0, completed=0;
        try (var out = Files.newBufferedWriter(dir.resolve("fallback.pcode"))) {
            out.write("# Ghidra normalized p-code (not C). Only functions missed by the C decompiler.\n");
            out.write("# DSP word address: operation; varnodes are (address space, byte offset, byte size).\n");
            decomp.setSimplificationStyle("normalize");
            if (!decomp.openProgram(currentProgram)) throw new IllegalStateException(decomp.getLastMessage());
            List<String> rows = Files.readAllLines(dir.resolve("functions.tsv"));
            for (String row : rows.subList(1,rows.size())) {
                String[] fields = row.split("\t",4);
                if (fields[3].equals("emitted")) continue;
                tried++;
                var f = getFunctionAt(w(Integer.parseInt(fields[0],16)));
                var res = decomp.decompileFunction(f, 5, monitor);
                out.write(String.format("%n# DSP %s | ROM +0x%s | %s%n", fields[0],fields[1],fields[2]));
                if (res.getHighFunction()!=null && res.getHighFunction().getPcodeOps().hasNext()) {
                    var ops = res.getHighFunction().getPcodeOps();
                    while (ops.hasNext()) {
                        var op = ops.next();
                        out.write(op.getSeqnum().getTarget() + ": " + op + "\n");
                    }
                    completed++;
                } else out.write("# No normalized p-code returned. " + res.getErrorMessage() + "\n");
            }
        } finally { decomp.dispose(); }
        println("Normalized fallback produced p-code for " + completed + "/" + tried + " functions.");
    }
}
