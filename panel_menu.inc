vl_menu:
        .word   PROT_LEV, PROT_STAT, vl_lo_desc, vl_hi_desc, 0
vl_lo_desc:
        .word   0x153, vl_lo_obj, vl_lo_label, VOLT_FMT
vl_hi_desc:
        .word   0x153, vl_hi_obj, vl_hi_label, VOLT_FMT
vl_lo_obj:
        .word   vl_get_lo, vl_set_lo, 0x880000+ITEM_MIN, 0x880000+VMAX, 0x880001+VMIN0
vl_hi_obj:
        .word   vl_get_hi, vl_set_hi, 0x880000+ITEM_MIN, 0x880000+VMAX, 0x880001+VMIN0
vl_lo_label:
        .word   86,76,73,77,58,76,79,0
vl_hi_label:
        .word   86,76,73,77,58,72,73,0
