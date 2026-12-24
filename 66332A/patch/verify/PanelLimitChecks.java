import ghidra.app.script.GhidraScript;
import java.util.function.DoubleToLongFunction;

abstract class PanelLimitChecks extends GhidraScript {
    protected abstract long rd(long word);
    protected abstract void wr(long word, long value);
    // option 0: Relay Option 760 absent; 1: present, AUTO; 2: present, manual (stock unsigned)
    protected abstract void reset(int option);
    protected abstract long sym(String symbol);
    protected abstract long invoke(long entry, long... args) throws Exception;
    protected abstract void check(String name, boolean ok, String detail);

    protected void panelLimits(boolean a, DoubleToLongFunction encode) throws Exception {
        long menuTable = a ? 0x3400 : 0x339e, volt = a ? 0x32db : 0x3279;
        long editor = a ? 0x488a : 0x4838, edit = a ? 0x8805eb : 0x88061e;
        long vmax = a ? 0x8803fd : 0x880441, vset = a ? 0x881ad7 : 0x881b10;
        long ticks = a ? 0x881d36 : 0x881d71, compose = a ? 0x4b51 : 0x4aff;
        long status = a ? 0x8805ef : 0x880622, flash = 0x8832fd;
        long scratch = 0x8d0000;
        long zero = encode.applyAsLong(0), neg = encode.applyAsLong(-2);
        long one = encode.applyAsLong(1), two = encode.applyAsLong(2);
        long five = encode.applyAsLong(5), six = encode.applyAsLong(6);
        for (int option : new int[]{0, 1, 2}) {
            boolean signed = option == 1;
            reset(option);
            long menu = rd(menuTable), lo = rd(menu + 2), hi = rd(menu + 3);
            String tag = "VLIM option=" + option + ": ";
            wr(vmax - 1, a ? 0x200 : 2);
            long avail = a ? 0x4301 : 0x429e;
            check(tag + "Protect list and availability",
                rd(menu + 4) == 0 && invoke(avail, lo) == 1 && invoke(avail, hi) == 1, "");
            invoke(editor, lo, 0, scratch);
            check(tag + "default lower bound", rd(edit) == (signed ? 0x04dc3333 : zero), "");
            wr(edit, neg);
            invoke(editor, lo, 3, scratch);
            check(tag + "signed/unsigned limit entry", rd(edit) == (signed ? neg : zero)
                && rd(flash) == (signed ? 0 : 1), "");
            wr(edit, five);
            invoke(editor, hi, 3, scratch);
            if (signed) {
                wr(edit, encode.applyAsLong(-4));
                invoke(editor, volt, 3, scratch);
                check(tag + "lower clamp programs signed REV", rd(vset) == two && rd(edit) == neg
                    && (rd(vset + 15) & 0x800000) != 0, "");
                wr(edit, one);
                invoke(editor, volt, 3, scratch);
            }
            wr(edit, two);
            invoke(editor, lo, 3, scratch);
            check(tag + "setting window does not program output", rd(vset) == one, "");
            wr(flash, 0);
            wr(ticks, 0xfffffff0L);
            wr(edit, six);
            invoke(editor, volt, 3, scratch);
            check(tag + "Enter clamps displayed and programmed voltage",
                rd(edit) == five && rd(vset) == five && rd(flash) == 1, "");
            wr(ticks, (0xfffffff0L + 999) & 0xffffffffL);
            check(tag + "overlay through tick 999", (invoke(compose) & 0x100) != 0, "");
            wr(ticks, (0xfffffff0L + 1000) & 0xffffffffL);
            check(tag + "expiry at tick 1000 across wrap", (invoke(compose) & 0x100) == 0, "");
            wr(status, 0x100);
            wr(edit, six);
            invoke(editor, volt, 3, scratch);
            wr(ticks, rd(ticks) + 1000);
            check(tag + "real protection preserved on flash expiry",
                (invoke(compose) & 0x100) != 0 && rd(flash) == 0 && rd(status) == 0x100, "");
            wr(status, 0);
            for (int dir : new int[]{1, 2}) {
                long bound = dir == 1 ? five : two;
                wr(edit, bound);
                wr(flash, 0);
                invoke(editor, volt, dir, scratch);
                check(tag + "editor arrow blocked " + dir, rd(edit) == bound && rd(flash) == 1, "");
                wr(edit, dir == 1 ? one : six);
                invoke(editor, volt, dir, scratch);
                check(tag + "editor arrow snaps from outside " + dir, rd(edit) == (dir == 1 ? two : five), "");
            }
            wr(flash, 0);
            wr(edit, encode.applyAsLong(3));
            invoke(editor, volt, 1, scratch);
            check(tag + "in-range arrow advances without flash", rd(edit) != encode.applyAsLong(3)
                && rd(flash) == 0, "");
            // Select the real voltage knob object and units digit, then turn one detent.
            long digit = a ? 0x88062c : 0x88065f, knob = a ? 0x5fcb : 0x6035;
            long setup = a ? 0x881ac5 : 0x881afe;
            wr(digit, 1);
            wr(setup, 24);
            wr(setup + 3, scratch + 32);
            wr(a ? 0x8805ee : 0x880621, scratch + 32);
            wr(a ? 0x880630 : 0x880663, scratch + 8);
            wr(scratch + 8, scratch + 10);
            wr(scratch + 11, scratch + 32);
            wr(setup + 5, volt);
            wr(vset, encode.applyAsLong(4));
            wr(scratch, 1);
            invoke(knob, scratch);
            check(tag + "knob lands exactly on HI without flashing", rd(vset) == five && rd(flash) == 0, "");
            for (int dir : new int[]{1, -1}) {
                long bound = dir > 0 ? five : two;
                wr(vset, bound);
                wr(flash, 0);
                wr(scratch, dir);
                invoke(knob, scratch);
                check(tag + "knob blocked " + dir, rd(vset) == bound && rd(flash) == 1,
                    "VSET=" + Long.toHexString(rd(vset)) + " flash=" + rd(flash));
                wr(vset, dir > 0 ? one : six);
                wr(scratch, dir * 3);
                invoke(knob, scratch);
                check(tag + "knob snaps without overshooting " + dir, rd(vset) == (dir > 0 ? two : five), "");
            }
            wr(digit, 0);
            wr(edit, one);
            wr(flash, 0);
            invoke(editor, hi, 3, scratch);
            check(tag + "HI cannot cross LO", rd(edit) == two && rd(flash) == 1, "");
            wr(edit, six);
            invoke(editor, lo, 3, scratch);
            check(tag + "LO cannot cross HI", rd(edit) == two, "");
            // Save a slot at the bound, then one above it using unrestricted SCPI VOLT.
            long save = a ? 0x6191 : 0x61fe, recall = a ? 0x6144 : 0x61b1;
            long slot = rd(a ? 0x881ae7 : 0x881b20) + (a ? 0x43 : 0x44) + 16;
            wr(vset, two);
            invoke(save, 1);
            invoke(recall, slot);
            check(tag + "in-window recall keeps both limits", rd(0x8832f8) == 3, "");
            wr(slot + 15, rd(slot + 15) | 0x800000);
            invoke(recall, slot);
            check(tag + "recall interprets the restored polarity only in AUTO with the option",
                rd(0x8832f8) == (signed ? 0 : 3), "");
            wr(edit, two);
            invoke(editor, hi, 3, scratch);
            invoke(editor, lo, 3, scratch);
            wr(scratch, 1);
            wr(scratch + 1, six);
            invoke(sym("sv_volt_set"), scratch);
            check(tag + "SCPI VOLT unrestricted", rd(vset) == six, "");
            invoke(save, 1);
            invoke(recall, slot);
            check(tag + "outside recall clears window, not voltage", rd(0x8832f8) == 0 && rd(vset) == six, "");
            wr(edit, five);
            invoke(editor, hi, 3, scratch);
            invoke(rd(0x880080));       // the actual *RST front-panel action
            check(tag + "reset clears limits and flash", rd(0x8832f8) == 0 && rd(flash) == 0, "");
            long resetVoltage = rd(vset);
            check(tag + "default over-model Enter remains an error",
                invoke(rd(rd(volt + 1) + 1), encode.applyAsLong(30)) == 0xffffffe1L
                && rd(flash) == 0 && rd(vset) == resetVoltage, "");
        }
    }
}
