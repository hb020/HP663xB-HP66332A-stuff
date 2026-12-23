; Shared C32 front-panel code. The enclosing model source supplies the stock
; addresses. ACTIVE, not the float representation, distinguishes unset from 0 V.
        .set    ACTIVE,  0x32f8
        .set    USER_LO, 0x32f9
        .set    USER_HI, 0x32fa
        .set    ITEM_MIN,0x32fb
        .set    STARTED, 0x32fc
        .set    FLASH,   0x32fd

; R1=model minimum, R2/R3=effective limits, AR1=option present.
vl_bounds:
        call    OPT760_PRESENT
        ldi     r0,ar1
        cmpi    0,r0
        beq     vl_unsigned
        call    sv_minptr
        ldi     r0,ar0
        ldf     *ar0,r1
        b       vl_model
vl_unsigned:
        ldf     @VMIN0,r1
vl_model:
        stf     r1,@ITEM_MIN
        ldf     r1,r2
        ldf     @VMAX,r3
        ldi     @ACTIVE,r0
        tstb    1,r0
        beq     vl_hi
        ldf     @USER_LO,r2
        cmpf    r1,r2
        ldflt   r1,r2
vl_hi:
        tstb    2,r0
        beq     vl_bounds_done
        ldf     @USER_HI,r3
        cmpf    r1,r3
        ldflt   r1,r3
vl_bounds_done:
        rets

vl_get_lo:
        call    vl_bounds
        ldf     r2,r0
        b       vl_get_out
vl_get_hi:
        call    vl_bounds
        ldf     r3,r0
vl_get_out:
        ldi     sp,ar0
        ldi     *-ar0(1),ar0
        stf     r0,*ar0
        rets

; R0=request, R1=previous (same as request for Enter), AR2=0:VOLT,1:LO,2:HI.
; Compare the old value first: even a large first detent back across the
; window must land on the nearer bound. Do not touch unrelated numeric items.
vl_adjust:
        cmpi    0,ar2
        bne     vl_adjust_live
        ldi     @ACTIVE,ar0
        cmpi    0,ar0
        beq     vl_done
vl_adjust_live:
        pushf   r0
        pushf   r1
        push    ar2
        call    vl_bounds
        pop     ar2
        ldi     3,ar1
        cmpi    1,ar2
        beq     vl_lo_item
        cmpi    2,ar2
        beq     vl_hi_item
        ldi     0,r0
        cmpf    r1,r2
        ldigt   1,r0
        cmpf    @VMAX,r3
        bge     vl_flash_mask
        or      2,r0
vl_flash_mask:
        ldi     r0,ar1
        b       vl_compare
vl_lo_item:
        ldf     r1,r2
        b       vl_compare
vl_hi_item:
        ldf     @VMAX,r3
vl_compare:
        popf    r1
        popf    r0
        cmpf    r2,r1
        blt     vl_floor
        cmpf    r3,r1
        bgt     vl_ceiling
        cmpf    r2,r0
        blt     vl_floor
        cmpf    r3,r0
        ble     vl_done
vl_ceiling:
        ldf     r3,r0
        tstb    2,ar1
        bne     vl_mark
        rets
vl_floor:
        ldf     r2,r0
        tstb    1,ar1
        beq     vl_done
vl_mark:
        ldi     @TICKS,ar0
        sti     ar0,@STARTED
        ldi     1,ar0
        sti     ar0,@FLASH
vl_done:
        rets

; Identify the numeric object by its actual getter, not by the operating mode.
vl_kind:
        ldi     *ar0,r1
        xor     #sv_fp_get,r1
        beq     vl_is_volt
        ldi     *ar0,r1
        xor     #vl_get_lo,r1
        beq     vl_is_lo
        ldi     *ar0,r1
        xor     #vl_get_hi,r1
        ldi     -1,ar2
        cmpi    0,r1
        ldieq   2,ar2
        rets
vl_is_lo:
        ldi     1,ar2
        rets
vl_is_volt:
        ldi     0,ar2
        rets

vl_knob:
        ldf     r1,r0
        ldi     ar4,ar0
        call    vl_kind
        cmpi    0,ar2
        blt     vl_knob_store
        pushf   r3                      ; stock directional bound
        ldf     *+ar3(1),r1
        call    vl_adjust
        popf    r3
vl_knob_store:
        ldf     r0,r1
        stf     r1,*+ar3(1)
        rets

vl_arrow:
        ldi     *+ar4(1),ar0
        call    vl_kind
        cmpi    0,ar2
        blt     vl_arrow_store
        ldf     @EDIT,r1
        call    vl_adjust
vl_arrow_store:
        stf     r0,@EDIT
        rets

vl_enter_volt:
        ldi     0,ar2
        b       vl_enter
vl_set_lo:
        ldi     1,ar2
        b       vl_enter
vl_set_hi:
        ldi     2,ar2
vl_enter:
        push    ar3
        ldi     sp,ar3
        ldf     *-ar3(2),r0
        ldf     r0,r1
        call    vl_adjust
        ldi     *-ar3(1),r1
        cmpi    ENTER_RET,r1
        bne     vl_dispatch
        stf     r0,@EDIT                ; stock Enter repaints from this buffer
vl_dispatch:
        cmpi    0,ar2
        bne     vl_save_bound
        pushf   r0
        call    sv_fp_program
        subi    1,sp
        pop     ar3
        rets
vl_save_bound:
        ldi     @ACTIVE,r1
        cmpi    1,ar2
        bne     vl_save_hi
        stf     r0,@USER_LO
        andn    1,r1
        cmpf    @ITEM_MIN,r0
        beq     vl_save_flags
        or      1,r1
        b       vl_save_flags
vl_save_hi:
        stf     r0,@USER_HI
        andn    2,r1
        cmpf    @VMAX,r0
        beq     vl_save_flags
        or      2,r1
vl_save_flags:
        sti     r1,@ACTIVE
        ldi     0,r0
        pop     ar3
        rets

vl_recall:
        call    vl_bounds
        ldf     @VSET,r0
        cmpi    0,ar1
        beq     vl_restored
        call    sv_vset_signed
vl_restored:
        cmpf    r2,r0
        blt     vl_clear
        cmpf    r3,r0
        ble     vl_done
vl_clear:
        ldi     0,r0
        sti     r0,@ACTIVE
        sti     r0,@FLASH
        rets

; Called by the regular display refresh. Subtract modulo 2^32, so a flash
; straddling a tick wrap has the same duration. Never clear a real Prot bit.
vl_annunciators:
        or      @ANN_LAST,r0
        ldi     @FLASH,r1
        beq     vl_done
        ldi     @TICKS,r1
        subi    @STARTED,r1
        cmpi    1000,r1
        bhs     vl_expired
        or      0x100,r0
        rets
vl_expired:
        ldi     0,r1
        sti     r1,@FLASH
        rets
