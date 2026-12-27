# Lab 4. Lisp translator and processor model

- [Programming language](#programming-language)
- [Memory organization](#memory-organization)
- [Instruction set](#instruction-set)
- [Translator](#translator)
- [Processor model](#processor-model)
- [Testing](#testing)

---

- Full name: Avendaño Carlos Manuel
- Group: P3217
- Variant: `lisp | risc | neum | mc | stream | mem | pstr | vector | alg2`
- The complication (`vector`) is not implemented.

## Programming language

Syntax (EBNF):

```ebnf
<program>    ::= <top-form>*
<top-form>   ::= <defun> | <expr>

<defun>      ::= "(" "defun" <name> "(" <name>* ")" <expr> ")"

<expr>       ::= <number>
               | <string>
               | <name>
               | "(" "setq" <name> <expr> ")"
               | "(" "if" <expr> <expr> <expr> ")"
               | "(" "while" <expr> <expr> ")"
               | "(" "progn" <expr>* ")"
               | "(" <binary-op> <expr> <expr> ")"
               | "(" "byte" <expr> <expr> ")"
               | "(" "set-byte" <expr> <expr> <expr> ")"
               | "(" "print-char" <expr> ")"
               | "(" "read-char" ")"
               | "(" <name> <expr>* ")"              ; call of a defun

<binary-op>  ::= "+" | "-" | "*" | "/" | "mod" | "=" | "<" | "<u"
<keyword>    ::= "defun" | "setq" | "if" | "while" | "progn"
               | "byte" | "set-byte" | "print-char" | "read-char"

<number>     ::= ["-"] <digit>+             ; -32768 .. 32767
<digit>      ::= "0" | "1" | "2" | "3" | "4" | "5" | "6" | "7" | "8" | "9"
<string>     ::= '"' <str-char>* '"'        ; at most 255 characters
<str-char>   ::= any character except '"'
<name>       ::= <name-char>+               ; not a <number>, <keyword> or <binary-op>
<name-char>  ::= any character except whitespace, "(", ")" and '"'
```

A program is a list of function definitions (`defun`) and expressions. The
expressions run in order.

- `(setq x e)` -- store `e` in `x`; the value is `e`
- `(if c a b)` -- `a` if `c` is not 0, otherwise `b`
- `(while c body)` -- repeat `body` while `c` is not 0; the value is 0
- `(progn e1 ... en)` -- run in order; the value is `en`
- `+`, `-`, `*`, `/`, `mod` -- signed arithmetic; `/` and `mod` round toward zero
- `=`, `<`, `<u` -- the value is 1 or 0; `<u` compares unsigned numbers
- `(byte s i)` -- the byte at address `s + i`
- `(set-byte s i v)` -- store the low byte of `v` at address `s + i`; the value is `v`
- `(print-char e)` -- print the character with code `e`; the value is `e`
- `(read-char)` -- the code of the next input character
- `(f a b)` -- call a function; the value is the value of its body

Semantics:

- **Evaluation strategy**: eager. Arguments are evaluated from left to right
  before the operation. `if` evaluates only one of its branches.
- **Everything is an expression** and has a value, so
  `(print-char (if (< x 10) 89 78))` is correct.
- **Scopes**: parameters are local to their function, so recursion works. All
  other variables are global, even if `setq` is inside a function. Functions
  are global and can be called before their definition.
- **Types**: one type, a 32-bit word. Characters are their ASCII codes.
- **Literals**: decimal numbers from -32768 to 32767, and strings of up to 255
  characters. The value of a string is its address in memory.

## Memory organization

One single-port memory for instructions and data (Von Neumann), 64 KB. The
machine word is 32 bits, little endian. Addresses point to bytes.

```text
       Registers (32 bits)
+------------------------------+
| zero    : always 0           |
| t0..t11 : temporary values   |
| fp      : frame pointer      |
| sp      : stack pointer      |
| ra      : return address     |
+------------------------------+

       Memory
+------------------------------+
| 0000 : main program          |
|        halt                  |
|        functions             |
|    ...                       |
| 4000 : global variables      |
|        strings (pstr)        |
|    ...                       |
|        stack (grows down)    |
| FE00 : initial sp            |
|    ...                       |
| FF00 : input port            |
| FF04 : output port           |
+------------------------------+
```

- **Number literals** are always immediate: `addi t0, zero, 5`. Bigger numbers
  are computed: `(* 16384 16384)`.
- **String literals** are in static memory, one after another, after the
  variables: one byte of length and one byte per character. Equal strings are
  stored once.
- **Constants**: the language has no named constants.
- **Global variables** are in static memory, one word each, in the order of
  their first `setq`.
- **Function parameters** are on the stack.
- **Intermediate values** are in `t0` and `t1`. A value that has to wait goes to
  the stack, so any depth of nesting is possible.
- **64-bit numbers** are two words in two variables; the carry is computed with
  `<u`.
- **Functions** are after the main program. A call creates a stack frame:

```text
| argument 1        |  fp + 12
| argument 2        |  fp + 8
| ra                |  fp + 4
| fp of the caller  |  fp + 0
| temporary values  |
```

- **Interrupts** are not supported.

## Instruction set

Features of the processor:

- RISC: all instructions have 32 bits, operations use only registers, and only
  `lw`, `sw`, `lb` and `sb` access memory.
- Addressing: register, immediate, and base + offset (`lw t0, fp, 8` reads the
  address `fp + 8`). Jumps are relative to the next instruction; only `jr` takes
  the full address from a register.
- Input and output are memory mapped: `lb` from `0xFF00` reads the next
  character, `sb` to `0xFF04` prints one. If the input is empty, the processor
  stops.
- There are no flags for the programmer: `slt`, `sltu` and `seq` write 1 or 0 to
  a register.
- `PC` is increased by 4 after every fetch. There are no interrupts.

### Instructions

`R[x]` is a register. `M8[a]` is the byte at address `a`, `M32[a]` is the 32-bit
word at address `a`. `sx` and `zx` are sign and zero extension. `PC` is already
increased.

| Opcode | Instruction | Semantics | Ticks |
|---|---|---|---|
| `0x00` | `halt` | stop the processor | 2 |
| `0x01` | `nop` | nothing | 2 |
| `0x02` | `add A, B, C` | `R[A] ← R[B] + R[C]` | 2 |
| `0x03` | `sub A, B, C` | `R[A] ← R[B] − R[C]` | 2 |
| `0x04` | `mul A, B, C` | `R[A] ← R[B] × R[C]` (low 32 bits) | 2 |
| `0x05` | `div A, B, C` | `R[A] ← R[B] ÷ R[C]` (signed, toward zero) | 2 |
| `0x06` | `mod A, B, C` | `R[A] ← R[B] rem R[C]` | 2 |
| `0x07` | `slt A, B, C` | `R[A] ← R[B] < R[C] ? 1 : 0` (signed) | 2 |
| `0x08` | `sltu A, B, C` | `R[A] ← R[B] < R[C] ? 1 : 0` (unsigned) | 2 |
| `0x09` | `seq A, B, C` | `R[A] ← R[B] = R[C] ? 1 : 0` | 2 |
| `0x10` | `addi A, B, imm` | `R[A] ← R[B] + sx(imm)` | 2 |
| `0x11` | `lui A, imm` | `R[A] ← imm << 16` | 2 |
| `0x12` | `ori A, B, imm` | `R[A] ← R[B] \| zx(imm)` | 2 |
| `0x13` | `lw A, B, imm` | `R[A] ← M32[R[B] + sx(imm)]` (or IN if the address is `0xFF00`) | 3 |
| `0x14` | `sw A, B, imm` | `M32[R[B] + sx(imm)] ← R[A]` (or OUT if `0xFF04`) | 3 |
| `0x15` | `lb A, B, imm` | `R[A] ← zx(M8[R[B] + sx(imm)])` | 2 (RAM) / 3 (IN) |
| `0x16` | `sb A, B, imm` | `M8[R[B] + sx(imm)] ← R[A][7:0]` | 3 |
| `0x20` | `beq A, B, imm` | `if R[A] = R[B]: PC ← PC + sx(imm)*4` | 2 (not taken) / 3 (taken) |
| `0x21` | `bne A, B, imm` | `if R[A] ≠ R[B]: PC ← PC + sx(imm)*4` | 2 (not taken) / 3 (taken) |
| `0x22` | `jmp imm` | `PC ← PC + sx(imm)*4` | 2 |
| `0x23` | `jal imm` | `ra ← PC; PC ← PC + sx(imm)*4` | 2 |
| `0x24` | `jr A` | `PC ← R[A]` | 2 |

Ticks are 1 tick of fetch plus 1 or 2 ticks of execution. The second one is
needed after checking a condition: whether the address is a port, or whether the
branch is taken. The processor has no pipeline and one memory port, so the fetch
and the execution cannot overlap.

### Encoding

```text
┌─────────┬─────────┬─────────┬─────────┬────────┐
│ 31...24 │ 23...20 │ 19...16 │ 15...12 │ 11...0 │
├─────────┼─────────┼─────────┼─────────┼────────┤
│ opcode  │    A    │    B    │    C    │   0    │  register
├─────────┼─────────┼─────────┼─────────┴────────┤
│ opcode  │    A    │    B    │       imm        │  immediate
└─────────┴─────────┴─────────┴──────────────────┘
```

- `A`, `B`, `C` -- register numbers: `zero` 0, `t0`..`t11` 1..12, `fp` 13, `sp`
  14, `ra` 15.
- `imm` -- 16-bit number, signed except in `lui` and `ori`. In jumps it is the
  number of instructions.
- Fields that an instruction does not use are 0.

Example: `add t0, t1, t2` is `0x02123000`.

## Translator

Command line: `lein run -m itmo-ak-lab4.translator <source.lisp> <target.bin>`

It writes the binary file and `<target>.debug` with lines
`<address> - <HEXCODE> - <mnemonic>`.

Implemented in [translator.clj](src/itmo_ak_lab4/translator.clj) and
[parser.clj](src/itmo_ak_lab4/parser.clj).

Stages:

1. Split the text into tokens.
2. Build the tree of expressions.
3. Collect the variables, strings and functions, and give them addresses.
4. Generate instructions recursively. Function calls use labels.
5. Replace the labels with relative jumps.
6. Write the machine code and the data.

Example, the first two stages for `(if (= (+ 2 2) 4) 1 0)`:

```text
tokens:   "("  "if"  "("  "="  "("  "+"  "2"  "2"  ")"  "4"  ")"  "1"  "0"  ")"

tree:            if
              /  |  \
             =   1   0
            / \
           +   4
          / \
         2   2
```

The code of every expression leaves its value in `t0`. A value goes to the stack
only when it has to wait for another one, or when it is an argument of a call:

```text
5                 addi t0, zero, 5

x                 lw   t0, zero, address     ; global variable
                  lw   t0, fp, offset        ; parameter

(setq x e)        code of e                  ; t0 = e
                  sw   t0, zero, address     ; or: sw t0, fp, offset

(+ a b)           code of a                  ; t0 = a
                  push t0                    ; keep a on the stack
                  code of b                  ; t0 = b
                  pop  t1                    ; t1 = a
                  add  t0, t1, t0            ; t0 = a + b

(if c a b)        code of c                  ; t0 = c
                  beq  t0, zero, b           ; c = 0: go to b
                  code of a                  ; t0 = a
                  jmp  end
               b: code of b                  ; t0 = b
            end:

(while c body)
           start: code of c                  ; t0 = c
                  beq  t0, zero, end         ; c = 0: leave the loop
                  code of body
                  jmp  start
            end:

(f a b)           code of a
                  push t0                    ; argument 1
                  code of b
                  push t0                    ; argument 2
                  jal  f                     ; t0 = result
                  addi sp, sp, 8             ; remove the arguments
```

`push` and `pop` are not instructions, each one is two instructions:

```text
push t0           addi sp, sp, -4
                  sw   t0, sp, 0

pop  t1           lw   t1, sp, 0
                  addi sp, sp, 4
```

## Processor model

Command line:
`lein run -m itmo-ak-lab4.machine.simulator <program.bin> [input.txt] [journal.txt]`

Implemented in [machine](src/itmo_ak_lab4/machine).

### DataPath

```text
┌─────────────┬───────────────────────────────────────────────────────────────────────┐
│             ▼                                                                       │
│        ┌──────────┐                                                                 │
│        │          │   ┌ latch_PC ┐                     ┌─────────┐    ┌ alu_op ──┐  │
│  BR2 ─►│  MUX_PC  ├──►│    PC    ├───┬────────────────►│  MUX_A  ├───►│          │  │
│     ┌─►│          │   └──────────┘   │           BR1 ─►│         │    │          │  │
│     │  └ sel_PC ──┘                  │                 └ sel_A ──┘    │   ALU    ├──●
│     │                                │                 ┌─────────┐    │          │  │
│     │                 ┌────┐         │           BR2 ─►│         │    │          │  │
│     └───── PC+4 ──────┤ +4 │◄────────┤  ┌ sel_EXT ┐    │  MUX_B  ├───►│          │  │
│                       └────┘         │  │   EXT   ├───►│         │    └──────────┘  │
│                                      │  └─────────┘    └ sel_B ──┘                  │
│                                      │       ▲                                      ▼
│                                      │    IR[15:0]                            ┌─────────┐
│                                      │                                        │ ALU = 0 │ z → CU
│               ┌──────────────────────┘                                        └─────────┘
│               │
│               │                 BR2
│               ▼                  ▼
│        ┌────────────┐    ┌────────────────┐               ┌────────────┐    ┌ latch_IR ──┐
├───────►│  MUX_ADDR  ├─┬─►│     MEMORY     ├── data_out ──►│  MUX_DOUT  ├─┬─►│     IR     ├─► IR
│        │            │ │  │                │               │            │ │  └────────────┘
│        └ sel_ADDR ──┘ │  └ oe, wr ────────┘               └ sel_DOUT ──┘ └─► DOUT → CU
│                       │                                              ▲
│                       │  ┌────────────────────────┐ eq_IN → CU   ┌───┴─────────┐
│                       └─►│ addr = 0xFF00 / 0xFF04 │              │  IN 0xFF00  │
│                          └────────────────────────┘ eq_OUT → CU  └─────────────┘
│
│
│        ┌──────────┐      ┌ wr_BR ────────────────┐
│  PC ──►│          │      │     REGISTER BANK     ├───────► BR1
└───────►│  MUX_BR  ├─────►│        16 x 32        ├───┬───► BR2
 DOUT ──►│          │ IR ─►│                       │   │            ┌────────────┐
         └ sel_BR ──┘      └ sel_RA, sel_WA ───────┘   └───────────►│ OUT 0xFF04 │
                                                                    └ wr_OUT ────┘
```

Wires with the same name are connected: `BR1`, `BR2`, `PC`, `IR`, `DOUT`.
A name in the border of a block is its control signal.

Implemented in [datapath.clj](src/itmo_ak_lab4/machine/datapath.clj), function
`step`. The memory has one port: in one tick it either reads or writes.

Signals:

- `latch_PC`, `latch_IR`, `wr_BR` -- load `PC`, `IR` or a register;
- `oe`, `wr` -- read or write memory, a word or a byte;
- `wr_OUT` -- print the low byte of `BR2`;
- `sel_PC` -- next `PC`: `PC + 4`, `ALU` (jumps) or `BR2` (`jr`);
- `sel_ADDR` -- memory address: `PC` (fetch) or `ALU` (data);
- `sel_DOUT` -- data from memory or from the input port;
- `sel_BR` -- value for the register: `ALU`, `DOUT` or `PC` (`jal`);
- `sel_RA`, `sel_WA` -- which registers to read as `BR2` and to write;
- `sel_A`, `sel_B` -- ALU operands: `PC` or `BR1`, and `BR2` or the immediate;
- `sel_EXT` -- extension of the immediate: sign, zero, `<< 16` or sign and `<< 2`;
- `alu_op` -- ALU operation.

Conditions for the ControlUnit:

- `z` -- the ALU result is 0;
- `eq_IN`, `eq_OUT` -- the address is the input or the output port.

### ControlUnit

```text
        DOUT[31:24]
             ▼
     ┌───────────────┐
     │    MAP ROM    │
     └───────────────┘
             │            ┌──────(+1)─────────┐
       0     │ next_addr  │                   │      next_addr
       │     │     │      │                   │          ▲
       ▼     ▼     ▼      ▼                   │          │
    ┌───────────────────────┐     ┌─────┐     │   ┌─────────────────────────────────────┐
    │          MUX          │────►│ mPC │─────┴──►│         microprogram memory         │
    └───────────────────────┘     └─────┘         └─────────────────────────────────────┘
                ▲                                    │       │        │           │
                │                                    │ next  │ inv    │ sel_cond  │ signals
                │                                    ▼       ▼        ▼           │
                │                                 ┌─────────────┐   ┌───────┐     │
                └─────────── sel_mPC ─────────────│ jump logic  │◄──│  MUX  │     │
                                                  └─────────────┘   └───────┘     │
                                                                        ▲         │
                                                       z, eq_IN, eq_OUT │         │
                                                                        │         │
                                                                        │         ▼
                                                                  ┌─────────────────┐
                                                      input ─────►│    DataPath     │────► output
                                                                  └─────────────────┘
```

`next_addr` is connected by name. `MAP ROM` gives the address of the first
microinstruction for every opcode.

Implemented in [cu.clj](src/itmo_ak_lab4/machine/cu.clj), function `tick`. It is
microprogrammed: the microprogram is in a separate memory,
[microcode.clj](src/itmo_ak_lab4/machine/microcode.clj). One tick executes one
microinstruction.

A microinstruction has 36 bits: 24 bits of DataPath signals and 12 bits that
choose the next microinstruction:

- `halt` (1 bit) -- stop the processor (not drawn on the scheme: it controls no
  block, it only ends the simulation);
- `next` (3 bits) -- where to go: `fetch` (0), `map` (by opcode), `inc`
  (`mPC + 1`), `jump` (`next_addr`) or `branch` (`next_addr` if the condition is
  true, otherwise `mPC + 1`);
- `sel_cond` (2 bits) -- the condition: `z`, `eq_IN` or `eq_OUT`;
- `inv` (1 bit) -- invert the condition;
- `next_addr` (5 bits) -- microinstruction address.

In the code a microinstruction is a map with one key for every field.

Example, the microcode of `lw`:

| mPC | Signals | Next |
|:---|:---|:---|
| 0 (fetch) | `sel_ADDR=pc oe=word sel_DOUT=mem latch_IR sel_PC=pc+4 latch_PC` | by opcode: 14 |
| 14 | `sel_A=br1 sel_B=ext sel_EXT=sign alu_op=add sel_ADDR=alu` | 17 if `eq_IN`, else 15 |
| 15 (memory) | as 14, and `oe=word sel_DOUT=mem sel_BR=dout sel_WA=a wr_BR` | 0 |
| 17 (input) | `sel_DOUT=in sel_BR=dout sel_WA=a wr_BR` | 0 |

Features of the model:

- `tick` takes the state and returns the next one, so the simulation can be
  stopped at any tick.
- In a tick, all wires are computed first and then all registers are loaded at
  the same time.
- The simulation stops on `halt`, on reading an empty input, or after 1 000 000
  ticks.
- The journal shows every tick: the instruction with its source code, the
  microinstruction, the registers, memory access and input/output.

## Testing

Unit tests are in [test/itmo_ak_lab4](test/itmo_ak_lab4). Golden tests are run by
[golden_test.clj](test/itmo_ak_lab4/golden_test.clj). Each file has the source
code, input, machine code, output and journal:

- [hello](test/golden/hello.yml) -- print `Hello, world!`
- [cat](test/golden/cat.yml) -- print the input
- [hello_user_name](test/golden/hello_user_name.yml) -- ask for a name and greet
- [sort](test/golden/sort.yml) -- sort a list of up to 32 numbers from 0 to 255
- [math64](test/golden/math64.yml) -- add two 64-bit numbers (hexadecimal)
- [collatz](test/golden/collatz.yml),
  [collatz_negative](test/golden/collatz_negative.yml) -- `collatz_length`
- [infix_to_rpn](test/golden/infix_to_rpn.yml),
  [infix_to_rpn_error](test/golden/infix_to_rpn_error.yml) -- `infix_to_rpn`, up
  to 64 characters of output
- [expressions](test/golden/expressions.yml) -- everything is an expression

Run the tests: `lein test`

Update the golden tests: `GOLDEN_UPDATE=1 lein test`

Example:

```text
$ cat examples/cat.lisp
(while 1
  (print-char (read-char)))
$ lein run -m itmo-ak-lab4.translator examples/cat.lisp examples/cat.bin
source LoC: 2 code instr: 6
$ cat examples/cat.debug
0000 - 10100001 - addi t0, zero, 1  ; 1
0004 - 20100003 - beq t0, zero, 3  ; (while 1 ...)
0008 - 1510FF00 - lb t0, zero, -256  ; (print-char (read-char))
000C - 1610FF04 - sb t0, zero, -252  ; (print-char (read-char))
0010 - 2200FFFB - jmp -5  ; (while 1 ...)
0014 - 00000000 - halt
$ printf 'Hi' > in.txt
$ lein run -m itmo-ak-lab4.machine.simulator examples/cat.bin in.txt
0000: addi t0, zero, 1  ; 1
  PC:0004 TICK:    1 mPC: 0 fetch     t0:00000000 t1:00000000 fp:00000000 sp:0000FE00 ra:00000000
  PC:0004 TICK:    2 mPC:11 addi      t0:00000001 t1:00000000 fp:00000000 sp:0000FE00 ra:00000000

0004: beq t0, zero, 3  ; (while 1 ...)
  PC:0008 TICK:    3 mPC: 0 fetch     t0:00000001 t1:00000000 fp:00000000 sp:0000FE00 ra:00000000
  PC:0008 TICK:    4 mPC:23 beq       t0:00000001 t1:00000000 fp:00000000 sp:0000FE00 ra:00000000

0008: lb t0, zero, -256  ; (print-char (read-char))
  PC:000C TICK:    5 mPC: 0 fetch     t0:00000001 t1:00000000 fp:00000000 sp:0000FE00 ra:00000000
  PC:000C TICK:    6 mPC:16 lb        t0:00000000 t1:00000000 fp:00000000 sp:0000FE00 ra:00000000
  PC:000C TICK:    7 mPC:17 read-in   t0:00000048 t1:00000000 fp:00000000 sp:0000FE00 ra:00000000  t0 <- IN 'H'

000C: sb t0, zero, -252
  PC:0010 TICK:    8 mPC: 0 fetch     t0:00000048 t1:00000000 fp:00000000 sp:0000FE00 ra:00000000
  PC:0010 TICK:    9 mPC:20 sb check  t0:00000048 t1:00000000 fp:00000000 sp:0000FE00 ra:00000000
  PC:0010 TICK:   10 mPC:22 write-out t0:00000048 t1:00000000 fp:00000000 sp:0000FE00 ra:00000000  OUT <- 'H'

0010: jmp -5  ; (while 1 ...)
  PC:0014 TICK:   11 mPC: 0 fetch     t0:00000048 t1:00000000 fp:00000000 sp:0000FE00 ra:00000000
  PC:0000 TICK:   12 mPC:24 jmp       t0:00000048 t1:00000000 fp:00000000 sp:0000FE00 ra:00000000

...

0008: lb t0, zero, -256  ; (print-char (read-char))
  PC:000C TICK:   29 mPC: 0 fetch     t0:00000001 t1:00000000 fp:00000000 sp:0000FE00 ra:00000000
  PC:000C TICK:   30 mPC:16 lb        t0:00000000 t1:00000000 fp:00000000 sp:0000FE00 ra:00000000
  PC:000C TICK:   31 mPC:17 read-in   t0:00000000 t1:00000000 fp:00000000 sp:0000FE00 ra:00000000  IN EOF

output: "Hi"  ticks: 31  instructions: 13  stop: input-empty
```

Statistics of the golden tests. CPI (cycles per instruction) = ticks /
instructions executed:

| Test | Source lines | Instructions in memory | Instructions executed | Ticks | CPI |
|---|---|---|---|---|---|
| `hello` | 9 | 57 | 455 | 1122 | 2.47 |
| `cat` | 2 | 6 | 23 | 55 | 2.39 |
| `hello_user_name` | 27 | 135 | 1247 | 3089 | 2.48 |
| `sort` | 64 | 383 | 1946 | 4825 | 2.48 |
| `math64` | 56 | 345 | 3154 | 7685 | 2.44 |
| `collatz` | 38 | 244 | 627 | 1524 | 2.43 |
| `collatz_negative` | 38 | 244 | 173 | 420 | 2.43 |
| `infix_to_rpn` | 112 | 557 | 4000 | 9787 | 2.45 |
| `infix_to_rpn_error` | 112 | 557 | 1202 | 2938 | 2.44 |
| `expressions` | 8 | 62 | 85 | 209 | 2.46 |
