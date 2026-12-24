; =============================================================================
; signed_voltage.s : HP/Agilent/Keysight 663xB firmware A.01.04 -> A.02.04
;
; Feature: OUTP:REL:POL accepts NORM, REV and AUTO (also the front-panel RELAY
; polarity item). AUTO is persisted in CONFIG bit AUTO_BIT (relay_mode.inc) and
; queries as AUTO_NORM / AUTO_REV. Only in AUTO, with Relay Option 760 fitted,
; the sign of the programmed voltage selects the output relay polarity.
;     v <  0  -> polarity REV  (bit 23 of @0x1B1F = 1), magnitude |v| programmed
;     v >= 0  -> polarity NORM (bit 23 of @0x1B1F = 0)
; In manual mode (NORM/REV, the default) and without the option, voltage
; programming, readings and the panel use the stock unsigned behavior.
; In AUTO, scalar voltage and current readings and the panel meter are negated
; while the relays are applied in REV, so they report terminal polarity.
;
; Target : TMS320C32, GNU binutils tic4x-coff (as -mcpu=32), linked at 0xE300
;          (zero-filled ROM 0xE2C7..0xFFFF). Built and spliced by build_a0204.py,
;          which also patches the hook words listed below.
;
; Conventions (from the original compiler output):
;   * word addressing; DP = 0x88 everywhere, so "@0xNNNN" is RAM 0x88NNNN
;   * arguments pushed right to left, caller pops; after "push ar3 / ldi sp,ar3"
;     *-ar3(1) = return address, *-ar3(2) = arg1, *-ar3(3) = arg2
;   * result in R0; R4/R5 (integer) and R6/R7 (float), AR3..AR7 callee-saved
;   * SCPI handler errors: -31 (0xFFFFFFE1) = "data out of range" (-222)
;
; Hooks (old word -> new target), all patched by build_a0204.py:
;   0x1DA1  0x66EB  SCPI VOLT            -> sv_volt_set
;   0x1DA4  0x66FE  SCPI VOLT?           -> sv_volt_q
;   0x1D83  0x6712  SCPI VOLT:TRIG       -> sv_vtrig_set
;   0x1D86  0x6733  SCPI VOLT:TRIG?      -> sv_vtrig_q
;   0x731D/0x7372/0x77FA  CALL 0x77CD    -> CALL sv_trigger
;   0x20DF  0x533A  MEAS:VOLT?           -> sv_meas_dc
;   0x20A3  0x53E3  MEAS:VOLT:MAX?       -> sv_meas_max
;   0x2094  0x540D  MEAS:VOLT:MIN?       -> sv_meas_min
;   0x20C1  0x538F  MEAS:VOLT:HIGH?      -> sv_meas_high
;   0x20B2  0x53B9  MEAS:VOLT:LOW?       -> sv_meas_low
;   0x2144  0x523D  MEAS:CURR?           -> sv_imeas_dc
;   0x2108  0x52E6  MEAS:CURR:MAX?       -> sv_imeas_max
;   0x20F9  0x5310  MEAS:CURR:MIN?       -> sv_imeas_min
;   0x2126  0x5292  MEAS:CURR:HIGH?      -> sv_imeas_high
;   0x2117  0x52BC  MEAS:CURR:LOW?       -> sv_imeas_low
;   0xC00B  0x6800  .cinit front-panel VOLT getter  -> sv_fp_get
;   0xC00C  0x680A  .cinit front-panel VOLT setter  -> sv_fp_set
;   0x1F88  0x598B  SCPI OUTP:REL:POL    -> sv_pol_set
;   0x1F8B  0x5997  SCPI OUTP:REL:POL?   -> sv_pol_q
;   0x1F84  0x880103 its response table  -> pol_qdesc
;   0xB99B/0xB99C .cinit choice table @0x880103 -> pol_sstr / pol_vals
;   0xBF42  0x5B60  .cinit panel RELAY polarity getter -> sv_pol_mget
;   0xBF43  0x5B71  .cinit panel RELAY polarity setter -> sv_pol_apply
;   0x0A85/0x0A8A  CALL 0x5B7E (COMP POL) -> CALL sv_pol_apply
;   0xBD25  0x3194  .cinit meter V getter           -> sv_mtr_dc
;   0xBD2F  0x31D0  .cinit meter V MAX getter       -> sv_mtr_max
;   0xBD39  0x31DF  .cinit meter V MIN getter       -> sv_mtr_min
;   0xBD43  0x31B2  .cinit meter V HIGH getter      -> sv_mtr_high
;   0xBD4D  0x31C1  .cinit meter V LOW getter       -> sv_mtr_low
;   0xBD26  0x3194  .cinit meter I getter           -> sv_mtr_dc
;   0xBD2A  0x31D0  .cinit meter I MAX getter       -> sv_mtr_max
;   0xBD34  0x31DF  .cinit meter I MIN getter       -> sv_mtr_min
;   0xBD3E  0x31B2  .cinit meter I HIGH getter      -> sv_mtr_high
;   0xBD48  0x31C1  .cinit meter I LOW getter       -> sv_mtr_low
;   (voltage and current meter objects share the getters; only the acquired
;    channel differs)
;   0x6209/61C6: snapshot saved state / finish restoring it
; =============================================================================

; ---- original ROM routines --------------------------------------------------
        .set    OPT760_PRESENT, 0x3F97   ; int f(void): 1 = Relay Option 760 fitted
        .set    RANGE_CHECK,    0x4FC7   ; int f(min, v, max): 0 = in range
        .set    VOLT_SETTER,    0x680A   ; int f(float v): store VSET, post sequencer
        .set    TRIG_APPLY,     0x77CD   ; int f(void): apply pending TRIG values
        .set    IRQ_ENTER,      0x87ff2b ; R0 = IE; IE = @0x1D69  (TRAPU 0 / RETIU)
        .set    IRQ_LEAVE,      0x8EF9   ; IE = arg1                (clobbers AR0)
        .set    POL_SET,        0x5B7E   ; int f(int rev): stock programmed-polarity setter
        .set    NV_LOCK,        0x9B47   ; f(4, 0): take the NVRAM lock
        .set    NV_UNLOCK,      0x9B7D   ; f(4): release it
        .set    NV_WRITE,       0x2B37   ; f(word, ptr, count): write EEPROM words
        .set    NV_CHECKSUM,    0x2B9E   ; f(word): rewrite that section's checksum
        .set    STR_NORM,       0x0FFF   ; keyword "NORM"
        .set    STR_REV,        0x0FF6   ; keyword "REV" / "REVERSE"
        .set    CONFIG_WORD,    0x3F     ; EEPROM word of the CONFIG flags
        .set    CONFIG_FLAGS,   0x0466   ; its RAM mirror (bits 0..9 stock)

        .set    ORIG_VOLT_SET,  0x66EB
        .set    ORIG_VOLT_Q,    0x66FE
        .set    ORIG_VTRIG_SET, 0x6712
        .set    ORIG_VTRIG_Q,   0x6733
        .set    ORIG_FP_GET,    0x6800
        .set    ORIG_FP_SET,    0x680A
        .set    ORIG_MEAS_DC,   0x533A
        .set    ORIG_MEAS_HIGH, 0x538F
        .set    ORIG_MEAS_LOW,  0x53B9
        .set    ORIG_MEAS_MAX,  0x53E3
        .set    ORIG_MEAS_MIN,  0x540D
        .set    ORIG_IMEAS_DC,  0x523D
        .set    ORIG_IMEAS_HIGH,0x5292
        .set    ORIG_IMEAS_LOW, 0x52BC
        .set    ORIG_IMEAS_MAX, 0x52E6
        .set    ORIG_IMEAS_MIN, 0x5310
        .set    ORIG_MTR_DC,    0x3194
        .set    ORIG_MTR_HIGH,  0x31B2
        .set    ORIG_MTR_LOW,   0x31C1
        .set    ORIG_MTR_MAX,   0x31D0
        .set    ORIG_MTR_MIN,   0x31DF

; ---- RAM variables (direct addresses, page DP = 0x88) ----------------------
        .set    VMAX,           0x0441   ; float: model maximum voltage
        .set    VSET,           0x1B10   ; float: programmed voltage (magnitude)
        .set    VTRIG,          0x1B11   ; magnitude when pending; idle recall may encode opposite sign
        .set    VMIN0,          0x1B59   ; float: 0.0, original minimum voltage
        .set    FP_VMINPTR,     0x1B61   ; front-panel VOLT object: pointer to min
        .set    OUTSTATE,       0x1B1F   ; bit 23 = programmed polarity (1 = REV)
        .set    POL_CLR_MASK,   0x1A07   ; 0xFF7FFFFF
        .set    POL_APPLIED,    0x1A0F   ; polarity the relays are switched to
        .set    TRIG_ARMED,     0x1CD8   ; 1 = trigger system initiated
        .set    VTRIG_PEND,     0x1CDA   ; !=0: VTRIG pending; bit2 = signed, bit1 = REV
        .set    BIG,            0x0672   ; float 1e20; |x| >= BIG is an error sentinel

        .set    PEND_NORM,      5        ; VTRIG_PEND: pending, signed, NORM
        .set    PEND_REV,       7        ; VTRIG_PEND: pending, signed, REV
        .set    VTAB_N,         4        ; entries in vtab

        .text
sv_start:

; -----------------------------------------------------------------------------
; int sv_volt_set(Param *p)                  SCPI  VOLTage[:LEVel][:IMMediate]
; -----------------------------------------------------------------------------
sv_volt_set:
        call    sv_auto
        cmpi    0,r0
        bne     vs_present
        br      ORIG_VOLT_SET           ; option absent: original, same stack
vs_present:
        push    ar3
        ldi     sp,ar3
        ldi     *-ar3(2),ar2
        call    sv_pval                 ; R0 = signed value (MIN/MAX = -/+Vmax)
        pushf   r0
        call    sv_apply
        subi    1,sp
        pop     ar3
        rets

; -----------------------------------------------------------------------------
; int sv_volt_q(Param *p, float *out)        SCPI  VOLTage?  [MIN|MAX]
; -----------------------------------------------------------------------------
sv_volt_q:
        call    sv_auto
        cmpi    0,r0
        bne     vq_present
        br      ORIG_VOLT_Q
vq_present:
        push    ar3
        ldi     sp,ar3
        ldi     *-ar3(2),ar2
        ldi     *ar2,r1
        cmpi    2,r1                    ; keyword?
        bne     vq_value
        call    sv_pval                 ; -Vmax / +Vmax
        b       vq_store
vq_value:
        call    sv_vset_signed          ; +/-VSET by programmed polarity
vq_store:
        ldi     *-ar3(3),ar2
        stf     r0,*ar2
        ldi     0,r0
        pop     ar3
        rets

; -----------------------------------------------------------------------------
; int sv_vtrig_set(Param *p)                 SCPI  VOLTage:TRIGgered
;   Present path re-implements FUN_6712 with a sign: VTRIG = |v| and
;   VTRIG_PEND = 5 (NORM) or 7 (REV). Original readers only test != 0.
; -----------------------------------------------------------------------------
sv_vtrig_set:
        call    sv_auto
        cmpi    0,r0
        bne     vt_present
        br      ORIG_VTRIG_SET
vt_present:
        push    ar3
        ldi     sp,ar3
        push    r4
        pushf   r6
        ldi     *-ar3(2),ar2
        call    sv_pval
        ldi     PEND_NORM,r4
        ldf     r0,r6
        bge     vt_mag
        ldi     PEND_REV,r4
        absf    r6,r6
vt_mag:
        ldf     @VMAX,r0                ; RANGE_CHECK(min = 0.0, |v|, max = Vmax)
        pushf   r0
        pushf   r6
        ldf     @VMIN0,r0
        pushf   r0
        call    RANGE_CHECK
        subi    3,sp
        cmpi    0,r0
        beq     vt_ok
        ldi     -31,r0
        b       vt_ret
vt_ok:
        call    IRQ_ENTER
        ldi     r0,r2                   ; saved IE
        stf     r6,@VTRIG
        sti     r4,@VTRIG_PEND
        push    r2
        call    IRQ_LEAVE
        subi    1,sp
        ldi     0,r0
vt_ret:
        popf    r6
        pop     r4
        pop     ar3
        rets

; -----------------------------------------------------------------------------
; int sv_vtrig_q(Param *p, float *out)       SCPI  VOLTage:TRIGgered?
;   Sign: pending signed value -> VTRIG_PEND bit 1, otherwise bit 23.
; -----------------------------------------------------------------------------
sv_vtrig_q:
        call    sv_auto
        cmpi    0,r0
        bne     tq_present
        br      ORIG_VTRIG_Q
tq_present:
        push    ar3
        ldi     sp,ar3
        ldi     *-ar3(2),ar2
        ldi     *ar2,r1
        cmpi    2,r1
        bne     tq_value
        call    sv_pval
        b       tq_store
tq_value:
        ldf     @VTRIG,r0
        ldi     @VTRIG_PEND,r1
        tstb    4,r1
        beq     tq_bit23
        lsh     -1,r1                   ; pending REV flag -> bit 0
        b       tq_sign
tq_bit23:
        ldi     @OUTSTATE,r1
        lsh     -23,r1                  ; programmed polarity -> bit 0
tq_sign:
        tstb    1,r1
        beq     tq_store
        negf    r0,r0
tq_store:
        ldi     *-ar3(3),ar2
        stf     r0,*ar2
        ldi     0,r0
        pop     ar3
        rets

; -----------------------------------------------------------------------------
; int sv_trigger(void)          replaces "CALL 0x77CD" at 0x731D, 0x7372, 0x77FA
;   If the trigger is armed and a signed VOLT:TRIG is pending, set the
;   programmed polarity and VSET together, then run the original FUN_77CD
;   (which copies VTRIG to VSET again, clears VTRIG_PEND and posts the
;   sequencer). VTRIG_PEND bit 2 is only ever set by sv_vtrig_set.
; -----------------------------------------------------------------------------
sv_trigger:
        ldi     @TRIG_ARMED,r0
        cmpi    1,r0
        bne     tr_go
        ldi     @VTRIG_PEND,r2
        tstb    4,r2
        beq     tr_go
        call    IRQ_ENTER               ; clobbers R0, ST
        ldi     r0,r3                   ; saved IE
        lsh     -1,r2
        and     1,r2
        lsh     23,r2                   ; REV -> bit 23
        ldi     @OUTSTATE,r1
        and     @POL_CLR_MASK,r1
        or      r2,r1
        sti     r1,@OUTSTATE
        ldf     @VTRIG,r0
        stf     r0,@VSET
        push    r3
        call    IRQ_LEAVE
        subi    1,sp
tr_go:
        br      TRIG_APPLY              ; returns to our caller

; -----------------------------------------------------------------------------
; MEASure:VOLTage DC, MAX, MIN, HIGH, LOW            int f(Param *p, float *out)
;   Gate: applied polarity (@0x1A0F) == 1 only after the sequencer switched the
;   relays to REV, which it only does when the option is present.
;   REV: call the mirrored original (MAX<->MIN, HIGH<->LOW) and negate.
; -----------------------------------------------------------------------------
sv_meas_dc:
        ldi     ORIG_MEAS_DC,r1
        ldi     ORIG_MEAS_DC,r2
        b       sv_meas_common
sv_meas_max:
        ldi     ORIG_MEAS_MAX,r1
        ldi     ORIG_MEAS_MIN,r2
        b       sv_meas_common
sv_meas_min:
        ldi     ORIG_MEAS_MIN,r1
        ldi     ORIG_MEAS_MAX,r2
        b       sv_meas_common
sv_meas_high:
        ldi     ORIG_MEAS_HIGH,r1
        ldi     ORIG_MEAS_LOW,r2
        b       sv_meas_common
sv_meas_low:
        ldi     ORIG_MEAS_LOW,r1
        ldi     ORIG_MEAS_HIGH,r2
        b       sv_meas_common
; MEASure:CURRent DC, MAX, MIN, HIGH, LOW: same frame, same treatment.
sv_imeas_dc:
        ldi     ORIG_IMEAS_DC,r1
        ldi     ORIG_IMEAS_DC,r2
        b       sv_meas_common
sv_imeas_max:
        ldi     ORIG_IMEAS_MAX,r1
        ldi     ORIG_IMEAS_MIN,r2
        b       sv_meas_common
sv_imeas_min:
        ldi     ORIG_IMEAS_MIN,r1
        ldi     ORIG_IMEAS_MAX,r2
        b       sv_meas_common
sv_imeas_high:
        ldi     ORIG_IMEAS_HIGH,r1
        ldi     ORIG_IMEAS_LOW,r2
        b       sv_meas_common
sv_imeas_low:
        ldi     ORIG_IMEAS_LOW,r1
        ldi     ORIG_IMEAS_HIGH,r2
sv_meas_common:                         ; R1 = original, R2 = mirrored original
        call    sv_pref                 ; manual mode: stock handler
        beq     mc_stock
        ldi     @POL_APPLIED,r0
        cmpi    1,r0
        beq     mc_rev
mc_stock:
        bu      r1                      ; NORM: original, same stack
mc_rev:
        push    ar3
        ldi     sp,ar3
        ldi     *-ar3(3),r0
        push    r0                      ; out
        ldi     *-ar3(2),r0
        push    r0                      ; p
        callu   r2
        subi    2,sp
        cmpi    0,r0
        bne     mc_ret                  ; error: leave *out alone
        ldi     *-ar3(3),ar2
        ldf     *ar2,r1
        absf    r1,r2
        cmpf    @BIG,r2
        bge     mc_ret                  ; 9.91e37 "no data" sentinel: keep
        negf    r1,r1
        stf     r1,*ar2
mc_ret:
        pop     ar3                     ; R0 = original status
        rets

; -----------------------------------------------------------------------------
; Front-panel meter voltage getters                       float f(float *out)
;   Same gating and mirroring; R0 returns the stored value as the originals do.
; -----------------------------------------------------------------------------
sv_mtr_dc:
        ldi     ORIG_MTR_DC,r1
        ldi     ORIG_MTR_DC,r2
        b       sv_mtr_common
sv_mtr_max:
        ldi     ORIG_MTR_MAX,r1
        ldi     ORIG_MTR_MIN,r2
        b       sv_mtr_common
sv_mtr_min:
        ldi     ORIG_MTR_MIN,r1
        ldi     ORIG_MTR_MAX,r2
        b       sv_mtr_common
sv_mtr_high:
        ldi     ORIG_MTR_HIGH,r1
        ldi     ORIG_MTR_LOW,r2
        b       sv_mtr_common
sv_mtr_low:
        ldi     ORIG_MTR_LOW,r1
        ldi     ORIG_MTR_HIGH,r2
sv_mtr_common:
        call    sv_pref                 ; manual mode: stock getter
        beq     tc_stock
        ldi     @POL_APPLIED,r0
        cmpi    1,r0
        beq     tc_rev
tc_stock:
        bu      r1
tc_rev:
        push    ar3
        ldi     sp,ar3
        ldi     *-ar3(2),r0
        push    r0                      ; out
        callu   r2
        subi    1,sp
        ldi     *-ar3(2),ar2
        ldf     *ar2,r0
        absf    r0,r1
        cmpf    @BIG,r1
        bge     tc_ret
        negf    r0,r0
        stf     r0,*ar2
tc_ret:
        pop     ar3
        rets

; -----------------------------------------------------------------------------
; Front-panel VOLT object (.cinit RAM 0x881B5F): getter / setter
; -----------------------------------------------------------------------------
; float sv_fp_get(float *out)
;   Present: min pointer -> &-Vmax (so arrows/knob may cross zero), *out = +/-VSET.
;   Absent : min pointer -> 0x881B59 (its .cinit value), then original getter.
sv_fp_get:
        call    sv_auto
        cmpi    0,r0
        bne     fg_present
        ldi     0x88,r0
        lsh     16,r0
        or      VMIN0,r0
        sti     r0,@FP_VMINPTR
        br      ORIG_FP_GET
fg_present:
        push    ar3
        ldi     sp,ar3
        call    sv_minptr
        sti     r0,@FP_VMINPTR
        call    sv_vset_signed
        ldi     *-ar3(2),ar0
        stf     r0,*ar0
        pop     ar3
        rets

; int sv_fp_set(float v)        keypad Enter, arrows, knob (FUN_4838, FUN_6035)
sv_fp_set:
        ldi     @ACTIVE,r0
        bne     vl_enter_volt
sv_fp_program:
        call    sv_auto
        cmpi    0,r0
        bne     sv_apply                ; same frame shape: f(float v)
        br      ORIG_FP_SET

; -----------------------------------------------------------------------------
; int sv_apply(float v)            common signed setter (SCPI VOLT, front panel)
;   1. pol = v < 0, mag = |v|
;   2. RANGE_CHECK(0.0, mag, Vmax) else return -31 (nothing changed)
;   3. with interrupts masked: bit 23 of OUTSTATE = pol, VSET = mag
;   4. return VOLT_SETTER(mag)   (stores VSET again, updates VTRIG if not
;      pending, posts the sequencer, which zeroes, switches and re-applies)
; -----------------------------------------------------------------------------
sv_apply:
        push    ar3
        ldi     sp,ar3
        push    r4
        pushf   r6
        ldi     0,r4
        ldf     *-ar3(2),r6
        bge     ap_mag
        ldi     1,r4
        absf    r6,r6
ap_mag:
        ldf     @VMAX,r0
        pushf   r0
        pushf   r6
        ldf     @VMIN0,r0
        pushf   r0
        call    RANGE_CHECK
        subi    3,sp
        cmpi    0,r0
        beq     ap_ok
        ldi     -31,r0
        b       ap_ret
ap_ok:
        call    IRQ_ENTER
        ldi     r0,r2                   ; saved IE
        ldi     r4,r0
        lsh     23,r0
        ldi     @OUTSTATE,r1
        and     @POL_CLR_MASK,r1
        or      r0,r1
        sti     r1,@OUTSTATE
        stf     r6,@VSET
        push    r2
        call    IRQ_LEAVE
        subi    1,sp
        pushf   r6
        call    VOLT_SETTER
        subi    1,sp
ap_ret:
        popf    r6
        pop     r4
        pop     ar3
        rets

; -----------------------------------------------------------------------------
; Leaf helpers
; -----------------------------------------------------------------------------
; R0 = sv_pval(AR2 = Param *p): keyword MAX -> +Vmax, MIN -> -Vmax, else value
;   clobbers R0, R1
sv_pval:
        ldi     *ar2,r1
        cmpi    2,r1
        beq     pv_kw
        ldf     *+ar2(1),r0
        rets
pv_kw:
        ldf     @VMAX,r0
        ldi     *+ar2(1),r1             ; != 0 -> MAX
        bne     pv_ret
        negf    r0,r0
pv_ret:
        rets

; R0 = VSET, negated when the programmed polarity is REV; clobbers R0, R1
sv_vset_signed:
        ldf     @VSET,r0
        ldi     @OUTSTATE,r1
        lsh     -23,r1
        tstb    1,r1
        beq     vg_ret
        negf    r0,r0
vg_ret:
        rets

; R0 = address of -Vmax for this model (ROM vtab), or 0x881B59 (0.0) if the
; model's Vmax is not in vtab; clobbers R0, R1, R2, AR0
sv_minptr:
        ldi     0,r0
        or      #vtab,r0
        ldi     r0,ar0
        ldi     @VMAX,r1                ; raw float bits
        ldi     VTAB_N,r2
mp_loop:
        cmpi    *ar0,r1
        beq     mp_hit
        addi    2,ar0
        subi    1,r2
        bne     mp_loop
        ldi     0x88,r0
        lsh     16,r0
        or      VMIN0,r0
        rets
mp_hit:
        ldi     ar0,r0
        addi    1,r0
        rets

; AR0=slot, AR1=live record, AR4=slot. Copy atomically with the pending
; flags. Only in an idle/saved record, negative VTRIG means "opposite to
; bit 23". Legacy records (nonnegative) need no conversion. A newly staged
; request always overwrites VTRIG before making it pending.
sv_save_record:
        call    IRQ_ENTER
        push    r0
        ldi     16,r2
sr_copy:
        ldi     *ar1++(1),r1
        sti     r1,*ar0++(1)
        subi    1,r2
        bne     sr_copy
        ldi     @VTRIG_PEND,r1
        tstb    4,r1
        beq     sr_done
        lsh     -1,r1
        ldi     *+ar4(15),r2
        lsh     -23,r2
        xor     r2,r1
        tstb    1,r1
        beq     sr_done
        ldf     *+ar4(1),r1
        negf    r1,r1
        stf     r1,*+ar4(1)
sr_done:
        call    IRQ_LEAVE
        subi    1,sp
        br      0x620e                  ; stock NVRAM write and checksum

sv_recall_idle:
        ldf     @VTRIG,r0
        bge     ri_done
        call    sv_auto
        cmpi    0,r0
        bne     ri_done
        call    IRQ_ENTER
        push    r0
        ldf     @VTRIG,r0
        absf    r0,r0
        stf     r0,@VTRIG
        call    IRQ_LEAVE
        subi    1,sp
ri_done:
        ldi     @ACTIVE,r1
        beq     ri_resume
        call    vl_recall
ri_resume:
        ldi     @OUTSTATE,r1            ; displaced instruction
        rets

vl_reset:
        call    vl_clear
        ldi     0,r0
        rets

        .set    TICKS,0x1d71
        .set    ANN_LAST,0x65e
        .set    EDIT,0x61e
        .set    ENTER_RET,0x4853
        .set    PROT_LEV,0x32c3
        .set    PROT_STAT,0x32c7
        .set    VOLT_FMT,0xc652
        .include "panel_limits.inc"
        .include "relay_mode.inc"

; {+Vmax, -Vmax} pairs in TMS320C3x single precision; checked by build_a0204.py
vtab:
        .word   0x0423cccd, 0x04dc3333  ; +/-20.475 V  (6632B)
        .word   0x03030a3d, 0x03fcf5c3  ; +/-8.190 V   (6631B)
        .word   0x054cc083, 0x05b33f7d  ; +/-51.188 V  (6633B)
        .word   0x064cc28f, 0x06b33d71  ; +/-102.38 V  (6634B)
        .include "panel_menu.inc"
sv_end:
