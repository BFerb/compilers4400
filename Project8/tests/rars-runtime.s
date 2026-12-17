# RV32 cooperative runtime for RARS. Execution begins at _start.
.data
.align 2
# Each thread record contains next, previous, and saved stack pointer.
_rt_main:    .word _rt_main, _rt_main, 0
_rt_current: .word _rt_main
_rt_free:    .word 0

.text
_start:
    andi sp, sp, -16
    li a0, 0
    li a1, 0
    call _new
    mv a1, a0
    li a0, 0
    call main
    j _rt_finished

# a0 = payload words, a1 = vtable pointer or array length.
# Relative to the returned payload: owner at -12, lock depth at -8, header at -4.
_new:
    bltz a0, _BADSUB
    li t0, 0x1ffffffc
    bgtu a0, t0, _BADSUB
    mv t0, a0
    addi a0, a0, 3
    slli a0, a0, 2
    li a7, 9
    ecall
    sw zero, 0(a0)
    sw zero, 4(a0)
    sw a1, 8(a0)
    addi a0, a0, 12
    mv t1, a0
_zero_words:
    beqz t0, _new_done
    sw zero, 0(t1)
    addi t1, t1, 4
    addi t0, t0, -1
    j _zero_words
_new_done:
    ret

# Insert at the back of the runnable ring. Each worker gets a private 64 KiB stack.
_threadCreate:
    beqz a0, _BADPTR
    mv t4, a0
    la t1, _rt_free
    lw t0, 0(t1)
    bnez t0, _rt_reuse
    li a0, 65568
    li a7, 9
    ecall
    mv t0, a0
    j _rt_init
_rt_reuse:
    lw t2, 0(t0)
    sw t2, 0(t1)
_rt_init:
    li t1, 65568
    add t1, t1, t0
    andi t1, t1, -16
    addi t1, t1, -64
    sw t1, 8(t0)
    la t2, _rt_run
    sw t2, 0(t1)
    sw t4, 8(t1)
    lw t2, _rt_current
    lw t3, 4(t2)
    sw t2, 0(t0)
    sw t3, 4(t0)
    sw t0, 0(t3)
    sw t0, 4(t2)
    ret
_rt_run:
    mv a0, s1
    lw t0, -4(a0)
    lw t0, -4(t0)
    jalr t0
    j _rt_finished
_rt_empty_run:
    ret

# Switch at a call boundary. The ABI permits clobbering caller-saved registers.
_yield:
    lw t0, _rt_current
    lw t1, 0(t0)
    beq t0, t1, _rt_no_switch
    addi sp, sp, -64
    sw ra, 0(sp)
    sw s0, 4(sp)
    sw s1, 8(sp)
    sw s2, 12(sp)
    sw s3, 16(sp)
    sw s4, 20(sp)
    sw s5, 24(sp)
    sw s6, 28(sp)
    sw s7, 32(sp)
    sw s8, 36(sp)
    sw s9, 40(sp)
    sw s10, 44(sp)
    sw s11, 48(sp)
    sw sp, 8(t0)
_rt_resume:
    la t2, _rt_current
    sw t1, 0(t2)
    lw sp, 8(t1)
    lw ra, 0(sp)
    lw s0, 4(sp)
    lw s1, 8(sp)
    lw s2, 12(sp)
    lw s3, 16(sp)
    lw s4, 20(sp)
    lw s5, 24(sp)
    lw s6, 28(sp)
    lw s7, 32(sp)
    lw s8, 36(sp)
    lw s9, 40(sp)
    lw s10, 44(sp)
    lw s11, 48(sp)
    addi sp, sp, 64
_rt_no_switch:
    ret
_rt_finished:
    lw t0, _rt_current
    lw t1, 0(t0)
    beq t0, t1, _rt_exit
    lw t2, 4(t0)
    sw t2, 4(t1)
    sw t1, 0(t2)
    la t2, _rt_main
    beq t0, t2, _rt_resume
    la t2, _rt_free
    lw t3, 0(t2)
    sw t3, 0(t0)
    sw t0, 0(t2)
    j _rt_resume
_rt_exit:
    li a7, 10
    ecall

# A method may re-enter a monitor it already owns.
_rt_enter:
    lw t0, -12(a0)
    lw t1, _rt_current
    beqz t0, _rt_acquire
    beq t0, t1, _rt_acquire
    addi sp, sp, -16
    sw ra, 0(sp)
    sw a0, 4(sp)
    call _yield
    lw ra, 0(sp)
    lw a0, 4(sp)
    addi sp, sp, 16
    j _rt_enter
_rt_acquire:
    sw t1, -12(a0)
    lw t0, -8(a0)
    addi t0, t0, 1
    sw t0, -8(a0)
    ret
_rt_leave:
    lw t0, -8(a0)
    addi t0, t0, -1
    sw t0, -8(a0)
    bnez t0, _rt_still_owned
    sw zero, -12(a0)
_rt_still_owned:
    ret

# Wait in milliseconds while allowing other runnable threads to progress.
_sleep:
    blez a0, _yield
    addi sp, sp, -16
    sw ra, 0(sp)
    sw a0, 4(sp)
    li a7, 30
    ecall
    sw a0, 8(sp)
_rt_wait:
    call _yield
    li a7, 30
    ecall
    lw t0, 8(sp)
    sub t0, a0, t0
    lw t1, 4(sp)
    bltu t0, t1, _rt_wait
    lw ra, 0(sp)
    addi sp, sp, 16
    ret

_print:
    li a7, 4
    ecall
    ret
_printint:
    li a7, 1
    ecall
_println:
    li a0, 10
    li a7, 11
    ecall
    ret
_readint:
    li a7, 5
    ecall
    ret
_BADPTR:
    li a0, 2
    j _runtime_error
_BADSUB:
    li a0, 3
_runtime_error:
    li a7, 93
    ecall
