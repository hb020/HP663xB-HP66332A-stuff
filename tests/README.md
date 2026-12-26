# Bench acceptance for original and extended firmware

Start with the [66332A plan](66332A.md) or the [6634B plan](6634B.md). Both use
[bench.py](bench.py). These are first-hardware functional checks, not a ROM
installer, calibration procedure or certification against data-sheet accuracy.

## Requirements:

- a device under test: 66332A or 6634B
- an amp meter: 34465A or 34401A
- a volt meter: 34465A or 34401A
- a second 66332A or 6634B (only required for the sink tests)
- a 100 ohm resistor

The test bench can easily be extended to other instruments.

The connection diagram is as follows:

```text
DUT (+) --- voltmeter (+)
        \-- 100 ohm --- ammeter (+)


DUT (-) --- voltmeter (-)
        \-- sink PSU (-)

sink PSU (+) --- ammeter (-)
```

when testing source, the sink PSU can be omitted, in which case it becomes:

```text
DUT (+) --- voltmeter (+)
        \-- 100 ohm --- ammeter (+)


DUT (-) --- voltmeter (-)
        \-- ammeter (-)
```

Having prepared the python environment: 
From the firmware project root, use a Python 3.11+ venv and run
`python -m pip install -r tests/requirements.txt`. Git is required because
the bench uses the tip of PyVISA-py's `main` branch. Use native VISA or
select PyVISA-py with `--backend @py`. For direct GPIB, the Python binding
is included, but the adapter still needs its system driver.
Use GPIB or a VXI-11 GPIB gateway with serial poll
support (e.g. `TCPIP0::192.0.2.1::gpib0,5::INSTR`). Replace example
addresses. `python tests/bench.py --help` needs no hardware. 


## TODO

add examples and more explanation