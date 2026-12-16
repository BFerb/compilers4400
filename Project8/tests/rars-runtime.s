# Single-threaded RV32 test runtime. Place this file before the emitted assembly.
.text
_start:
    # MiniJava's synthetic receiver and empty String[] main argument.
    li a0, 0
    li a1, 0
    call _new
    mv a1, a0
    li a0, 0
    call main
    li a7, 10
    ecall

# a0 = number of payload words, a1 = vtable pointer or array length.
_new:
    bltz a0, _BADSUB
    li t0, 0x1ffffffe
    bgtu a0, t0, _BADSUB
    mv t0, a0
    addi a0, a0, 1
    slli a0, a0, 2
    li a7, 9
    ecall
    sw a1, 0(a0)
    addi a0, a0, 4
    mv t1, a0
_zero_words:
    beqz t0, _new_done
    sw zero, 0(t1)
    addi t1, t1, 4
    addi t0, t0, -1
    j _zero_words
_new_done:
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
