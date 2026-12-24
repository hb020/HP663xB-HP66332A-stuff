; Shared C32 code: persistent relay polarity mode (OUTP:REL:POL NORM|REV|AUTO).
; The enclosing model source supplies the stock addresses.
;
; AUTO_BIT is the bit of the CONFIG flag word (EEPROM word CONFIG_WORD, RAM
; mirror @CONFIG_FLAGS) that stores the AUTO preference. It is the only place
; the bit number is defined in firmware; every access below derives its mask
; by shifting, so any bit 0..31 assembles. The A.02.03 emulator reads the
; value from this line; getnvram.py RELAY_AUTO_BIT must match it (checked by
; test_getcal.py). Bits 0..9 have stock meanings; bits 10..31 have no
; stock use found (CALIBRATION_EXPORT.md).
        .set    AUTO_BIT, 10

; R0 = stored AUTO preference (0/1), flags set from R0. Clobbers R0 only.
sv_pref:
        ldi     @CONFIG_FLAGS,r0
        lsh     -AUTO_BIT,r0
        and     1,r0
        rets

; R0 != 0 only when AUTO is selected and Relay Option 760 is fitted.
; Clobbers R0 plus whatever OPT760_PRESENT clobbers.
sv_auto:
        call    sv_pref
        beq     au_ret
        call    OPT760_PRESENT
        cmpi    0,r0
au_ret:
        rets

; int sv_pol_set(Param *p)       SCPI OUTP:REL:POL, p[1] = 0 NORM, 1 REV, 2 AUTO
sv_pol_set:
        ldi     sp,ar0
        ldi     *-ar0(1),ar0
        ldi     *+ar0(1),r0
        push    r0
        call    sv_pol_apply
        subi    1,sp
        rets

; int sv_pol_apply(int sel)      0 NORM, 1 REV, 2 AUTO
;   Front-panel RELAY polarity setter (index = sel) and, with sel 0/1, the COMP
;   POL command. NORM/REV select manual mode, then call the stock polarity
;   setter. AUTO keeps the programmed polarity and does not post the sequencer.
sv_pol_apply:
        push    ar3
        ldi     sp,ar3
        call    OPT760_PRESENT
        cmpi    0,r0
        bne     pa_present
        ldi     -0x23,r0                ; stock "Hardware missing"
        b       pa_ret
pa_present:
        ldi     0,r0
        ldi     *-ar3(2),r1
        cmpi    2,r1
        ldieq   1,r0
        push    r0
        call    sv_set_mode
        subi    1,sp
        ldi     *-ar3(2),r0
        cmpi    2,r0
        beq     pa_ok
        push    r0
        call    POL_SET
        subi    1,sp
        b       pa_ret
pa_ok:
        ldi     0,r0
pa_ret:
        pop     ar3
        rets

; int sv_pol_q(Param *p, int *out)    SCPI OUTP:REL:POL?
;   *out = programmed polarity (bit 23) + 2 * AUTO preference, formatted by
;   pol_qdesc as NORM, REV, AUTO_NORM or AUTO_REV.
sv_pol_q:
        push    ar3
        ldi     sp,ar3
        call    OPT760_PRESENT
        cmpi    0,r0
        bne     pq_present
        ldi     -0x23,r0
        b       pq_ret
pq_present:
        call    sv_pref
        lsh     1,r0
        ldi     @OUTSTATE,r1
        lsh     -23,r1
        and     1,r1
        or      r1,r0
        ldi     *-ar3(3),ar0
        sti     r0,*ar0
        ldi     0,r0
pq_ret:
        pop     ar3
        rets

; int sv_pol_mget(int *out)      front-panel RELAY polarity item: choice index
sv_pol_mget:
        call    sv_pref
        ldi     @OUTSTATE,r1
        lsh     -23,r1
        and     1,r1
        cmpi    0,r0
        ldine   2,r1
        ldi     sp,ar0
        ldi     *-ar0(1),ar0
        sti     r1,*ar0
        ldi     r1,r0
        rets

; int sv_set_mode(int auto)      persist the preference; caller checked the option.
;   Unchanged: no EEPROM write and no side effects. Otherwise update the CONFIG
;   word under the stock NVRAM lock with the stock pair write and section
;   checksum (as COMP RLYPON does), clear both panel voltage limits, and when
;   leaving AUTO turn signed trigger metadata back into stock magnitudes.
;   The stock EEPROM writer reports no status, so neither can this routine.
sv_set_mode:
        push    ar3
        ldi     sp,ar3
        push    r4
        ldi     *-ar3(2),r4
        call    sv_pref
        cmpi    r4,r0
        beq     sm_done
        ldi     0,r0
        push    r0
        ldi     4,r0
        push    r0
        call    NV_LOCK
        subi    2,sp
        ldi     1,r1
        lsh     AUTO_BIT,r1
        ldi     @CONFIG_FLAGS,r0
        andn    r1,r0
        cmpi    0,r4
        beq     sm_store
        or      r1,r0
sm_store:
        sti     r0,@CONFIG_FLAGS
        ldi     2,r0
        push    r0
        ldi     0x88,r0
        lsh     16,r0
        or      CONFIG_FLAGS-1,r0
        push    r0
        ldi     CONFIG_WORD-1,r0
        push    r0
        call    NV_WRITE
        subi    3,sp
        ldi     CONFIG_WORD-1,r0
        push    r0
        call    NV_CHECKSUM
        subi    1,sp
        ldi     4,r0
        push    r0
        call    NV_UNLOCK
        subi    1,sp
        call    vl_clear
        cmpi    0,r4
        bne     sm_done
        call    IRQ_ENTER
        push    r0
        ldi     @VTRIG_PEND,r1
        tstb    4,r1
        beq     sm_idle
        ldi     1,r1                    ; stock pending magnitude
        sti     r1,@VTRIG_PEND
sm_idle:
        ldf     @VTRIG,r0               ; drop a recalled opposite-sign marker
        absf    r0,r0
        stf     r0,@VTRIG
        call    IRQ_LEAVE
        subi    1,sp
sm_done:
        ldi     0,r0
        pop     r4
        pop     ar3
        rets
