; =============================================================================
; signed_voltage.s : HP/Agilent/Keysight 66332A firmware A.01.03 -> A.02.03
;
; Feature: OUTP:REL:POL accepts NORM, REV and AUTO (also the front-panel RELAY
; polarity item). AUTO is persisted in CONFIG bit AUTO_BIT (relay_mode.inc) and
; queries as AUTO_NORM / AUTO_REV. Only in AUTO, with Relay Option 760 fitted,
; the sign of the programmed voltage selects the output relay polarity.
;     v <  0  -> polarity REV  (bit 23 of @0x1AE6 = 1), magnitude |v| programmed
;     v >= 0  -> polarity NORM (bit 23 of @0x1AE6 = 0)
; In manual mode (NORM/REV, the default) and without the option, voltage
; programming, readings and the panel use the stock unsigned behavior.
; In AUTO, scalar voltage and current readings and the panel meter are negated
; while the relays are applied in REV, so they report terminal polarity.
;
; Target : TMS320C32, GNU binutils tic4x-coff (as -mcpu=32), linked at 0xD400
;          (erased ROM 0xD3F1..0xFFFF). Built and spliced by build_a0203.py,
;          which also patches the hook words listed below.
;
; Conventions (from the original compiler output):
;   * word addressing; DP = 0x88 everywhere, so "@0xNNNN" is RAM 0x88NNNN
;   * arguments pushed right to left, caller pops; after "push ar3 / ldi sp,ar3"
;     *-ar3(1) = return address, *-ar3(2) = arg1, *-ar3(3) = arg2
;   * result in R0; R4/R5 (integer) and R6/R7 (float), AR3..AR7 callee-saved
;   * SCPI handler errors: -31 (0xFFFFFFE1) = "data out of range" (-222)
;
; Hooks (old word -> new target), all patched by build_a0203.py:
;   0x1DAD  0x667A  SCPI VOLT            -> sv_volt_set
;   0x1DB0  0x668D  SCPI VOLT?           -> sv_volt_q
;   0x1D8F  0x66A1  SCPI VOLT:TRIG       -> sv_vtrig_set
;   0x1D92  0x66C2  SCPI VOLT:TRIG?      -> sv_vtrig_q
;   0x72AE/0x7306/0x77C2  CALL 0x7795    -> CALL sv_trigger
;   0x5398/543C/5465/53EA/5413: successful voltage acquisition -> signed statistic
;   0x52A0/5344/536D/52F2/531B: successful current acquisition -> signed statistic
;   0x5613/5D5E: SCPI buffer publication / applied relay change
;   0x619C/6159: snapshot saved state / finish restoring it
;   0xBF97  0x678F  .cinit front-panel VOLT getter  -> sv_fp_get
;   0xBF98  0x6799  .cinit front-panel VOLT setter  -> sv_fp_set
;   0x1F94  0x5921  SCPI OUTP:REL:POL    -> sv_pol_set
;   0x1F97  0x592D  SCPI OUTP:REL:POL?   -> sv_pol_q
;   0x1F90  0x880103 its response table  -> pol_qdesc
;   0xB959/0xB95A .cinit choice table @0x880103 -> pol_sstr / pol_vals
;   0xBECE  0x5AF6  .cinit panel RELAY polarity getter -> sv_pol_mget
;   0xBECF  0x5B07  .cinit panel RELAY polarity setter -> sv_pol_apply
;   0x0A7E/0x0A83  CALL 0x5B14 (COMP POL) -> CALL sv_pol_apply
;   0xBC9A  0x316D  .cinit meter V getter           -> sv_mtr_dc
;   0xBCA4  0x31A9  .cinit meter V MAX getter       -> sv_mtr_max
;   0xBCAE  0x31B8  .cinit meter V MIN getter       -> sv_mtr_min
;   0xBCB8  0x318B  .cinit meter V HIGH getter      -> sv_mtr_high
;   0xBCC2  0x319A  .cinit meter V LOW getter       -> sv_mtr_low
;   0xBC9B  0x316D  .cinit meter I getter           -> sv_mtr_dc
;   0xBC9F  0x31A9  .cinit meter I MAX getter       -> sv_mtr_max
;   0xBCA9  0x31B8  .cinit meter I MIN getter       -> sv_mtr_min
;   0xBCB3  0x318B  .cinit meter I HIGH getter      -> sv_mtr_high
;   0xBCBD  0x319A  .cinit meter I LOW getter       -> sv_mtr_low
; Voltage and current share these getters and statistics; only the acquired
; channel differs, so one set of wrappers serves both.
; =============================================================================

; ---- original ROM routines --------------------------------------------------
        .set    OPT760_PRESENT, 0x3ff9   ; int f(void): 1 = Relay Option 760 fitted
        .set    RANGE_CHECK,    0x5015   ; int f(min, v, max): 0 = in range
        .set    VOLT_SETTER,    0x6799   ; int f(float v): store VSET, post sequencer
        .set    TRIG_APPLY,     0x7795   ; int f(void): apply pending TRIG values
        .set    IRQ_ENTER,      0x87ff2b ; R0 = IE; IE = @0x1D2E  (TRAPU 0 / RETIU)
        .set    IRQ_LEAVE,      0x8ec1   ; IE = arg1                (clobbers AR0)
        .set    POL_SET,        0x5b14   ; int f(int rev): stock programmed-polarity setter
        .set    NV_LOCK,        0x9b0f   ; f(4, 0): take the NVRAM lock
        .set    NV_UNLOCK,      0x9b45   ; f(4): release it
        .set    NV_WRITE,       0x2b10   ; f(word, ptr, count): write EEPROM words
        .set    NV_CHECKSUM,    0x2b77   ; f(word): rewrite that section's checksum
        .set    STR_NORM,       0x0fe7   ; keyword "NORM"
        .set    STR_REV,        0x0fde   ; keyword "REV" / "REVERSE"
        .set    CONFIG_WORD,    0x3e     ; EEPROM word of the CONFIG flags
        .set    CONFIG_FLAGS,   0x0422   ; its RAM mirror (bits 0..9 stock)

        .set    ORIG_VOLT_SET,  0x667a
        .set    ORIG_VOLT_Q,    0x668d
        .set    ORIG_VTRIG_SET, 0x66a1
        .set    ORIG_VTRIG_Q,   0x66c2
        .set    ORIG_FP_GET,    0x678f
        .set    ORIG_FP_SET,    0x6799
        .set    ORIG_MTR_DC,    0x316d
        .set    ORIG_MTR_HIGH,  0x318b
        .set    ORIG_MTR_LOW,   0x319a
        .set    ORIG_MTR_MAX,   0x31a9
        .set    ORIG_MTR_MIN,   0x31b8

; ---- RAM variables (direct addresses, page DP = 0x88) ----------------------
        .set    VMAX,           0x03fd   ; float: model maximum voltage
        .set    VSET,           0x1ad7   ; float: programmed voltage (magnitude)
        .set    VTRIG,          0x1ad8   ; magnitude when pending; idle recall may encode opposite sign
        .set    VMIN0,          0x1b20   ; float: 0.0, original minimum voltage
        .set    FP_VMINPTR,     0x1b28   ; front-panel VOLT object: pointer to min
        .set    OUTSTATE,       0x1ae6   ; bit 23 = programmed polarity (1 = REV)
        .set    POL_CLR_MASK,   0x19ce   ; 0xFF7FFFFF
        .set    POL_APPLIED,    0x19d6   ; polarity the relays are switched to
        .set    TRIG_ARMED,     0x1c9f   ; 1 = trigger system initiated
        .set    VTRIG_PEND,     0x1ca1   ; !=0: VTRIG pending; bit2 = signed, bit1 = REV
        .set    BIG,            0x063f   ; float 1e20; |x| >= BIG is an error sentinel
        .set    ACQ_POL,        0x198c   ; former DC statistic constant (0x5093); both DC handlers are hooked
        .set    SCPI_BUFFER,    0x198d   ; pointer to the SCPI acquisition descriptor
        .set    ISR_BUFFER,     0x07c7   ; descriptor currently serviced by timer 1

        .set    PEND_NORM,      5        ; VTRIG_PEND: pending, signed, NORM
        .set    PEND_REV,       7        ; VTRIG_PEND: pending, signed, REV
        .set    VTAB_N,         3        ; entries in vtab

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
;   Present path re-implements FUN_66A1 with a sign: VTRIG = |v| and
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
; int sv_trigger(void)          replaces "CALL 0x7795" at 0x72AE, 0x7306, 0x77C2
;   If the trigger is armed and a signed VOLT:TRIG is pending, set the
;   programmed polarity and VSET together, then run the original FUN_7795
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
; Publish the polarity with the SCPI descriptor, before the ISR can sample it.
; The panel uses a separate descriptor and does not replace this tag.
; -----------------------------------------------------------------------------
; Manual mode tags the acquisition 3 (untagged): AUTO fetches reject it.
sv_acq_open:
        call    IRQ_ENTER
        push    r0
        ldi     3,r1
        call    sv_pref
        beq     ao_store
        ldi     @POL_APPLIED,r1
ao_store:
        sti     r1,@ACQ_POL
        sti     ar2,@ISR_BUFFER
        call    IRQ_LEAVE
        subi    1,sp
        rets

sv_relay_applied:
        ldi     r0,r2
        call    IRQ_ENTER
        push    r0
        cmpi    @POL_APPLIED,r2
        beq     ra_store
        ldi     @ISR_BUFFER,r1
        cmpi    @SCPI_BUFFER,r1
        bne     ra_store
        ldi     r1,ar0
        ldi     *ar0,r1                 ; idle=0, completed=1, active=2..4
        cmpi    1,r1
        ble     ra_store
        ldi     2,r1
        sti     r1,@ACQ_POL             ; sticky until the next SCPI acquisition
ra_store:
        sti     r2,@POL_APPLIED
        call    IRQ_LEAVE
        subi    1,sp
        ldi     r2,r0
        rets

; Enter only after the stock handler has checked the model and waited for
; acquisition. AR4 is its output pointer; all ten stock frames (voltage and
; current DC/MAX/MIN/HIGH/LOW) are identical.
sv_meas_dc:
        ldi     0x5093,r1
        ldi     0x5093,r2
        b       sv_meas_common
sv_meas_max:
        ldi     @0x1992,r1
        ldi     @0x1993,r2
        b       sv_meas_common
sv_meas_min:
        ldi     @0x1993,r1
        ldi     @0x1992,r2
        b       sv_meas_common
sv_meas_high:
        ldi     @0x1990,r1
        ldi     @0x1991,r2
        b       sv_meas_common
sv_meas_low:
        ldi     @0x1991,r1
        ldi     @0x1990,r2
; Manual mode: stock statistic, no sign, tag ignored. AUTO: tag 0/1 = polarity
; of the whole acquisition; 2 (relays moved) or 3 (manual) cannot be signed.
sv_meas_common:
        ldi     0,r3
        call    sv_pref
        beq     mc_aggregate
        ldi     @ACQ_POL,r0
        cmpi    1,r0
        bgt     mc_reject
        ldieq   r2,r1
        ldi     r0,r3
mc_aggregate:
        push    r3
        push    r1
        ldi     @SCPI_BUFFER,r1
        push    r1
        call    0x5238                  ; stock aggregation over the completed buffer
        subi    2,sp
        pop     r3
        cmpi    1,r3
        bne     mc_store
        absf    r0,r1
        cmpf    @BIG,r1
        bge     mc_store
        negf    r0,r0
mc_store:
        stf     r0,*ar4
        ldi     0,r0
        br      0x53a9
mc_reject:
        ldi     0x57,r0                 ; stock "fetch incompatible with last acquisition"
        br      0x53a9                  ; stock frame teardown; no output written

; -----------------------------------------------------------------------------
; Front-panel meter voltage and current getters           float f(float *out)
;   Use live applied polarity, not the SCPI acquisition tag.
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
; Front-panel VOLT object (.cinit RAM 0x881B26): getter / setter
; -----------------------------------------------------------------------------
; float sv_fp_get(float *out)
;   Present: min pointer -> &-Vmax (so arrows/knob may cross zero), *out = +/-VSET.
;   Absent : min pointer -> 0x881B20 (its .cinit value), then original getter.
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

; int sv_fp_set(float v)        keypad Enter, arrows, knob (FUN_488A, FUN_5FCB)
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

; R0 = address of -Vmax for this model (ROM vtab), or 0x881B20 (0.0) if the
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
        br      0x61a1                  ; stock NVRAM write and checksum

; Recall already aborted the trigger before copying the record. A marked
; record recalled in manual mode or without the option must query unsigned.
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
        ldi     @0x421,r0
        rets

        .set    TICKS,0x1d36
        .set    ANN_LAST,0x62b
        .set    EDIT,0x5eb
        .set    ENTER_RET,0x48a5
        .set    PROT_LEV,0x3325
        .set    PROT_STAT,0x3329
        .set    VOLT_FMT,0xc5fa
        .include "panel_limits.inc"
        .include "relay_mode.inc"

; {+Vmax, -Vmax} pairs in TMS320C3x single precision; checked by build_a0203.py
vtab:
        .word   0x0423cccd, 0x04dc3333  ;  20.475 / -20.475  66312A/66332A/66308
        .word   0x0375b22d, 0x038a4dd3  ;  15.356 / -15.356  66311
        .word   0x0323ced9, 0x03dc3127  ;  10.238 / -10.238  6611
        .include "panel_menu.inc"
sv_end:
